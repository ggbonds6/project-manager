package com.pmgt.module.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashSet;
import java.util.List;

/**
 * AI 能力服务（ai-backend）接入配置，前缀 {@code pm.ai}。
 *
 * <p>用类而不是散落的 {@code @Value}：这些值成组出现（开关 + 地址 + 令牌 + 两个超时），
 * 而且 {@link #enabled} 关闭时要能一次性解释「为什么不可用」，集中在一个类里最好读。
 */
@ConfigurationProperties(prefix = "pm.ai")
public class AiProperties {

    /**
     * 总开关（默认开）。
     *
     * <p>关闭后 {@code GET /api/ai/health} 仍可用，但返回 {@code available=false} 并说明原因；
     * 其余接口直接给明确业务错误。这样运维可以在没部署 AI 服务的环境里把入口关掉，
     * 而不是让用户看到一堆连接超时。
     */
    private boolean enabled = true;

    /** AI 服务基址；内网地址（浏览器永远不直连它，见方案 §4.3）。 */
    private String baseUrl = "http://127.0.0.1:8100";

    /**
     * 多实例地址（MS2，逗号分隔）。
     *
     * <p><b>留空 = 回落 {@link #baseUrl}</b>，单实例零配置行为与改造前完全一致——
     * 这是"新能力不许影响既有部署"的硬要求。
     *
     * <p>顺序即配置顺序：LB 在 in-flight 相同时按此顺序取第一个，保证可复现。
     */
    private String baseUrls = "";

    /**
     * 选实例策略（MS2）：{@code least-loaded}（默认）或 {@code round-robin}。
     *
     * <p>为什么默认 least-loaded 而不是让 nginx 做上游：AI 的瓶颈是<b>每实例的模型信号量 +
     * 解析队列</b>（{@code PipelineGate}），不是 TCP 连接数，nginx 的 {@code least_conn}
     * 看不到这个。in-flight 是这里唯一可得且足够相关的负载信号。
     */
    private String lbStrategy = "least-loaded";

    /**
     * 失败实例的摘除时长（秒，MS2）：一次调用失败即摘除，到点自动半开。
     *
     * <p>被动健康、不加探活定时器——探活线程在"实例假死"时同样会卡住，反而制造噪音。
     */
    private int instanceDownSeconds = 30;

    /**
     * 固定重建实例（MS2，可选）：填某个实例 URL 时，{@code /api/ai/admin/reindex}
     * 固定转给它；留空则按 LB 选一台并<b>粘住到 job 结束</b>（锁在实例本地，中途换台查不到进度）。
     */
    private String reindexInstance = "";

    /**
     * 服务间令牌（与用户 JWT 分离）。
     *
     * <p>⚠️ 截至本次实现，AI 服务侧<b>没有任何入站鉴权</b>（无 Filter/Interceptor、
     * 无 Spring Security 依赖）。本配置会按 {@code Authorization: Bearer <token>} 发出，
     * 空值时连请求头都不加——也就是说<b>默认情况下这条调用链上没有任何鉴权</b>，
     * 安全性完全依赖网络隔离。这是已登记的缺口，不在本次主系统改动范围内擅自「修」。
     */
    private String token = "";

    /**
     * 问答类请求超时（秒），即「主系统 → AI {@code /chat}」这一跳的读超时。
     *
     * <p>默认 180：与前端问答超时对齐。整条链必须满足
     * <b>{@code scope_token ≥ 主系统 → AI ≥ 前端}，且四者都不超过 nginx</b>：
     * <pre>
     *   前端 180s ｜ nginx proxy_read_timeout 300s ｜ 主系统→AI 180s ｜ scope_token 300s
     * </pre>
     * 原来这里是 60s：前端已放宽到 180s、token 300s，唯独这一跳还是 60s，
     * 长问答会在这里被掐断（用户报的"容易超时"正是它）。
     * 注意它<b>不能超过 nginx 的 {@code proxy_read_timeout}</b>——否则超时错误会先被网关
     * 变成 504，用户看到的是"网关错误"而不是「AI 服务不可用」，排障方向直接跑偏。
     */
    private int chatTimeoutSeconds = 180;

    /** 其它请求超时（秒）：健康探测/文档列表/任务轮询/上传登记都不该慢。 */
    private int timeoutSeconds = 10;

