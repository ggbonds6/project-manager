package com.pmgt.ai.common.gate;

import com.pmgt.ai.common.config.AiSettings;
import com.pmgt.ai.common.model.ModelRegistry;
import com.pmgt.ai.module.retrieval.EmbedBatcher;
import com.pmgt.ai.module.retrieval.RerankHit;
import com.pmgt.ai.module.retrieval.VecApi;
import com.pmgt.ai.module.retrieval.VecHealth;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>H1 守卫 × 自建线程池</b>的跨线程用例（2026-11-02 线上事故的回归钉）。
 *
 * <p>事故形态：任务线程合法持着 L1 permit，但 embed/OCR 在 {@code pm-ai-embed-*} /
 * {@code platform-ocr-*} 上跑；H1 判据当时是"本线程"的 ThreadLocal ⇒ 池线程一律被判违规，
 * 表现为"文本 PDF 在 EMBED 失败、扫描件 OCR 全页为空"。
 *
 * <p>本类<b>开启</b> H1 守卫（生产恒为开启），并同时钉住四件事：
 * <ol>
 *   <li>池线程不携带上下文 ⇒ 必须被拒（守卫不能被"修没了"）；</li>
 *   <li>用 {@link PipelineGate#wrap} 提交 ⇒ 必须放行，且归还后池线程不残留上下文；</li>
 *   <li>显式旁路（{@code withL1Bypass}）也能穿过池（{@code /ocr/file} 依赖这条）；</li>
 *   <li>{@code ai.gate.enabled=false} 时模型调用照样能跑（否则"关闸门"比"开闸门"更糟）。</li>
 * </ol>
 */
class GateContextCrossThreadTest {

    private AiSettings settings;
    private PipelineGate gate;
    private ModelRegistry models;
    private ExecutorService pool;

    @BeforeEach
    void setUp() {
        // 生产恒为开启；其它用例为了单独验 L2 会关掉它，这里必须显式打开
        ModelRegistry.setH1GuardEnabled(true);
        settings = new AiSettings();
        settings.getGate().setEnabled(true);
        settings.getLimits().setBatchAcquireMs(2000);
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        gate = new PipelineGate(settings, meters);
        models = new ModelRegistry(settings, meters);
        AtomicInteger seq = new AtomicInteger();
        pool = Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "gate-test-pool-" + seq.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
        ModelRegistry.setH1GuardEnabled(true);
    }

    /** 池线程直接调模型（不 wrap）——必须被 H1 守卫拒绝。 */
    @Test
    @DisplayName("池线程不带上下文：H1 守卫必须拒绝（守卫不能被改没）")
    void poolThreadWithoutContextIsRejected() {
        Future<String> future = pool.submit(
                () -> models.callInteractive(ModelRegistry.Kind.CHAT, () -> "ok"));
        ExecutionException error = assertThrows(ExecutionException.class,
                () -> future.get(5, TimeUnit.SECONDS));
        assertTrue(error.getCause() instanceof IllegalStateException, error.getCause().toString());
        assertTrue(error.getCause().getMessage().contains("H1"),
                "错误文案必须点名 H1（便于运维定位）：" + error.getCause().getMessage());
    }

    /** 用 wrap 提交——池线程借用任务线程的 L1 permit 放行；归还后不留残影。 */
    @Test
    @DisplayName("wrap 提交：池线程继承 L1 上下文并放行；归还后不残留")
    void wrappedPoolTaskInheritsAdmission() throws Exception {
        try (GateResult admission = gate.admit(GateChannel.BATCH_PARSE, "55", 0, 2000)) {
            assertTrue(admission.admitted(), admission.describe());
            Future<String> future = pool.submit(PipelineGate.wrap(
                    () -> models.callInteractive(ModelRegistry.Kind.CHAT, () -> "ok")));
            assertEquals("ok", future.get(5, TimeUnit.SECONDS));
        }
        assertEquals(0, models.h1Violations(), "合法路径不应产生 H1 违规计数");

        // permit 归还后，池线程不得残留上下文（否则就是"串味"，比报错更危险）
        Future<String> afterRelease = pool.submit(
                () -> models.callInteractive(ModelRegistry.Kind.CHAT, () -> "ok"));
        assertThrows(ExecutionException.class, () -> afterRelease.get(5, TimeUnit.SECONDS));
    }

    /** 显式旁路必须能穿过线程池（/ocr/file 与 /health 探活依赖这条）。 */
    @Test
    @DisplayName("withL1Bypass：旁路上下文可穿过线程池")
    void bypassCrossesPool() {
        String value = PipelineGate.withL1Bypass(() -> {
            try {
                return pool.submit(PipelineGate.wrap(
                        () -> models.callInteractive(ModelRegistry.Kind.CHAT, () -> "ok")))
                        .get(5, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException("旁路穿池失败：" + e.getMessage(), e);
            }
        });
        assertEquals("ok", value);
        assertEquals(0, models.h1Violations());
    }

    /** 关闭 L1 闸门（灰度/排障开关）时，模型调用不能被守卫挡住。 */
    @Test
    @DisplayName("ai.gate.enabled=false：admit 返回可识别的旁路上下文，模型调用放行")
    void disabledGateDoesNotRejectModelCalls() {
        settings.getGate().setEnabled(false);
        try (GateResult admission = gate.admit(GateChannel.BATCH_PARSE, "55", 0, 0)) {
            assertTrue(admission.admitted());
            assertEquals("ok", models.callInteractive(ModelRegistry.Kind.CHAT, () -> "ok"));
        }
        // 归还后回到"无上下文"，裸调应再次被拒（说明关闭闸门不是永久开后门）
        assertThrows(IllegalStateException.class,
                () -> models.callInteractive(ModelRegistry.Kind.CHAT, () -> "ok"));
    }

    /** 没有上下文时 wrap 不能凭空造一个（否则守卫形同虚设）。 */
    @Test
    @DisplayName("无上下文时 wrap 不伪造上下文：池任务仍被拒")
    void wrapWithoutContextDoesNotInventOne() {
        Future<?> future = pool.submit(PipelineGate.wrap(
                () -> models.callInteractive(ModelRegistry.Kind.CHAT, () -> "ok")));
        assertThrows(ExecutionException.class, () -> future.get(5, TimeUnit.SECONDS));
    }

    /** 真实受害链路之一：EmbedBatcher 的 pm-ai-embed-* 池。 */
    @Test
    @DisplayName("EmbedBatcher：在 L1 准入内批量向量化通过（pm-ai-embed-* 池不触发 H1）")
    void embedBatcherRunsInsideAdmission() {
        EmbedBatcher batcher = new EmbedBatcher(new StubVec(), models);
        try {
            List<float[]> vectors;
            try (GateResult admission = gate.admit(GateChannel.BATCH_PARSE, "55", 0, 2000)) {
                assertTrue(admission.admitted(), admission.describe());
                vectors = batcher.embedAll(List.of("切片一", "切片二", "切片三"));
            }
            assertEquals(3, vectors.size());
            assertEquals(0, models.h1Violations(), "向量化不得产生 H1 违规");
        } finally {
            batcher.shutdown();
        }
    }

    /** 离线向量替身：不发任何请求，只回固定维度的向量。 */
    private static final class StubVec implements VecApi {

        @Override
        public List<float[]> embedTexts(List<String> texts, String instruction) {
            List<float[]> out = new ArrayList<>(texts.size());
            for (int i = 0; i < texts.size(); i++) {
                out.add(new float[] {i, i + 1, i + 2});
            }
            return out;
        }

        @Override
        public List<RerankHit> rerank(String query, List<String> documents, Integer topK) {
            return List.of();
        }

        @Override
        public VecHealth health(double timeoutSeconds) {
            return new VecHealth(true, "stub", List.of());
        }

        @Override
        public double cosine(float[] a, float[] b) {
            return 0;
        }
    }
}
