package com.pmgt.module.ai.client;

import com.pmgt.module.ai.config.AiProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * AI 实例注册表（MS2）：最小改动面的客户端负载均衡。
 *
 * <p>为什么需要它：改造前 {@code AiProperties.baseUrl} 是单值，{@code AiServiceClient} 的
 * 15 个方法全用两个固定 {@code RestClient}——代码里根本没有"实例"这个概念，
 * 所以双副本时请求只能落在配置的那一台上。
 *
 * <p>为什么用 <b>in-flight</b> 而不是 round-robin：AI 的瓶颈是每实例的
 * 模型信号量（4/12/8/2）与解析队列（{@code PipelineGate}），不是 TCP 连接数。
 * in-flight 是"这一台现在手上压着几件事"的唯一可得信号，比轮询更贴近真实负载。
 *
 * <p><b>被动健康，不新增探活定时器</b>：一次调用失败即摘除、{@code AI_INSTANCE_DOWN_SECONDS}
 * 后自动半开。探活线程本身也会在实例假死时卡住，制造的是噪音而不是判断力。
 *
 * <p><b>已知局限（如实登记）</b>：in-flight 是"本 main 实例视角"，两台 main 各自统计，
 * 因此是<b>局部最少</b>而非全局最少。前提是"AI 处理时长 ≫ 请求分发时长"且 main 侧本身有
 * 网关 LB —— 这个近似足以避免"全压一台"，做全局最少要上共享计数器，收益不抵成本。
 */
@Component
public class AiInstanceRegistry {

    private static final Logger log = LoggerFactory.getLogger(AiInstanceRegistry.class);

    private final List<Instance> instances;
    private final Map<String, Instance> byUrl;
    private final boolean multi;
    private final long downMillis;
    private final boolean roundRobin;
    /** "最近一次被选中"的全局单调序号（不是时间戳：毫秒级撞车会让轮转退化成压一台）。 */
    private final AtomicLong pickSeq = new AtomicLong();

    public AiInstanceRegistry(AiProperties props) {
        List<String> urls = props.effectiveBaseUrls();
        List<Instance> list = new ArrayList<>(urls.size());
        Map<String, Instance> map = new LinkedHashMap<>();
        for (String url : urls) {
            Instance inst = new Instance(url);
            list.add(inst);
            map.put(url, inst);
        }
        this.instances = List.copyOf(list);
        this.byUrl = Map.copyOf(map);
        this.multi = list.size() > 1;
        this.downMillis = Math.max(1, props.getInstanceDownSeconds()) * 1000L;
        this.roundRobin = "round-robin".equalsIgnoreCase(props.getLbStrategy());
        if (multi) {
            log.info("[ai] 多实例负载均衡已启用（{}，{} 台）：{}",
                    roundRobin ? "round-robin" : "least-loaded", list.size(), urls);
        }
    }

    /** 是否是单实例部署（此时所有 LB 逻辑退化为"取唯一那台"，行为与改造前一致）。 */
    public boolean single() {
        return !multi;
    }

    public List<String> urls() {
        return instances.stream().map(i -> i.url).toList();
    }

    /**
     * 选一台并占用一个 in-flight 名额（必须与 {@link #release(String)} 配对）。
     *
     * <p>全部实例都被摘除时<b>回退到最早到期的那个</b>：宁可试一次也别直接失败——
     * 回退失败会再触发一次摘除，代价很小；而直接失败会让"两台同时抖一下"变成整站不可用。
     */
    public synchronized String acquire() {
        long now = System.currentTimeMillis();
        Instance best = null;
        for (Instance inst : instances) {
            if (inst.downUntil.get() > now) {
                continue;
            }
            if (best == null) {
                best = inst;
                continue;
            }
            if (roundRobin) {
                if (inst.lastPicked.get() < best.lastPicked.get()) {
                    best = inst;
                }
            } else {
                int cur = inst.inFlight.get();
                int ref = best.inFlight.get();
                // in-flight 相等即"一样闲"。此时若还按列表顺序取，低并发（本系统真实形态：
                // 几个经办人零星提几次问）下会永远选中第一台，第二台只在第一台"正在飞"时才接手，
                // 实际退化成备机——真机实测顺序 20 次曾 22:0 全压一台。用"最久没被选过"做平手裁决：
                // 低频时自然轮流，高频时 in-flight 仍然主导，两种形态都不会偏。
                if (cur < ref || (cur == ref && inst.lastPicked.get() < best.lastPicked.get())) {
                    best = inst;
                }
            }
        }
        if (best == null) {
            // 全 down：取最早到期的那个（等价于"半开一次"）
            best = instances.get(0);
            for (Instance inst : instances) {
                if (inst.downUntil.get() < best.downUntil.get()) {
                    best = inst;
                }
            }
        }
        best.inFlight.incrementAndGet();
        best.requests.incrementAndGet();
        // 必须是"单调序号"而不是时间戳：同一毫秒内连发两次会让两个时间戳相等，
        // 平手裁决又变回"按列表顺序"（实测 6 次顺序调用退回 5:1）
        best.lastPicked.set(pickSeq.incrementAndGet());
        return best.url;
    }

