package com.pmgt.ai.module.task;

import com.pmgt.ai.common.config.AiSettings;
import com.pmgt.ai.common.gate.PipelineGate;
import com.pmgt.ai.module.pipeline.PipelineReportClient;
import com.pmgt.ai.module.pipeline.PipelineReporter;
import com.pmgt.ai.module.retrieval.DocIndexer;
import com.pmgt.ai.module.retrieval.DocMeta;
import com.pmgt.ai.module.retrieval.DocMetaStore;
import com.pmgt.ai.module.retrieval.RerankHit;
import com.pmgt.ai.module.retrieval.RetrievalService;
import com.pmgt.ai.module.retrieval.SearchPort;
import com.pmgt.ai.module.retrieval.SearchScope;
import com.pmgt.ai.module.retrieval.VecApi;
import com.pmgt.ai.module.retrieval.VecHealth;
import com.pmgt.ai.module.store.DocStore;
import com.pmgt.ai.testutil.StubHttpServer;
import com.pmgt.ai.testutil.TstRegistry;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 解析链路的<b>收尾闭环</b>：上传 → 解析 → 入库 → <b>可检索、可引用</b>（端到端）。
 *
 * <p>为什么还要这一条：{@code UploadTaskCleanStageTest} 证明了"任务跑完 + 阶段都上报了 + 产物落盘"，
 * 但那都是<b>写入侧</b>的自证。用户真正要的是"传完能问得出答案"，也就是<b>读侧</b>能不能命中
 * 刚才写进去的东西。写入与读取各自"看起来对"、拼起来对不上，是这条链路最容易漏的一类缺陷
 * （切片键口径不一致、元数据没回填、向量只在查询侧补算……每一种都表现为"解析成功但搜不到"）。
 *
 * <p>本用例把四个"必须同时成立"的事实一次性钉住：
 * <ol>
 *   <li><b>切片在库里</b>：{@code DocStore.loadChunks(docId)} 非空且含原文关键词；</li>
 *   <li><b>元数据自证</b>：解析完成即写入 {@code attachment_id}/{@code project_id}
 *       （<b>没有它，带作用域的检索必然空</b>——而"空"会被误读成"文档没解析好"）；</li>
 *   <li><b>向量在入库时算好</b>：{@code work/vectors/<docId>.json} 已生成，且检索期间
 *       {@code ai.vector.lazy_backfill} 保持 0（查询侧补算 = 解析链路漏了向量化）；</li>
 *   <li><b>命中可引用</b>：返回的 {@code chunk_key} 能从入库切片<b>重算出来</b>、页号与原文一致
 *       ——这就是主系统"点击出处跳原文 [P2]"的依据。</li>
 * </ol>
 *
 * <p>另加一条负例：把作用域换成另一个 {@code project_id} 必须 {@code found=0}，
 * 且 {@code ai.retrieval.scope.filtered} 有增长——证明"越界即空"是<b>被硬过滤</b>掉的，
 * 不是碰巧没检索到（后者在数据变多后会突然变成"泄密"）。
 */
class UploadTaskRetrievalE2ETest {

    @TempDir
    Path tmp;

    private static final String TOKEN = "unit-test-token";
    private static final String ATTACHMENT_ID = "ATT-E2E-1";
    private static final String PROJECT_ID = "P1";
    private static final String FILENAME = "履约保证金条款.pdf";

    /** 只出现在第 2 页的稀有词：关键词召回的落点，也是"引用回原文"的校验点。 */
    private static final String KEYWORD = "履约保证金";

    private record Env(AiSettings settings, UploadTaskService service, ThreadPoolTaskExecutor executor,
                       DocStore docs, DocMetaStore metaStore, RetrievalService retrieval,
                       SimpleMeterRegistry meters) {
    }

    private Env env(StubHttpServer server) {
        AiSettings settings = new AiSettings();
        settings.setWorkDir(tmp);
        settings.getRetrieval().setBackend("local");
        settings.getLimits().setBatchAcquireMs(3000);
        settings.getPipeline().setEnabled(true);
        settings.getPipeline().setBaseUrl(server.baseUrl());
        settings.getPipeline().setServiceToken(TOKEN);
        settings.getPipeline().setMdc(false);
        settings.getPipeline().setTimeoutSeconds(2);
        // 清洗关闭（默认口径）：本用例只关心"解析产物能不能被检索到"，
        // 清洗是否生效由 UploadTaskCleanStageTest 负责，两条用例各管一段，互不干扰。
        settings.getPipeline().setCleanRev(0);
        settings.getClean().setEnabled(false);

        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        PipelineGate gate = new PipelineGate(settings, meters);
        PipelineReporter reporter = new PipelineReporter(settings, new PipelineReportClient(settings, meters));
        DocStore docs = new DocStore(tmp.resolve("docs"));
        DocMetaStore metaStore = new DocMetaStore(tmp);
        RetrievalService retrieval = new RetrievalService(settings, new StubVec(), docs, null,
                TstRegistry.l2(settings), meters, metaStore);
        DocIndexer indexer = new DocIndexer(settings, docs, retrieval, null, meters, metaStore);

        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(4);
        executor.setThreadNamePrefix("pm-ai-e2e-test-");
        executor.initialize();

        UploadTaskService service = new UploadTaskService(settings,
                new UploadTaskCleanStageTest.StubReader(), new UploadTaskCleanStageTest.StubPdfReader(),
                docs, indexer, executor, meters, gate, reporter);
        // ⚠️ 必须注入：recordDocMeta 在 docMetaStore==null 时直接 return，
        // 于是"解析成功、元数据为空"，带作用域的检索会一条都查不到（且 note 说"作用域内没有切片"，
        // 看起来像解析没入库）。生产由 Spring setter 注入，这里显式对齐生产装配。
        service.setDocMetaStore(metaStore);
        return new Env(settings, service, executor, docs, metaStore, retrieval, meters);
    }

