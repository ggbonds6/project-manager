package com.pmgt.module.ai.client;

import com.pmgt.common.exception.BizException;
import com.pmgt.module.ai.config.AiProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真负载均衡的<b>链路级</b>回归（方案 §8.4 / MS2）。
 *
 * <h2>为什么单测不够，非要真起两个 HTTP 桩</h2>
 * {@code AiInstanceRegistryTest} 只钉住了"注册表自己算得对不对"，它不证明
 * <b>{@code AiServiceClient} 真的按这个结论发请求</b>。两地之间隔着一层很容易写错的东西：
 * {@code acquire}/{@code release} 是否成对、重试是否真的落到另一台、哪个异常才该摘除。
 * 这些错误在单测里全绿、在真机上表现为"流量永远压一台"或"4xx 把健康实例摘掉"——
 * 而后者已经在本项目真实发生过一次。
 *
 * <p>所以这里用 JDK 自带 {@link HttpServer} 在 {@code 127.0.0.1:0} 起两个桩，
 * 走<b>与生产同一套</b> {@code AiRestClients}（真实 {@code SimpleClientHttpRequestFactory} +
 * 真实 socket），断言的是<b>桩侧收到了什么</b>，而不是客户端自己以为发了什么。
 *
 * <p>这些用例不依赖本机 8100/8180 上有没有服务，可重复、可并行。
 */
class AiLoadBalanceIntegrationTest {

    private final List<Stub> stubs = new ArrayList<>();

    @AfterEach
    void tearDown() {
        stubs.forEach(Stub::close);
        stubs.clear();
    }

    private Stub stub() throws IOException {
        Stub s = new Stub();
        stubs.add(s);
        return s;
    }

    /** 两台桩 + 真实客户端（多实例语义由 {@code AiProperties.baseUrls} 决定，与生产一致）。 */
    private Env env(Stub a, Stub b) {
        return env(a, b, "least-loaded", 30);
    }

    private Env env(Stub a, Stub b, String strategy, int downSeconds) {
        AiProperties props = new AiProperties();
        props.setBaseUrl(a.url());
        props.setBaseUrls(a.url() + "," + b.url());
        props.setLbStrategy(strategy);
        props.setInstanceDownSeconds(downSeconds);
        // 桩都在本机：留 5s 余量（有一条用例会故意把请求卡住 1s 以上制造在飞差异），
        // 又不至于让异常分支等太久
        props.setTimeoutSeconds(5);
        props.setChatTimeoutSeconds(5);
        AiInstanceRegistry registry = new AiInstanceRegistry(props);
        return new Env(new AiServiceClient(props, registry,
                new AiRestClients(props, org.springframework.web.client.RestClient.builder())), registry);
    }

    /** 客户端 + 它用的注册表：断言要看注册表快照（{@code in_flight}/{@code down}/{@code failures}）。 */
    private record Env(AiServiceClient client, AiInstanceRegistry registry) {
    }

    // ══════════════════════════════════════════════════════════════
    // 1. least-loaded 真的分流（并发时按在飞数选）
    // ══════════════════════════════════════════════════════════════