    /** 归还名额（调用方必须在 finally 里调，否则 in-flight 会虚高，LB 长期偏向另一台）。 */
    public void release(String url) {
        Instance inst = byUrl.get(url);
        if (inst != null) {
            inst.inFlight.updateAndGet(v -> v > 0 ? v - 1 : 0);
        }
    }

    /** 调用成功：清掉摘除标记（半开成功后恢复正常）。 */
    public void markUp(String url) {
        Instance inst = byUrl.get(url);
        if (inst != null && inst.downUntil.get() != 0) {
            inst.downUntil.set(0);
            log.info("[ai] 实例已恢复：{}", url);
        }
    }

    /** 调用失败：摘除 {@code downSeconds}。只在"从可用变不可用"时记日志，避免每请求刷屏。 */
    public void markDown(String url) {
        Instance inst = byUrl.get(url);
        if (inst == null) {
            return;
        }
        inst.failures.incrementAndGet();
        boolean wasAlive = inst.downUntil.get() <= System.currentTimeMillis();
        inst.downUntil.set(System.currentTimeMillis() + downMillis);
        if (wasAlive) {
            log.warn("[ai] 实例被摘除 {}s：{}（失败次数 {}）", downMillis / 1000, url, inst.failures.get());
        }
    }

    /** 除 {@code exclude} 外是否还有可用实例（决定"要不要换一台重试"）。 */
    public boolean aliveOthers(String exclude) {
        if (single()) {
            return false;
        }
        long now = System.currentTimeMillis();
        for (Instance inst : instances) {
            if (!inst.url.equals(exclude) && inst.downUntil.get() <= now) {
                return true;
            }
        }
        return false;
    }

    /** 该实例当前是否处于摘除期（扇出对账时用：摘除期的一台不该算"答复了没有"）。 */
    public boolean isDown(String url) {
        Instance inst = byUrl.get(url);
        return inst != null && inst.downUntil.get() > System.currentTimeMillis();
    }

    /**
     * 供 {@code GET /api/ai/health} 的 {@code instances[]}：让"这次是哪台在答、有没有被摘除"
     * 在界面上直接可见，不用再靠猜或翻日志。
     */
    public List<Map<String, Object>> snapshot() {
        long now = System.currentTimeMillis();
        List<Map<String, Object>> out = new ArrayList<>(instances.size());
        for (Instance inst : instances) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("url", inst.url);
            row.put("in_flight", inst.inFlight.get());
            row.put("requests", inst.requests.get());
            row.put("failures", inst.failures.get());
            row.put("down", inst.downUntil.get() > now);
            out.add(row);
        }
        return out;
    }

    private static final class Instance {
        private final String url;
        private final AtomicInteger inFlight = new AtomicInteger();
        private final AtomicLong downUntil = new AtomicLong();
        private final AtomicLong requests = new AtomicLong();
        private final AtomicLong failures = new AtomicLong();
        /** 上次被选中的全局单调序号（越小越久没被选）：round-robin 直接按它排序，
         *  least-loaded 用它做"同样闲"时的平手裁决。 */
        private final AtomicLong lastPicked = new AtomicLong();

        private Instance(String url) {
            this.url = url;
        }
    }
}