    /**
     * 造一份三页的"合同"：第 1 页价款、<b>第 2 页只有它含"履约保证金"</b>、第 3 页质保。
     *
     * <p>按 {@code StubReader} 的约定：以"某某项目招标文件"开头的行是页首（页分隔符）。
     */
    private Path upload() throws Exception {
        Path file = Files.createTempFile(tmp, "e2e-", ".pdf");
        String text = """
                某某项目招标文件 第 1 页
                第一章 合同价款
                合同总价为人民币 7,982,300.00 元，按进度分三期支付。
                某某项目招标文件 第 2 页
                第三章 履约保证金
                乙方应在签订合同前提交履约保证金，金额为合同总价的百分之五。
                履约保证金在项目验收合格后无息退还。
                某某项目招标文件 第 3 页
                第四章 质量保证
                质保期为验收合格之日起十二个月。
                """;
        Files.writeString(file, text, StandardCharsets.UTF_8);
        return file;
    }

    private static void awaitFinished(UploadTask task) throws Exception {
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            String status = task.getStatus();
            if ("DONE".equals(status) || "FAILED".equals(status) || "CANCELLED".equals(status)
                    || "PARTIAL".equals(status)) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("任务未在 15s 内结束，当前状态=" + task.getStatus() + " err=" + task.getError());
    }

    private static double counter(SimpleMeterRegistry meters, String name) {
        Counter counter = meters.find(name).counter();
        assertNotNull(counter, "指标未注册：" + name);
        return counter.count();
    }