    @Test
    void 并发调用按在飞数分流而不是全压第一台() throws Exception {
        Stub a = stub();
        Stub b = stub();
        AiServiceClient client = env(a, b).client();

        // 让 A 的第一条请求卡住：此时 A 的 in-flight = 1，B 空闲
        CountDownLatch arrived = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        a.blockOn(arrived, release);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> first = pool.submit(() -> client.health(false, false, false));
            assertTrue(arrived.await(5, TimeUnit.SECONDS), "第一条请求应落在配置里的第一台（A）");
            assertEquals(1, a.hits(), "A 应收到第一条请求");

            // A 手上压着 1 个 → 第二条必须去 B（这正是"全压一台"的反例）
            Future<?> second = pool.submit(() -> client.health(false, false, false));
            second.get(10, TimeUnit.SECONDS);

            assertEquals(1, b.hits(), "A 有在飞请求时，第二条应分流到 B");
            assertEquals("GET /health", b.paths().get(0));

            release.countDown();
            first.get(10, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    // ══════════════════════════════════════════════════════════════
    // 1b. 顺序（无并发）调用也要轮流 —— 真机事故的等价现场
    // ══════════════════════════════════════════════════════════════

    @Test
    void 顺序调用也轮流落到两台而不是全压第一台() throws Exception {
        Stub a = stub();
        Stub b = stub();
        Env e = env(a, b);

        // 真机实测：least-loaded 在"两台都空闲"时按列表顺序取，20 次顺序请求 22:0 全压第一台，
        // 第二台只在第一台有在飞请求时才接手，实际退化成备机。本系统低并发是常态，
        // 所以平手裁决（最久没被选中者优先）必须是链路级行为，而不只是注册表内部的细节。
        for (int i = 0; i < 6; i++) {
            e.client().listDocuments();
        }

        assertEquals(3, a.hits(), "6 次顺序调用应有一半落在 A");
        assertEquals(3, b.hits(), "6 次顺序调用应有一半落在 B（修复前这里是 6:0）");
        List<Map<String, Object>> snapshot = e.registry().snapshot();
        assertEquals(3L, number(snapshot, a.url(), "requests"), "requests 应与真实命中一致：" + snapshot);
        assertEquals(3L, number(snapshot, b.url(), "requests"), "requests 应与真实命中一致：" + snapshot);
        assertEquals(0L, number(snapshot, a.url(), "in_flight"), "顺序调用后不该有残留名额：" + snapshot);
    }

    // ══════════════════════════════════════════════════════════════
    // 2. 故障摘除 + 换台重试 + in-flight 归零
    // ══════════════════════════════════════════════════════════════

    @Test
    void 一台5xx时自动换台且把它摘除() throws Exception {
        Stub a = stub();
        Stub b = stub();
        a.respond(500, "{\"message\":\"boom\"}");
        Env e = env(a, b);

        List<Map<String, Object>> docs = e.client().listDocuments();

        assertTrue(docs.isEmpty(), "换台后应拿到 B 的空列表，而不是把 A 的 500 抛给调用方");
        assertEquals(1, a.hits(), "A 只该被尝试一次（失败后立刻换台）");
        assertEquals(1, b.hits(), "重试应落在 B 上");

        List<Map<String, Object>> snapshot = e.registry().snapshot();
        assertTrue(flag(snapshot, a.url(), "down"), "A 应被摘除：" + snapshot);
        assertEquals(1L, number(snapshot, a.url(), "failures"), "A 的失败次数应为 1：" + snapshot);
        assertFalse(flag(snapshot, b.url(), "down"), "B 不该被误摘：" + snapshot);
        // 名额必须成对归还：in-flight 虚高会让 LB 长期偏向另一台（"越跑越偏"）
        assertEquals(0L, number(snapshot, a.url(), "in_flight"), "A 的 in-flight 应归零：" + snapshot);
        assertEquals(0L, number(snapshot, b.url(), "in_flight"), "B 的 in-flight 应归零：" + snapshot);

        // 摘除期内不再打扰 A
        e.client().listDocuments();
        assertEquals(1, a.hits(), "摘除期内不应再请求 A");
        assertEquals(2, b.hits());
    }

    // ══════════════════════════════════════════════════════════════
    // 3. submitParse 绝不能换台重发（multipart 流已被消费）
    // ══════════════════════════════════════════════════════════════

    @Test
    void 上传解析失败不跨实例重发() throws Exception {
        Stub a = stub();
        Stub b = stub();
        a.respond(500, "{\"message\":\"ocr down\"}");
        Env e = env(a, b);

        assertThrows(AiUnavailableException.class, () -> e.client().submitParse(
                "合同.pdf", "application/pdf",
                new ByteArrayInputStream("pdf-bytes".getBytes(StandardCharsets.UTF_8))));

        assertEquals(1, a.hits(), "A 应被尝试一次");
        // 关键断言：如果这里变成 1，说明"换台重发 multipart"的坑又回来了——
        // 传输的是已被消费的 InputStream，对端会收到空文件，解析成功但内容是空的（比失败更难查）
        assertEquals(0, b.hits(), "submitParse 不得换台重发（multipart 流已被消费，重发会传空文件）");

        List<Map<String, Object>> snapshot = e.registry().snapshot();
        assertTrue(flag(snapshot, a.url(), "down"), "A 仍应被摘除（它是真不可达）");
        assertEquals(0L, number(snapshot, a.url(), "in_flight"), "名额必须归还：" + snapshot);
    }

    // ══════════════════════════════════════════════════════════════
    // 4. 4xx 是业务拒绝，不许摘除实例
    // ══════════════════════════════════════════════════════════════

    @Test
    void 业务拒绝4xx不摘除实例也不换台() throws Exception {
        Stub a = stub();
        Stub b = stub();
        a.respond(404, "{\"detail\":\"文档不存在\"}");
        Env e = env(a, b);

        BizException ex = assertThrows(BizException.class, () -> e.client().getDocument("doc-404"));
        assertFalse(ex instanceof AiUnavailableException, "404 是业务错误，不是服务不可用");
        assertTrue(ex.getMessage().contains("文档不存在"), "应原样带出 AI 侧给的 detail：" + ex.getMessage());

        assertEquals(1, a.hits());
        assertEquals(0, b.hits(), "业务拒绝换台也一样，没有意义");

        List<Map<String, Object>> snapshot = e.registry().snapshot();
        assertFalse(flag(snapshot, a.url(), "down"),
                "4xx 不能摘除实例（历史上就是这条把健康实例摘掉了）");
        assertEquals(0L, number(snapshot, a.url(), "failures"), "业务拒绝不计失败：" + snapshot);
    }

    // ══════════════════════════════════════════════════════════════
    // 5. 被动半开：摘除到点后自动恢复
    // ══════════════════════════════════════════════════════════════

    @Test
    void 摘除到点后自动半开恢复() throws Exception {
        Stub a = stub();
        Stub b = stub();
        a.respond(500, "{\"message\":\"temporary\"}");
        // 1s 摘除，避免用例等 30s；语义与生产默认 30s 完全一致
        Env e = env(a, b, "least-loaded", 1);

        e.client().listDocuments();
        assertTrue(flag(e.registry().snapshot(), a.url(), "down"), "第一次失败后应摘除 A");

        a.respond(200, "{\"code\":0,\"data\":[]}");
        Thread.sleep(1200);

        // 到点后不需要任何探活线程：acquire 会自然放行，成功即清标记
        e.client().listDocuments();
        assertEquals(2, a.hits(), "摘除到点后应重新尝试 A（被动半开）");
        assertFalse(flag(e.registry().snapshot(), a.url(), "down"), "成功后应清除摘除标记");
    }

    // ══════════════════════════════════════════════════════════════
    // 6. round-robin 回退策略
    // ══════════════════════════════════════════════════════════════

    @Test
    void 回退策略roundRobin按顺序交替() throws Exception {
        Stub a = stub();
        Stub b = stub();
        AiServiceClient client = env(a, b, "round-robin", 30).client();

        client.listDocuments();
        client.listDocuments();
        client.listDocuments();

        assertEquals(2, a.hits(), "round-robin：1、3 次落 A：" + a.paths());
        assertEquals(1, b.hits(), "round-robin：2 次落 B：" + b.paths());
    }

    // ══════════════════════════════════════════════════════════════
    // 7. 扇出对账（缺陷 A）：合并 + 不可达不许判死
    // ══════════════════════════════════════════════════════════════

    @Test
    void 任务对账合并两台并标记不可达() throws Exception {
        Stub a = stub();
        Stub b = stub();
        a.respond(200, """
                {"code":0,"data":[
                  {"task_id":"t1","status":"RUNNING"},
                  {"task_id":"t2","status":"DONE"}]}
                """);
        b.respond(200, """
                {"code":0,"data":[
                  {"task_id":"t1","status":"DONE"},
                  {"task_id":"t3","status":"RUNNING"}]}
                """);
        AiServiceClient client = env(a, b).client();

        AiServiceClient.TaskFanout both = client.listTasksAcross();

        assertTrue(both.allResponded(), "两台都答了：" + both.unreachable());
        assertEquals(3, both.tasks().size(), "按 task_id 合并后应是 3 条：" + both.tasks().keySet());
        // 同一 task_id 取更靠后的状态（两台都持有时的合并口径）
        assertEquals("DONE", AiJson.text(both.tasks().get("t1"), "status"));
        assertEquals("DONE", AiJson.text(both.tasks().get("t2"), "status"));
        assertEquals("RUNNING", AiJson.text(both.tasks().get("t3"), "status"));
        // 条目要能指出"这条是哪台给的"（排障时唯一有用的一列）
        assertNotEquals(AiJson.text(both.tasks().get("t2"), "_instance"),
                AiJson.text(both.tasks().get("t3"), "_instance"),
                "不同实例的任务应带上各自的 _instance");

        // 杀掉一台：这时"查不到"不等于"任务不存在"，调用方必须保持原状
        b.close();
        AiServiceClient.TaskFanout partial = client.listTasksAcross();
        assertFalse(partial.allResponded(), "有实例不可达时 allResponded 必须为 false");
        assertTrue(partial.unreachable().contains(b.url()), "不可达实例要报出来：" + partial.unreachable());
        assertEquals(2, partial.tasks().size(), "仍应返回可达那台的任务：" + partial.tasks().keySet());
    }

    @Test
    void 单条任务对账在某台4xx时继续问下一台() throws Exception {
        Stub a = stub();
        Stub b = stub();
        // A 的任务列表只保留最近 100 条，问不到就 404 —— 这不是"服务坏了"
        a.respond(404, "{\"detail\":\"task not found\"}");
        b.respond(200, "{\"code\":0,\"data\":{\"task_id\":\"t9\",\"status\":\"DONE\"}}");
        Env e = env(a, b);

        AiServiceClient.TaskLookup lookup = e.client().getTaskAcross("t9");

        assertNotNull(lookup.task(), "应能在 B 上查到任务");
        assertFalse(lookup.task().isEmpty(), "应能在 B 上查到任务");
        assertTrue(lookup.allResponded(), "4xx 说明那台答复了（只是没有这条），不算不可达");
        assertTrue(lookup.unreachable().isEmpty(), String.valueOf(lookup.unreachable()));
        assertFalse(flag(e.registry().snapshot(), a.url(), "down"), "4xx 不该摘除 A");
    }

    // ══════════════════════════════════════════════════════════════
    // 工具
    // ══════════════════════════════════════════════════════════════

    private static boolean flag(List<Map<String, Object>> rows, String url, String key) {
        return Boolean.TRUE.equals(row(rows, url).get(key));
    }

    private static long number(List<Map<String, Object>> rows, String url, String key) {
        Object v = row(rows, url).get(key);
        return v instanceof Number n ? n.longValue() : -1L;
    }

    private static Map<String, Object> row(List<Map<String, Object>> rows, String url) {
        return rows.stream().filter(r -> url.equals(r.get("url"))).findFirst()
                .orElseThrow(() -> new AssertionError("快照里没有实例 " + url + "：" + rows));
    }

    /**
     * 真 HTTP 桩：可设定状态码/响应体，可"卡住"一条请求以制造在飞差异。
     *
     * <p>必须给 {@link HttpServer} 装<b>线程池</b> executor：默认实现是单线程派发，
     * 一条被卡住的请求会让第二个请求永远进不来——那会让"分流"用例假失败/假通过。
     */
    private static final class Stub {

        private final HttpServer server;
        private final ExecutorService pool = Executors.newCachedThreadPool();
        private final AtomicInteger hits = new AtomicInteger();
        private final List<String> paths = Collections.synchronizedList(new ArrayList<>());
        private volatile int status = 200;
        private volatile String body = "{\"code\":0,\"data\":[]}";
        private volatile CountDownLatch arrived;
        private volatile CountDownLatch release;

        Stub() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", this::handle);
            server.setExecutor(pool);
            server.start();
        }

        String url() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        int hits() {
            return hits.get();
        }

        List<String> paths() {
            return List.copyOf(paths);
        }

        void respond(int status, String body) {
            this.status = status;
            this.body = body;
        }

        void blockOn(CountDownLatch arrived, CountDownLatch release) {
            this.arrived = arrived;
            this.release = release;
        }

        private void handle(HttpExchange exchange) throws IOException {
            hits.incrementAndGet();
            paths.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            // 必须把请求体读完：multipart 客户端还在写，提前响应会得到 broken pipe
            exchange.getRequestBody().readAllBytes();

            CountDownLatch a = arrived;
            CountDownLatch r = release;
            if (a != null) {
                a.countDown();
                try {
                    r.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }

            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        }

        void close() {
            server.stop(0);
            pool.shutdownNow();
        }
    }
}