    /**
     * P2 受控查询的回调地址（§11.2 的 {@code biz_query.url}）。
     *
     * <p>主系统调 AI 的 {@code /chat} 时把这个地址交给它，AI 侧需要业务事实时
     * {@code POST {url}/{entity}} 回调回来。所以它必须是<b>从 AI 容器可达的主系统地址</b>：
     * <ul>
     *   <li>主系统的 {@code pm-backend} 只在 compose 内网 expose 8080，对外只有 nginx 的
     *       {@code WEB_PORT}，因此通常走 nginx 的 {@code /api/} 反代：
     *       同宿主机 {@code http://host.docker.internal:<WEB_PORT>/api/ai/query}；</li>
     *   <li>AI 在另一台机器时填那台能访问到的主系统入口（如 {@code http://10.254.212.106:8180/api/ai/query}）；</li>
     *   <li><b>留空 = 不带 {@code biz_query}</b>：AI 侧据此不注册
     *       {@code query_business_data} 工具，行为与引入 P2 前完全一致（可安全分批发版）。</li>
     * </ul>
     *
     * <p>默认值给 {@code https://app.lhim.com:8180/api/ai/query}（MS2 起，2026-11-05）。
     * 三个必须记在案的事实：
     * <ul>
     *   <li>网关 {@code :8180} <b>只收 HTTPS</b>——明文会得到
     *       {@code 400 The plain HTTP request was sent to HTTPS port}，所以默认值必须是 {@code https}；</li>
     *   <li>证书<b>自签</b>（issuer = subject = {@code CN=lhim.com}，无 SAN），
     *       所以 AI 侧必须放过证书校验（{@code AI_CALLBACK_INSECURE_TLS}，见 {@code BizQueryClient}）；
     *       这不是配错，写进部署手册了；</li>
     *   <li>原默认 {@code host.docker.internal:8180} 只在"AI 与主系统同宿主机"时成立，
     *       双副本（86 也跑 AI）后 86 的 AI 连不到 87 的宿主机 —— 这正是 M1 要改的动机。</li>
     * </ul>
     * <b>端口是「宿主机发布口」而不是容器内部的 8080</b>；改 {@code WEB_PORT} 时这里要同步
     * （含 {@code deploy/docker/.env.example} 与两个 compose 的兜底值）。
     */
    private String queryCallbackUrl = "https://app.lhim.com:8180/api/ai/query";

    /**
     * 附件上传成功后是否<b>自动触发</b>解析入库（默认开，方案 §3.3）。
     *
     * <p>为什么要有这个开关：解析要走平台 OCR，是<b>花钱且耗时</b>的动作。
     * 演示与生产都需要能一句话关掉（平台网关维护中、或批量导入历史附件不想触发几百次解析），
     * 而不必改代码或停掉 AI 服务。
     *
     * <p>与 {@link #enabled} 的关系：只有 {@code enabled=true && autoParse=true} 才触发；
     * 关闭时行为与「没有这个功能」完全一致——不触发、也不写任何 AI 状态。
     */
    private boolean autoParse = true;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    /**
     * 实际使用的实例地址列表（去空、去重、保持配置顺序）。
     *
     * <p>这是「多实例」的唯一入口：<b>空 {@code baseUrls} 时返回只含 {@code baseUrl} 的单元素列表</b>，
     * 所以单实例部署的代码路径与改造前逐字一致（不是"另一条分支"）。所有需要实例列表的地方
     * （{@code AiInstanceRegistry}、{@code AiRestClients}、扇出对账）都从这里取，避免各自解析字符串。
     */
    public List<String> effectiveBaseUrls() {
        LinkedHashSet<String> urls = new LinkedHashSet<>();
        if (baseUrls != null && !baseUrls.isBlank()) {
            for (String part : baseUrls.split(",")) {
                String url = part.trim();
                if (!url.isEmpty()) {
                    urls.add(stripTrailingSlash(url));
                }
            }
        }
        if (urls.isEmpty() && baseUrl != null && !baseUrl.isBlank()) {
            urls.add(stripTrailingSlash(baseUrl.trim()));
        }
        return List.copyOf(urls);
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    public String getBaseUrls() {
        return baseUrls;
    }

    public void setBaseUrls(String baseUrls) {
        this.baseUrls = baseUrls;
    }

    public String getLbStrategy() {
        return lbStrategy;
    }

    public void setLbStrategy(String lbStrategy) {
        this.lbStrategy = lbStrategy;
    }

    public int getInstanceDownSeconds() {
        return instanceDownSeconds;
    }

    public void setInstanceDownSeconds(int instanceDownSeconds) {
        this.instanceDownSeconds = instanceDownSeconds;
    }

    public String getReindexInstance() {
        return reindexInstance;
    }

    public void setReindexInstance(String reindexInstance) {
        this.reindexInstance = reindexInstance;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public int getChatTimeoutSeconds() {
        return chatTimeoutSeconds;
    }

    public void setChatTimeoutSeconds(int chatTimeoutSeconds) {
        this.chatTimeoutSeconds = chatTimeoutSeconds;
    }

    public int getTimeoutSeconds() {
        return timeoutSeconds;
    }

    public void setTimeoutSeconds(int timeoutSeconds) {
        this.timeoutSeconds = timeoutSeconds;
    }

    public String getQueryCallbackUrl() {
        return queryCallbackUrl;
    }

    public void setQueryCallbackUrl(String queryCallbackUrl) {
        this.queryCallbackUrl = queryCallbackUrl;
    }

    public boolean isAutoParse() {
        return autoParse;
    }

    public void setAutoParse(boolean autoParse) {
        this.autoParse = autoParse;
    }

    /** 关闭原因（给前端展示的中文说明，避免只给一个 false）。 */
    public String disabledReason() {
        return "AI 能力服务已在主系统配置中关闭（pm.ai.enabled=false）";
    }
}