    @Test
    @DisplayName("上传→解析→入库→可检索：命中自己 + chunk_key/页号可回查原文 + 元数据生效 + 越界即空")
    void parsedDocumentIsSearchableAndCitable() throws Exception {
        UploadTask task;
        List<String> requests;
        Env env;
        try (StubHttpServer server = new StubHttpServer(
                (method, path, body) -> "{\"code\":0,\"message\":\"ok\",\"data\":{}}")) {
            env = env(server);
            try {
                task = env.service.submit(upload(), FILENAME, 4096L, 150, PROJECT_ID, null, "run-e2e", ATTACHMENT_ID);
                awaitFinished(task);
            } finally {
                env.executor.shutdown();
            }
            requests = new ArrayList<>(server.requests());
        }

        assertEquals("DONE", task.getStatus(), () -> "任务应成功：" + task.getError());
        String docId = task.getDocId();
        assertNotNull(docId, "解析完成必须给出 doc_id（下游全部靠它定位）");

        // ── 1. 写入侧：切片真的在库里，且带原文 ──────────────────────────
        List<DocStore.Chunk> chunks = env.docs.loadChunks(docId);
        assertFalse(chunks.isEmpty(), "解析完成必须留下可检索切片");
        assertTrue(chunks.stream().anyMatch(c -> c.text().contains(KEYWORD)),
                () -> "切片里必须保留原文关键词「" + KEYWORD + "」；实际="
                        + chunks.stream().map(DocStore.Chunk::text).toList());

        // 五阶段都跑到终态（EMBED/INDEX 是"可检索"的前置条件，缺一个都不该出现 DONE）
        for (String stage : List.of("EMBED", "INDEX")) {
            String report = requests.stream()
                    .filter(r -> r.contains("/stages/" + stage) && r.contains("\"DONE\""))
                    .findFirst().orElseThrow(() -> new AssertionError(stage + " 必须上报 DONE：" + requests));
            // 阶段上报本身不带 doc_id（只有 counters/digest——doc_id 属于产物，不属阶段），
            // 所以"写进去的就是查得到的这一份"由下面的读侧断言来钉。
            assertTrue(report.contains("\"counters\"") || report.contains("\"output_digest\""), report);
        }

        // ── 2. 元数据自证：作用域过滤的事实来源（缺失 ⇒ 带作用域检索必然空）──
        DocMeta meta = env.metaStore.get(docId);
        assertEquals(ATTACHMENT_ID, meta.attachmentId(), "解析完成必须自证 attachment_id");
        assertEquals(PROJECT_ID, meta.projectId(), "解析完成必须自证 project_id");

        // ── 3. 向量在入库时就算好了（不是查询侧补算）──
        Path vectors = env.retrieval.vectorPath(docId);
        assertTrue(Files.isRegularFile(vectors),
                "EMBED 阶段必须落下向量缓存：" + vectors + "（否则每次提问都要重算全库）");

        // ── 4. 读侧：命中自己 ───────────────────────────────────────────
        SearchPort.SearchResult result = env.retrieval.searchInScope(KEYWORD, 5,
                SearchScope.of(null, Set.of(ATTACHMENT_ID), Set.of(PROJECT_ID)));
        assertTrue(result.found() > 0, () -> "按「附件 + 项目」检索必须命中刚才解析的文档：" + result.note());
        assertEquals(docId, result.hits().get(0).docId(),
                () -> "首条命中应当就是这份文档（关键词只在第 2 页出现）：" + result.hits());
        assertTrue(result.hits().stream().allMatch(h -> docId.equals(h.docId())),
                "作用域内只有这一份文档，不能有别的 doc_id 混进来");

        SearchPort.Hit top = result.hits().get(0);
        assertTrue(top.text().contains(KEYWORD), () -> "命中片段必须含关键词：" + top.text());
        assertEquals(FILENAME, top.filename(), "出处要能显示文件名");
        assertTrue(top.pageNo() >= 1, "出处必须带页号（[P" + top.pageNo() + "]）");
        assertNotNull(top.chunkKey());
        assertFalse(top.chunkKey().isBlank(), "命中必须带 chunk_key（主系统据此回查原文）");

        // ── 5. 引用可回查：chunk_key 能从入库切片重算出来，页号与原文一致 ──
        DocStore.Chunk cited = chunks.stream()
                .filter(c -> RetrievalService.chunkKey(c).equals(top.chunkKey()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("返回的 chunk_key 无法在入库切片里复现（键口径漂移？）："
                        + top.chunkKey()));
        assertEquals(top.pageNo(), cited.pageNo(), "引用页号必须与切片页号一致（否则点出处跳错页）");
        assertTrue(cited.text().contains(KEYWORD), "回查到的切片就是原文那一段");

        // 检索期间不该有查询侧补算：EMBED 已经在解析时做完了
        assertEquals(0.0, counter(env.meters, "ai.vector.lazy_backfill"), 1e-9,
                "检索触发了懒补算 ⇒ 解析链路的向量化漏了切片");

        // ── 6. 负例：作用域越界即空，且是"被硬过滤"而不是"库里没有" ──────
        double filteredBefore = counter(env.meters, "ai.retrieval.scope.filtered");
        SearchPort.SearchResult outOfScope = env.retrieval.searchInScope(KEYWORD, 5,
                SearchScope.of(null, Set.of(ATTACHMENT_ID), Set.of("P2")));
        assertEquals(0, outOfScope.found(), () -> "换一个项目 id 必须查不到：" + outOfScope.hits());
        assertTrue(outOfScope.note().contains("作用域内没有可检索的切片"),
                () -> "越界要说清是作用域问题（不能让人以为是文档没解析好）：" + outOfScope.note());
        assertTrue(counter(env.meters, "ai.retrieval.scope.filtered") > filteredBefore,
                "越界切片必须被硬过滤计数（越界即空要有可观测依据）");
    }

    // ══════════════════════════════════════════════════════════════
    // 替身（都离线）
    // ══════════════════════════════════════════════════════════════

    /**
     * 向量/重排替身：向量用"长度"做伪向量（余弦恒 0，于是<b>向量那一路贡献不了排序</b>），
     * 重排按"是否含关键词"打分——把相关性判断交给确定性规则，
     * 这样"首条命中就是含关键词的那一页"这个断言才是可复现的，不依赖模型。
     */
    static final class StubVec implements VecApi {

        @Override
        public List<float[]> embedTexts(List<String> texts, String instruction) {
            List<float[]> out = new ArrayList<>();
            for (String text : texts) {
                out.add(new float[] {text.length(), 1f});
            }
            return out;
        }

        @Override
        public List<RerankHit> rerank(String query, List<String> documents, Integer topK) {
            List<RerankHit> hits = new ArrayList<>();
            for (int i = 0; i < documents.size(); i++) {
                boolean relevant = documents.get(i).contains(KEYWORD);
                hits.add(new RerankHit(i, relevant ? 1.0 : 0.1, 0));
            }
            // 真按分数降序返回（服务端口径：上游按原顺序返回 results，调用方用 index 回查候选）
            hits.sort(Comparator.comparingDouble((RerankHit h) -> -h.relevanceScore()));
            return hits;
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
