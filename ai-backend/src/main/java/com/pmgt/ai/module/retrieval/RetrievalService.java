package com.pmgt.ai.module.retrieval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.pmgt.ai.common.config.AiSettings;
import com.pmgt.ai.common.model.ModelRegistry;
import com.pmgt.ai.module.chunk.DocumentChunker;
import com.pmgt.ai.module.pipeline.PipelineRev;
import com.pmgt.ai.module.store.DocStore;
import com.pmgt.ai.module.store.StoredDoc;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 检索链路：向量召回 + 关键词召回 → 去重融合 → Reranker 精排。
 *
 * <p>手册：{@code Qwen3-VL-Embedding-Reranker调用手册.md} §5（召回 50~100 条 → 重排取 Top 5~10）。
 *
 * <p>三步：
 * <ol>
 *   <li><b>召回</b>：向量（Qwen3-VL-Embedding-8B）与关键词（字符 2-gram + IDF，不引分词库）各取一批；</li>
 *   <li><b>融合</b>：按 {@code (docId, pageNo, 文本 sha1 前 12 位)} 去重——向量命中的优先（语义召回），
 *       关键词命中补齐（各取 recall 与 recall/2）；</li>
 *   <li><b>精排</b>：Reranker（Qwen3-VL-Reranker-8B）逐对打分，取 topK。</li>
 * </ol>
 *
 * <p>三条设计约束（来自《知识库总体架构与演进路线》）：
 * <ul>
 *   <li>向量与索引都是<b>可重建物</b>，所以缓存在 {@code workDir/vectors/} 下，删掉重算即可，不进主系统；</li>
 *   <li>索引后端可切：{@code local}（进程内余弦，当前默认、零部署）→ {@code opensearch}
 *       （<b>正式选型</b>，集群尚未部署，见 {@link OpenSearchIndex} 的"未实测"标注）；
 *       {@code backend=opensearch} 时向量召回走集群 kNN，绝不静默退回 local；</li>
 *   <li>向量服务不可用时<b>退化为关键词检索</b>并在结果里写明原因。</li>
 * </ul>
 *
 * <p><b>有意偏离 Python 版的一处：全角/半角标点折叠</b>（2026-09-20 加，<b>别改回去"对齐 Python"</b>）。
 * Python 版的关键词那一路直接 {@code term in text} 匹配，而文档正文里全角标点很常见
 * （平台 OCR 实测就产出 {@code 中标金额：人民币 7，982，300.00 元}，全角逗号）。于是用半角
 * {@code 7,982,300.00} 去查时关键词那一路<b>直接漏召回</b>，本轮验收里模型也因此把金额标注成
 * "格式存疑"。所以这里：{@link #fold(String)} 把全角标点折叠成半角，<b>查询与切片文本都折叠后再匹配</b>。
 * 折叠只发生在打分/匹配的临时副本上——<b>不改原文、不改向量缓存、返回的 {@code text} 一律是原文</b>
 * （模型要看到文档原样，才能自己判断金额写法）。这是 Python 版同样存在的缺陷，Java 版修掉。
 *
 * <p><b>为什么检索降级可以接受、OCR 降级不可以</b>（Python 版注释里的原话，必须保留）：
 * 检索降级后答案<b>仍然带页码来源</b>，召回只是变少——"没找到"是<b>可见的</b>；
 * 而 OCR 降级会产出"看起来对但实际编造"的文本，错误被藏在结果里。所以这里降级 + note 说明即可，
 * OCR 那边必须让失败页显式暴露 error。
 */
@Slf4j
@Service
public class RetrievalService implements SearchPort {

    /** 单个检索片段返回给模型的最大字数——太长会白占上下文。 */
    public static final int MAX_SNIPPET_CHARS = 500;

    private static final int HARD_MAX_TOP_K = 10;

    /**
     * 高频但无区分度的二元组，降权用（没有分词库时的粗糙替代）。
     * 表内容与 Python {@code retrieval._STOP_BIGRAMS} 逐字一致。
     */
    private static final Set<String> STOP_BIGRAMS = Set.of(
            "的是", "了的", "和和", "在在", "有有", "我我", "你你", "他他",
            "什么", "怎么", "哪些", "哪个", "如何", "请问", "告诉");

    /**
     * 英文/数字整词：对应 Python 里的 {@code [a-z0-9][a-z0-9\-\.]*}。
     *
     * <p>中文走 2-gram，英文与编号（如 {@code ZB-2025-0821}）必须整体保留——
     * 拆成单字符会让"招标编号"这类精确检索失效。
     */
    private static final Pattern ENGLISH_TERM = Pattern.compile("[a-z0-9][a-z0-9\\-.]*");

    /**
     * 全角 ASCII 区起点（U+FF01）与偏移：{@code U+FF01..U+FF5E} 一段整体减 {@code 0xFEE0} 就是半角
     * {@code U+0021..U+007E}，所以 {@code ，．：；（）％／－} 与全角字母数字一次性全覆盖，不用逐个映射。
     */
    private static final char FULLWIDTH_START = '\uFF01';
    private static final char FULLWIDTH_END = '\uFF5E';
    private static final char FULLWIDTH_OFFSET = 0xFEE0;

    /** 表意空格（U+3000）→ 半角空格：全角空格当普通字符看，查询/正文任何一侧用了都能对上。 */
    private static final char IDEOGRAPHIC_SPACE = '\u3000';

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final AiSettings settings;
    private final VecApi vec;
    private final DocStore docStore;
    private final OpenSearchIndex openSearchIndex;
    private final ModelRegistry models;
    private final DocMetaStore docMetaStore;
    private final EmbedBatcher embedBatcher;
    private final Counter lazyBackfill;
    private final Counter scopeFiltered;

    /**
     * 索引是否已经"确保存在"过（进程内一次性懒初始化）。
     *
     * <p>为什么懒：集群没部署时**启动不能让服务起不来**（开发机就没有集群），
     * 所以只有第一次真的走到 OpenSearch 检索时才会建索引；建过之后不再每次检索都 HEAD 一次。
     */
    private volatile boolean indexEnsured;

    /** 生产装配（Spring）。{@code models}/{@code registry} 由容器注入，指标落到 actuator 的注册表。 */
    @Autowired
    public RetrievalService(AiSettings settings, VecApi vec, OpenSearchIndex openSearchIndex,
                            ModelRegistry models, MeterRegistry registry, DocMetaStore docMetaStore) {
        this(settings, vec, DocStore.underWorkDir(settings.getWorkDir()), openSearchIndex, models, registry,
                docMetaStore);
    }

    /** 测试用：显式指定文档库与索引适配层（不接监控与信号量，行为与生产一致但指标落进程内注册表）。 */
    public RetrievalService(AiSettings settings, VecApi vec, DocStore docStore, OpenSearchIndex openSearchIndex) {
        this(settings, vec, docStore, openSearchIndex, ModelRegistry.offline(settings), new SimpleMeterRegistry(),
                new DocMetaStore(settings.getWorkDir()));
    }

    /** 全部装配点（生产/测试最终都走这里）。 */
    public RetrievalService(AiSettings settings, VecApi vec, DocStore docStore, OpenSearchIndex openSearchIndex,
                            ModelRegistry models, MeterRegistry registry, DocMetaStore docMetaStore) {
        // 切片键形态与流水线版本在这里"激活"（设计 §3.3.3）：chunkKey 是 static 纯函数，
        // 它的调用点遍布入库/重建/检索/OpenSearch 文档组装，显式传参会漏传 ⇒ 同一份切片算出两个键。
        // 所以用进程内唯一的当前口径（只有两个字段、启动后不再变化；"改配置要重启"与设计 §5.6 一致）。
        PipelineRev.activate(settings);
        this.settings = settings;
        this.vec = vec;
        this.docStore = docStore;
        this.openSearchIndex = openSearchIndex;
        this.models = models;
        this.docMetaStore = docMetaStore == null ? new DocMetaStore(settings.getWorkDir()) : docMetaStore;
        this.embedBatcher = new EmbedBatcher(vec, models);
        MeterRegistry meterRegistry = registry == null ? new SimpleMeterRegistry() : registry;
        // P0-3：向量化前移之后，"查询侧补算"应当是**例外**而非常态——
        // 所以这里既计日志又计指标（懒补算一旦持续 >0，说明解析路径漏了向量）。
        this.lazyBackfill = Counter.builder("ai.vector.lazy_backfill")
                .description("检索时才发现缺向量、被查询侧补算的切片数（正常应为 0）")
                .register(meterRegistry);
        this.scopeFiltered = Counter.builder("ai.retrieval.scope.filtered")
                .description("被作用域硬过滤掉的切片数（越界即空的可观测依据）")
                .register(meterRegistry);
    }

    @PreDestroy
    void shutdown() {
        embedBatcher.shutdown();
    }

    // ══════════════════════════════════════════════════════════════
    // 对外：混合检索
    // ══════════════════════════════════════════════════════════════

    @Override
    public SearchResult search(String query, Integer topK, String docId) {
        return search(query, topK, docId, null);
    }

    /**
     * 混合检索：向量 + 关键词召回 → Reranker 精排 → topK。
     *
     * @param recall 覆盖召回应返回的条数；{@code null} 用配置（默认 50，见
     *               {@link AiSettings.Retrieval#getRecallMode()} 的降配开关）
     */
    public SearchResult search(String query, Integer topK, String docId, Integer recall) {
        // docId 是**硬约束**（不是提示词级）：下推成 SearchScope 之后，
        // 本地路径与 OpenSearch 路径都会在检索前把范围收窄到这份文档。
        SearchScope scope = (docId == null || docId.isBlank())
                ? SearchScope.empty() : SearchScope.ofDocIds(List.of(docId));
        return searchInScope(query, topK, scope, recall);
    }

    /**
     * 带<b>显式作用域</b>的检索（{@code doc_ids} / {@code attachmentIds} / {@code projectId}）。
     *
     * <p>作用域是<b>硬约束</b>：越界的切片在**召回之前**被排除（本地路径按元数据交集过滤，
     * OpenSearch 路径下推成 kNN 的 {@code filter}），因此"作用域外的文档不可能被返回"。
     * 元数据缺失的文档在带约束的维度上<b>视为越界</b>（缺失 ≠ 通配）。
     *
     * <p>⚠️ 把主系统 {@code /chat} 请求里的 {@code doc_ids} 一路接到这里（P1-3"检索级硬作用域"）
     * 需要动 {@code ToolAgent}/{@code QaService} 的签名，<b>不在本轮 P0 范围内</b>——
     * 本轮先把"接缝 + 两条后端的下推"做出来（模型给的 {@code doc_id} 已经是硬约束）。
     */
    @Override
    public SearchResult searchInScope(String query, Integer topK, SearchScope scope) {
        return searchInScope(query, topK, scope, null);
    }

    /** 同上，可覆盖召回条数（重建索引/评测用）。 */
    public SearchResult searchInScope(String query, Integer topK, SearchScope scope, Integer recall) {
        String q = query == null ? "" : query.strip();
        if (q.isEmpty()) {
            return new SearchResult(0, List.of(), "none", false, "查询为空");
        }

        // 配了未支持/未配置的后端就直接失败（不静默降级），错误由调用方暴露给使用者
        checkBackend();

        SearchScope effectiveScope = scope == null ? SearchScope.empty() : scope;
        boolean osCandidates = usesOsCandidates();

        List<DocStore.Chunk> chunks;
        List<String> chunkKeys;
        Map<String, Double> kw;
        Map<String, Double> vecScore = new LinkedHashMap<>();
        boolean vectorsUsed = false;
        String note = "";
        int k = Math.max(1, Math.min(topK != null ? topK : settings.getRetrieval().getTopK(), HARD_MAX_TOP_K));
        int effectiveRecall = Math.max(k, recall != null ? recall : effectiveRecall());

        if (osCandidates) {
            // ── OS 驱动候选（无状态化 B/M2，2026-11-04）：候选直接来自 OpenSearch，
            //    不再读实例本地 work/docs——任意副本检索结果一致、本地缓存清空不影响检索。──
            int candidateLimit = Math.max(k, settings.getRetrieval().getOsCandidateLimit());
            OpenSearchIndex.ScopeChunks loaded = openSearchIndex.chunksOfScope(effectiveScope, candidateLimit);
            chunks = loaded.chunks();
            chunkKeys = loaded.keys();
            if (chunks.isEmpty()) {
                return new SearchResult(0, List.of(), "none", false, effectiveScope.constrained()
                        ? "作用域内没有可检索的切片（scope: " + effectiveScope.describe()
                                + "）——越界即空，不退回全库（元数据缺失的文档按越界处理）"
                        : "索引里还没有切片（先上传并解析文档；存量可跑 POST /admin/reindex 补写）");
            }
            if (chunks.size() >= candidateLimit) {
                log.warn("OS 候选达到上界 {}（作用域更大，关键词那一路的候选池被截断；向量召回不受影响）",
                        candidateLimit);
            }
            // 作用域过滤已在 chunksOfScope 的 bool.filter 下推完成（与 kNN 的 filterOf 同一套子句、
            // 同一"缺失 ≠ 通配"语义），不再走本地 DocMetaStore 过滤。
            kw = keywordScores(q, chunks, chunkKeys);
            vecScore.putAll(recallByOsCandidates(q, effectiveRecall, effectiveScope));
            vectorsUsed = !vecScore.isEmpty();
            note = "候选与召回均由 OpenSearch 驱动（无状态检索：不依赖实例本地文档）";
            if (settings.getOpenSearch().isHybrid()) {
                note = note + "；hybrid（BM25+kNN）已开启";
            }
        } else {
            // ── 本地候选（改造前行为逐字保留：AI_RETRIEVAL_SOURCE=local 的回退口径）──
            chunks = loadChunks(effectiveScope);
            if (chunks.isEmpty()) {
                return new SearchResult(0, List.of(), "none", false, effectiveScope.constrained()
                        ? "作用域内没有可检索的切片（scope: " + effectiveScope.describe()
                                + "）——越界即空，不退回全库（元数据缺失的文档按越界处理）"
                        : "文档库里还没有切片（先上传并解析文档）");
            }

            // ── 作用域硬过滤：先过滤再检索（两条后端都必须在这里收窄）──
            if (effectiveScope.constrained()) {
                Map<String, DocMeta> metas = docMetaStore.all();
                List<DocStore.Chunk> inScope = new ArrayList<>(chunks.size());
                for (DocStore.Chunk chunk : chunks) {
                    if (effectiveScope.matches(chunk.docId(),
                            metas.getOrDefault(chunk.docId(), DocMeta.EMPTY))) {
                        inScope.add(chunk);
                    }
                }
                scopeFiltered.increment(Math.max(0, chunks.size() - inScope.size()));
                chunks = inScope;
                if (chunks.isEmpty()) {
                    return new SearchResult(0, List.of(), "none", false,
                            "作用域内没有可检索的切片（scope: " + effectiveScope.describe()
                                    + "；元数据缺失的文档按越界处理，见 PUT /documents/{docId}/meta）");
                }
            }

            chunkKeys = chunks.stream().map(RetrievalService::chunkKey).toList();
            kw = keywordScores(q, chunks, chunkKeys);

            try {
                if (usesOpenSearch()) {
                    // ── 在线路由：向量召回交给 OpenSearch kNN（索引里找；缺失的切片幂等 upsert 进去）──
                    vecScore.putAll(recallByOpenSearch(chunks, q, effectiveRecall, effectiveScope));
                    vectorsUsed = !vecScore.isEmpty();
                    // 这条路径已接线，但**未实测**（集群部署后要按《OpenSearch部署与接入.md》做 top-k 一致性验证）：
                    // 把话写进 note，别让使用者以为是验证过的能力
                    note = "OpenSearch 路由已接线（**未实测**：未对真集群跑过 top-k 一致性验证，"
                            + "口径见 docs/OpenSearch部署与接入.md 步骤 19）";
                    if (settings.getOpenSearch().isHybrid()) {
                        note = note + "；hybrid（BM25+kNN）已开启";
                    }
                } else {
                    // ── local：进程内余弦 + workDir/vectors 缓存 ──
                    Map<String, float[]> vectors = embedChunksForQuery(chunks);
                    List<float[]> queryVectors = vec.embedTexts(List.of(q), null);
                    if (!queryVectors.isEmpty()) {
                        float[] queryVector = queryVectors.get(0);
                        for (DocStore.Chunk chunk : chunks) {
                            float[] vector = vectors.get(chunkKey(chunk));
                            if (vector != null) {
                                vecScore.put(chunkKey(chunk), vec.cosine(queryVector, vector));
                            }
                        }
                    }
                    vectorsUsed = !vecScore.isEmpty();
                }
            } catch (VecClient.VecException e) {
                // ⚠️ 降级边界：local 路径上的向量服务不可用 → 降级为关键词检索（note 写明原因）。
                // **但 opensearch 路径上的失败不降级**：集群不可达时退回"进程内算"正是最危险的那种
                // 静默降级（"以为在用集群"），必须显式抛给使用者；而且目标集群里可能已经有几十万切片，
                // 关键词那一路根本召回不全，给出部分结果比报错更容易误导。
                if (usesOpenSearch()) {
                    throw e;
                }
                note = "向量服务不可用（" + e.getMessage() + "），本次仅用关键词召回";
            }
        }

        Map<String, DocStore.Chunk> byKey = new LinkedHashMap<>();
        for (int i = 0; i < chunks.size() && i < chunkKeys.size(); i++) {
            byKey.putIfAbsent(chunkKeys.get(i), chunks.get(i));
        }

        // 融合：向量榜（语义）在前，关键词榜（字面）补齐，去重靠 LinkedHashSet 的插入顺序
        Set<String> candidates = new LinkedHashSet<>(topKeys(vecScore, effectiveRecall));
        candidates.addAll(topKeys(kw, Math.max(1, effectiveRecall / 2)));

        if (candidates.isEmpty()) {
            return new SearchResult(
                    0,
                    List.of(),
                    vectorsUsed ? "hybrid" : "keyword",
                    false,
                    note.isEmpty() ? "没有检索到相关内容" : note);
        }

        boolean reranked = false;
        List<Map.Entry<String, Double>> order;
        List<String> candidateList = new ArrayList<>(candidates);
        // P0-7：把"每次检索的重排对数"写进日志与指标——它同时是**降配 RETRIEVAL_RECALL 的收益口径**
        // （对数 ÷ 实测 24 对/s = 重排耗时；一次问答 ≈ 2 次检索）。
        log.info("检索重排候选 {} 对（召回 recall={}；候选 = 向量榜 + 关键词榜去重；"
                        + "平台实测约 24 对/s ⇒ 预计耗时 {}s），一次问答通常触发 2 次检索",
                candidateList.size(), effectiveRecall,
                Math.round(candidateList.size() / 24.0 * 10) / 10.0);
        try {
            List<String> texts = candidateList.stream().map(key -> byKey.get(key).text()).toList();
            List<RerankHit> hits = vec.rerank(q, texts, k);
            // ⚠️ hit.index() 是**入参下标**，不是排名——上游按原顺序返回 results（见 vec_client.py 注释）
            order = new ArrayList<>();
            for (RerankHit hit : hits) {
                if (hit.index() >= 0 && hit.index() < candidateList.size()) {
                    order.add(Map.entry(candidateList.get(hit.index()), hit.relevanceScore()));
                }
            }
            reranked = true;
        } catch (VecClient.VecException e) {
            String reason = "重排服务不可用（" + e.getMessage() + "），按召回分数排序";
            note = note.isEmpty() ? reason : note + "；" + reason;
            // 降级排序：向量分加权 2 倍 + 关键词分（与 Python 一致）
            List<String> fallback = candidateList.stream()
                    .sorted(Comparator.comparingDouble(
                            (String key) -> -(vecScore.getOrDefault(key, 0.0) * 2 + kw.getOrDefault(key, 0.0))))
                    .limit(k)
                    .toList();
            order = new ArrayList<>();
            for (String key : fallback) {
                order.add(Map.entry(key, vecScore.getOrDefault(key, 0.0)));
            }
        }

        List<Hit> hits = new ArrayList<>();
        for (Map.Entry<String, Double> entry : order) {
            if (hits.size() >= k) {
                break;
            }
            DocStore.Chunk chunk = byKey.get(entry.getKey());
            if (chunk == null) {
                continue;
            }
            String text = chunk.text();
            hits.add(new Hit(
                    chunk.docId(),
                    chunk.filename(),
                    chunk.pageNo(),
                    entry.getKey(),
                    round(entry.getValue(), 4),
                    round(kw.getOrDefault(entry.getKey(), 0.0), 2),
                    round(vecScore.getOrDefault(entry.getKey(), 0.0), 4),
                    text.length() > MAX_SNIPPET_CHARS
                            ? text.substring(0, MAX_SNIPPET_CHARS) + "…"
                            : text,
                    chunk.isTable(),
                    chunk.parentKey(),
                    parentSummaryOf(chunks, chunk),
                    chunk.sectionPath()));
        }

        return new SearchResult(
                hits.size(),
                hits,
                vectorsUsed ? "hybrid" : "keyword",
                reranked,
                note);
    }

    // ══════════════════════════════════════════════════════════════
    // 父子块（small-to-big，设计 §3.4.4 的轻量形态）
    // ══════════════════════════════════════════════════════════════

    /**
     * 命中切片所属页（父块）的摘要：同页全部子块按顺序拼接的前 {@code ai.chunk.parent-summary-chars} 字。
     *
     * <p>为什么要给模型这段：命中只返回切片本体时，模型要完整上下文就得再花一轮 {@code read_page}
     * （现状"一次问答 2 次检索 + 1 次读页"的延迟来源之一）。父块摘要很便宜（同页文本已经在内存里），
     * 所以<b>命中即带上</b>——它减少（不是消除）{@code read_page}：整页 4000 字仍走 {@code read_page}。
     *
     * <p>边界：父块摘要 = 当前页的子块拼接，不含跨页内容（页码语义优先）；
     * {@code parent-summary-chars=0} 时关闭这一能力（返回空串，命中里也就不出现该字段）。
     */
    private String parentSummaryOf(List<DocStore.Chunk> chunks, DocStore.Chunk hit) {
        int maxChars = settings.getChunk().getParentSummaryChars();
        if (maxChars <= 0 || hit == null) {
            return "";
        }
        List<DocStore.Chunk> samePage = new ArrayList<>();
        for (DocStore.Chunk chunk : chunks) {
            if (chunk.pageNo() == hit.pageNo() && java.util.Objects.equals(chunk.docId(), hit.docId())) {
                samePage.add(chunk);
            }
        }
        if (samePage.size() <= 1) {
            return "";   // 只有一片时"上卷"没有新增信息（本身已经是全页）
        }
        String summary = DocumentChunker.parentSummary(samePage, maxChars);
        return summary.equals(hit.text() == null ? "" : hit.text().strip()) ? "" : summary;
    }

    // ══════════════════════════════════════════════════════════════
    // 在线路由（OpenSearch kNN）：召回语义与 local 一致
    // ══════════════════════════════════════════════════════════════

    /**
     * 是否走 OpenSearch 在线路由。
     *
     * <p>注意：<b>只有 {@code backend=opensearch} 精确（忽略大小写）匹配才返回 true</b>——
     * 未知取值在 {@link #checkBackend()} 里已经抛错了，这里不再兜底成 local（那正是要避免的静默降级）。
     */
    private boolean usesOpenSearch() {
        String backend = settings.getRetrieval().getBackend();
        return backend != null && "opensearch".equalsIgnoreCase(backend.strip());
    }

    /**
     * OpenSearch 向量召回：切片向量（本地缓存缺失才编码）→ 幂等 upsert → kNN 查询 → 分数表。
     *
     * <p>与 local 路径<b>语义一致</b>的三个点：
     * <ol>
     *   <li>切片向量复用同一份 {@code workDir/vectors/<docId>.json} 缓存——换后端不该重算一遍向量；</li>
     *   <li>{@code _id} = 切片键（含内容指纹）→ 内容没变就是覆盖，不会重复入库；</li>
     *   <li>返回 {@code {切片键: 相似度}}，调用方按同一套融合/精排逻辑处理。</li>
     * </ol>
     *
     * <p>⚠️ 索引里可能有<b>本地文档库已经不存在</b>的切片（文档被删/重新入库）：这类命中在这里直接丢弃
     * （{@code byKey} 里找不到就说明该切片不属于当前检索范围），不让陈旧数据污染结果。
     *
     * <p>⚠️ <b>未实测</b>：集群尚未部署；任何调用失败都抛 {@link VecClient.VecException}，
     * 由调用方显式暴露——绝不静默退回 local。
     *
     * @param scope 作用域硬约束：下推成 kNN 的 {@code filter}（越界文档不参与竞争候选位）
     */
    private Map<String, Double> recallByOpenSearch(List<DocStore.Chunk> chunks, String query, int recall,
                                                   SearchScope scope) {
        Map<String, DocStore.Chunk> byKey = new LinkedHashMap<>();
        for (DocStore.Chunk chunk : chunks) {
            byKey.putIfAbsent(chunkKey(chunk), chunk);
        }

        Map<String, float[]> vectors = embedChunksForQuery(chunks);
        int dimension = 0;
        for (float[] vector : vectors.values()) {
            dimension = vector.length;   // VEC_EMBED_DIMENSIONS=0 时维度取实际返回长度（平台 4096）
            break;
        }

        if (!indexEnsured) {
            openSearchIndex.ensureIndexOnce(dimension);
            indexEnsured = true;
        }
        Map<String, DocMeta> metas = docMetaStore.all();
        // 索引里已有哪些切片：只用来判断"要不要补写"，不再无条件全量写（G2）
        Set<String> indexedKeys = vectors.isEmpty()
                ? Set.of() : openSearchIndex.existingChunkKeys(byKey.keySet());
        // ⚠️ 逐切片按 chunkKey 取向量再组装：embedChunks 返回的是 Map，**迭代顺序没有任何保证**，
        // 若把 values() 直接和 chunks 按下标 zip，向量就会和别的切片文本错配——
        // 而错配比报错严重得多（索引用的是错的向量，检索结果看起来正常却全错）。
        //
        // ── 只在"确实缺片"时补写（G2：删掉查询侧全量 _bulk）──
        // 改造前这里无条件把**当前作用域的全部切片** upsert 一遍，于是每次提问都重写一遍作用域
        // （作用域为空时即全库；估算：15,000 切片 × 38,333 字节/切片 ≈ 575 MB/问）。
        // 那是纯写放大：写入本来就该由入库（DocIndexer）与重建（ReindexService）负责。
        // 现在只在"某切片算出了向量、但索引里还没有它"时补写——这属于异常路径，
        // 由 embedChunksForQuery 打 WARN 并计 ai.vector.lazy_backfill（正常应为 0）。
        List<DocStore.Chunk> backfill = new ArrayList<>();
        for (DocStore.Chunk chunk : chunks) {
            float[] vector = vectors.get(chunkKey(chunk));
            if (vector != null && !indexedKeys.contains(chunkKey(chunk))) {
                backfill.add(chunk);
            }
        }
        if (!backfill.isEmpty()) {
            List<float[]> backfillVectors = new ArrayList<>(backfill.size());
            for (DocStore.Chunk chunk : backfill) {
                backfillVectors.add(vectors.get(chunkKey(chunk)));
            }
            // best-effort：补写失败**不阻断本次检索**（少写几个切片只会让本次召回少几条命中，
            // 与"跳过整次检索"相比损失小得多）；失败原因写进日志，指标由 ai.vector.lazy_backfill 反映。
            try {
                openSearchIndex.indexChunks(backfill, backfillVectors, dimension, metas);
                log.warn("索引缺少 {} 个切片，已在检索路径补写（正常应为 0：入库/重建就该写完）",
                        backfill.size());
            } catch (RuntimeException e) {
                log.warn("索引缺少 {} 个切片、检索路径补写失败（本次检索继续，不因此失败）：{}",
                        backfill.size(), e.getMessage());
            }
        }

        List<float[]> queryVectors = vec.embedTexts(List.of(query), null);
        if (queryVectors.isEmpty()) {
            throw new VecClient.VecException("查询向量返回为空，无法执行 kNN 检索");
        }
        List<OpenSearchIndex.SearchHit> hits =
                openSearchIndex.search(queryVectors.get(0), query, recall, scope);

        Map<String, Double> out = new LinkedHashMap<>();
        for (OpenSearchIndex.SearchHit hit : hits) {
            // 陈旧切片（本地文档库已无此内容）直接丢：否则候选会指向不存在的内容
            if (byKey.containsKey(hit.chunkKey())) {
                out.putIfAbsent(hit.chunkKey(), hit.score());
            }
        }
        return out;
    }

    // ══════════════════════════════════════════════════════════════
    // OS 驱动候选（无状态化 B 项，2026-11-04）
    // ══════════════════════════════════════════════════════════════

    /**
     * 检索候选是否由 OpenSearch 驱动：
     * <ul>
     *   <li>{@code os}：显式开启（此时 {@code VEC_BACKEND} 必须 = opensearch，否则显式报错——
     *       候选来自索引就必须以它为召回后端，混搭等于"候选在集群、向量在本地"，两套事实）；</li>
     *   <li>{@code local}：显式回退（改造前行为逐字保留）；</li>
     *   <li>{@code auto} / 空：跟随 {@code VEC_BACKEND}（=opensearch 即 os）。</li>
     * </ul>
     */
    private boolean usesOsCandidates() {
        String source = settings.getRetrieval().getSource();
        String mode = source == null || source.isBlank() ? "auto" : source.strip().toLowerCase();
        if ("os".equals(mode)) {
            if (!usesOpenSearch()) {
                throw new VecClient.VecException(
                        "AI_RETRIEVAL_SOURCE=os 但 VEC_BACKEND=" + settings.getRetrieval().getBackend()
                                + "（候选来自 OpenSearch 就必须以它为召回后端）；"
                                + "要么把 VEC_BACKEND 设为 opensearch，要么把 AI_RETRIEVAL_SOURCE 改回 local");
            }
            return true;
        }
        if ("local".equals(mode)) {
            return false;
        }
        if (!"auto".equals(mode)) {
            log.warn("未知的 AI_RETRIEVAL_SOURCE={}，按 auto 处理（跟随 VEC_BACKEND）", source);
        }
        return usesOpenSearch();
    }

    /**
     * OS 驱动候选下的向量召回：<b>只 embed 查询本身</b>，kNN（与可选的 BM25 融合）全在索引上完成。
     *
     * <p>与 {@link #recallByOpenSearch}（本地候选路径）的三点不同：
     * <ol>
     *   <li><b>不为候选补算/补写向量</b>——候选本身就是索引里的切片，向量在入库（DocIndexer）
     *       时就该写好；查询侧的懒补算在"候选 = 索引内容"的世界里没有意义（缺向量 = 缺切片，
     *       那是入库的失败，要靠 reindex 修，而不是每次提问偷偷补）；</li>
     *   <li><b>命中键 = 索引里的存储键</b>——不需要 byKey 回填，也不存在"本地没有 → 命中被丢弃"
     *       的数据隔离问题；</li>
     *   <li><b>查询向量只编码一次</b>——旧路径会先把整批候选 embed 一遍（一次问答 = 全库向量
     *       重算）正是 B 项要消灭的开销。</li>
     * </ol>
     */
    private Map<String, Double> recallByOsCandidates(String query, int recall, SearchScope scope) {
        List<float[]> queryVectors = vec.embedTexts(List.of(query), null);
        if (queryVectors.isEmpty()) {
            throw new VecClient.VecException("查询向量返回为空，无法执行 kNN 检索");
        }
        float[] queryVector = queryVectors.get(0);
        if (!indexEnsured) {
            openSearchIndex.ensureIndexOnce(queryVector.length);
            indexEnsured = true;
        }
        List<OpenSearchIndex.SearchHit> hits = openSearchIndex.search(queryVector, query, recall, scope);
        Map<String, Double> out = new LinkedHashMap<>();
        for (OpenSearchIndex.SearchHit hit : hits) {
            out.putIfAbsent(hit.chunkKey(), hit.score());
        }
        return out;
    }

    // ══════════════════════════════════════════════════════════════
    // 后端守卫
    // ══════════════════════════════════════════════════════════════

    /**
     * 生效召回条数（P0-7 的"可配 + 记录、不改默认"）。
     *
     * <p>{@code recall-mode=baseline}（默认）→ {@code RETRIEVAL_RECALL}（50）；
     * {@code low} → {@code RETRIEVAL_RECALL_LOW}（25），并打一条 WARN 让人知道现在不是基线；
     * 其它值按 baseline（未知取值不静默降配，与后端守卫同一纪律）。
     */
    int effectiveRecall() {
        AiSettings.Retrieval retrieval = settings.getRetrieval();
        String mode = retrieval.getRecallMode() == null ? "" : retrieval.getRecallMode().strip().toLowerCase();
        if ("low".equals(mode)) {
            int low = retrieval.getRecallLow() > 0 ? retrieval.getRecallLow() : retrieval.getRecall();
            log.warn("召回已降配（RETRIEVAL_RECALL_MODE=low）：recall {} → {}。"
                            + "改默认前必须用 eval/smoke-30.json 跑降配前后对比，引用命中率与数字一致率不降才可改；"
                            + "一次问答的重排对数 ≈ 3 × recall，耗时 ≈ 对数 ÷ 24 对/s",
                    retrieval.getRecall(), low);
            return low;
        }
        if (!mode.isEmpty() && !"baseline".equals(mode) && !"custom".equals(mode)) {
            log.warn("未知的 RETRIEVAL_RECALL_MODE={}，按 baseline 处理（recall={}）",
                    retrieval.getRecallMode(), retrieval.getRecall());
        }
        return retrieval.getRecall();
    }

    /**
     * 按作用域装载切片：{@code docIds} 非空时逐份读（避免为了一个 doc 扫描整个文档库），
     * 否则读全库。
     *
     * <p><b>必须与入库/重建走同一个切分口径</b>（{@code DocumentChunker.chunksOf}）：
     * 切片键是"清洗 + 切分后文本的指纹"，查询侧若换个算法算键，键就对不上索引里的键——
     * 表现为"索引里明明有切片、却一条都召回不到"。所以这里不做任何"查询专用"的简化。
     */
    private List<DocStore.Chunk> loadChunks(SearchScope scope) {
        if (scope == null || scope.docIds().isEmpty()) {
            List<DocStore.Chunk> out = new ArrayList<>();
            for (StoredDoc doc : docStore.allDocs()) {
                out.addAll(DocumentChunker.chunksOf(doc, settings));
            }
            return out;
        }
        List<DocStore.Chunk> out = new ArrayList<>();
        for (String docId : scope.docIds()) {
            StoredDoc doc = docStore.get(docId);
            if (doc != null) {
                out.addAll(DocumentChunker.chunksOf(doc, settings));
            }
        }
        return out;
    }

    /**
     * 索引后端守卫：只支持 {@code local}（进程内余弦 + JSON 缓存）；{@code opensearch} 必须
     * <b>配好且真的可用</b>，否则显式抛错。
     *
     * <p><b>为什么不静默退回 local</b>：那会把"以为在用集群"与"实际在进程内算"混在一起——
     * 数据规模、召回质量、运维方式完全不同，静默降级是最难排查的一类问题。宁可让使用者看到一条
     * 明确报错，也不要给他一个"看起来正常"的结果。
     *
     * <p>OpenSearch 是<b>正式选型</b>（集群尚未部署 → 适配层未实测，见 {@link OpenSearchIndex}）：
     * 配成 {@code opensearch} 而 {@code ai.open-search.url} 为空、或集群不可达，都在这里失败。
     */
    private void checkBackend() {
        String backend = settings.getRetrieval().getBackend();
        if (backend == null || backend.isBlank() || "local".equalsIgnoreCase(backend)) {
            return;
        }
        if (!"opensearch".equalsIgnoreCase(backend)) {
            throw new VecClient.VecException(
                    "VEC_BACKEND=" + backend + " 不支持（当前只支持 local 与 opensearch）；"
                            + "OpenSearch 的选型与字段设计见 docs/迁移方案与对照表.md");
        }
        String url = settings.getOpenSearch().getUrl();
        if (url == null || url.isBlank()) {
            throw new VecClient.VecException(
                    "OPENSEARCH_URL 未配置（ai.open-search.url 为空），但 VEC_BACKEND=opensearch；"
                            + "不静默退回 local —— 要么配上集群地址，要么把 VEC_BACKEND 改回 local。"
                            + "集群部署后按 docs/迁移方案与对照表.md §5 的验证协议验证");
        }
        if (openSearchIndex == null) {
            throw new VecClient.VecException(
                    "VEC_BACKEND=opensearch 但 OpenSearch 适配层不可用（OpenSearchIndex 未装配）；"
                            + "不静默退回 local");
        }
        // 探活：连不上/鉴权失败就把**底层那句原因**原样抛出去（"集群不可达（http://…）：ConnectException: …"），
        // 不再包一层泛化文案——运维要的就是"到底连不上还是 401"。
        openSearchIndex.health(5.0);
    }

    // ══════════════════════════════════════════════════════════════
    // 关键词召回（字符 2-gram + IDF，照搬 retrieval.py）
    // ══════════════════════════════════════════════════════════════

    /**
     * 检索专用的<b>全角标点折叠</b>：把全角 ASCII 区（{@code U+FF01..U+FF5E}）与表意空格折成半角，
     * 于是 {@code ，→,} {@code ．→.} {@code ：→:} {@code ；→;} {@code （→(} {@code ）→)} {@code ％→%}
     * {@code ／→/} {@code －→-}、全角空格→半角空格全都覆盖。
     *
     * <p><b>为什么必须有它</b>：平台 OCR 实测就产出全角标点的金额
     * （{@code 中标金额：人民币 7，982，300.00 元}），而用户会按半角 {@code 7,982,300.00} 去查；
     * 基于 {@code contains} 的关键词匹配会<b>直接漏召回</b>，模型拿不到原文就只能在"格式存疑"里打转。
     *
     * <p><b>只在打分/匹配时折叠</b>：查询与切片文本各折一份临时副本，原文、向量缓存、
     * 返回给模型的 {@code text} 都不动（模型要看到文档原样，才能自己判断金额写法）。
     *
     * <p>这是<b>有意偏离 Python 版</b>的一处（Python 同样漏召回），注释与测试都在这，别改回去。
     */
    static String fold(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= FULLWIDTH_START && c <= FULLWIDTH_END) {
                sb.append((char) (c - FULLWIDTH_OFFSET));
            } else if (c == IDEOGRAPHIC_SPACE) {
                sb.append(' ');
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * 切片唯一键：文档 + 页 + <b>内容指纹</b>（+ 版本段，见 {@link PipelineRev}）。
     *
     * <p>形态由 {@code ai.pipeline.chunk-key-format} 决定（设计 §3.3.3 L1）：
     * <ul>
     *   <li>{@code legacy}（默认）：{@code docId:pageNo:sha1(文本)[0:12]}，与接入前逐字节一致；</li>
     *   <li>{@code rev}：{@code d=<docId>:p=<pageNo>:h=<sha1>:c=<cleanRev>:k=<chunkRev>}，
     *       清洗/切片规则版本变化即换键 ⇒ 旧索引不会被误当命中。</li>
     * </ul>
     * 两种形态都能被 {@link PipelineRev#parseChunkKey(String)} 解析（兼容读）。
     */
    public static String chunkKey(DocStore.Chunk chunk) {
        return PipelineRev.chunkKeyOf(chunk);
    }

    /**
     * 把查询拆成检索项：英文/数字取整词，中文取 2-gram。
     *
     * <p>为什么用 2-gram 而不是分词：中文不引分词库（内网离线装机省事），
     * 2-gram 对"付款条款""中标金额"这类术语足够有效。
     *
     * <p>先 {@link #fold(String)} 再拆：全角数字/字母（{@code ７／Ａ}）折成半角后才能落进整词规则。
     */
    static List<String> queryTerms(String query) {
        String q = fold(query).strip().toLowerCase();
        Set<String> terms = new LinkedHashSet<>();
        Matcher matcher = ENGLISH_TERM.matcher(q);
        while (matcher.find()) {
            terms.add(matcher.group());
        }
        String han = q.replaceAll("[^\\u4e00-\\u9fff]", "");
        if (han.length() == 1) {
            terms.add(han);
        }
        for (int i = 0; i + 1 < han.length(); i++) {
            String bigram = han.substring(i, i + 2);
            if (!STOP_BIGRAMS.contains(bigram)) {
                terms.add(bigram);
            }
        }
        return new ArrayList<>(terms);
    }

    /**
     * 关键词打分（简化版 BM25），返回 {@code {切片键: 分数}}。
     *
     * <p>{@code keys} 与 {@code chunks} <b>下标一一对应</b>：OS 驱动候选时传索引里的存储切片键
     * （版本漂移时现算键会与索引错位），本地候选传现算键（{@link #chunkKey}）。
     *
     * <ul>
     *   <li>完整查询命中 → 高权重（12 分）；</li>
     *   <li>单个检索项命中 → 基础分 + 词频加成（{@code 1 + min(count,5)*0.25}）；</li>
     *   <li>用 IDF 压制"项目""合同"这类到处都是的词，突出稀有词：
     *       {@code idf = log(1 + n/(1+df))}。</li>
     * </ul>
     *
     * <p>查询与切片文本都先 {@link #fold(String)}：这样"半角查询"能命中文档里的全角写法，反之亦然。
     */
    Map<String, Double> keywordScores(String query, List<DocStore.Chunk> chunks, List<String> keys) {
        List<String> terms = queryTerms(query);
        String raw = fold(query).strip().toLowerCase();
        if (terms.isEmpty() && raw.isEmpty()) {
            return Map.of();
        }

        Map<String, Integer> df = new LinkedHashMap<>();
        for (String term : terms) {
            df.put(term, 0);
        }
        for (DocStore.Chunk chunk : chunks) {
            String low = fold(chunk.text()).toLowerCase();   // 折叠只在打分副本上，原文不动
            for (String term : terms) {
                if (low.contains(term)) {
                    df.merge(term, 1, Integer::sum);
                }
            }
        }
        int n = chunks.size();

        Map<String, Double> scores = new LinkedHashMap<>();
        for (int i = 0; i < chunks.size(); i++) {
            DocStore.Chunk chunk = chunks.get(i);
            String low = fold(chunk.text()).toLowerCase();
            double score = 0.0;
            if (!raw.isEmpty() && low.contains(raw)) {
                score += 12.0;
            }
            for (String term : terms) {
                int count = countOccurrences(low, term);
                if (count == 0) {
                    continue;
                }
                double idf = Math.log(1 + (double) n / (1 + df.getOrDefault(term, 0)));   // 稀有词权重高
                score += idf * (1 + Math.min(count, 5) * 0.25);
            }
            if (score > 0) {
                scores.put(i < keys.size() ? keys.get(i) : chunkKey(chunk), score);
            }
        }
        return scores;
    }

    private static int countOccurrences(String haystack, String needle) {
        if (needle.isEmpty()) {
            return 0;
        }
        int count = 0;
        int from = 0;
        while ((from = haystack.indexOf(needle, from)) >= 0) {
            count++;
            from += needle.length();
        }
        return count;
    }

    /** 按分数降序取前 n 个键（同分按切片键稳定排序，避免每次检索顺序抖动）。 */
    private static List<String> topKeys(Map<String, Double> scores, int n) {
        return scores.entrySet().stream()
                .sorted(Comparator.comparingDouble((Map.Entry<String, Double> e) -> -e.getValue())
                        .thenComparing(Map.Entry::getKey))
                .limit(Math.max(0, n))
                .map(Map.Entry::getKey)
                .toList();
    }

    // ══════════════════════════════════════════════════════════════
    // 向量召回（含本地缓存）
    // ══════════════════════════════════════════════════════════════

    /**
     * 确保所有切片都有向量（缺的补算并落缓存），返回 {@code {切片键: 向量}}。
     *
     * <p>按文档分组缓存：一份文档的切片进了同一份 JSON，重算粒度就是"这份文档"。
     *
     * <p><b>入库/重建路径用这个重载</b>：它们本来就是"该算向量"的地方，
     * 不算"查询侧补算"，所以<b>不</b>计 {@code ai.vector.lazy_backfill}、也不打 WARN。
     * 查询路径请用 {@link #embedChunksForQuery(List)}。
     */
    Map<String, float[]> embedChunks(List<DocStore.Chunk> chunks) {
        return embedChunks(chunks, false);
    }

    /**
     * 同 {@link #embedChunks(List)}，但按"<b>查询侧补算</b>"记账：缺失向量会打 WARN 并计
     * {@code ai.vector.lazy_backfill}（P0-3 要求"保留补齐能力但要有明确日志与计数"）。
     *
     * <p>为什么要分开：向量化已经前移到解析入库，正常路径上查询侧<b>一次都不该补算</b>；
     * 若把入库阶段自己的向量化也计进来，这个指标就永远是正数、失去告警价值。
     */
    Map<String, float[]> embedChunksForQuery(List<DocStore.Chunk> chunks) {
        return embedChunks(chunks, true);
    }

    /**
     * 确保所有切片都有向量（缺的补算并落缓存），返回 {@code {切片键: 向量}}。
     *
     * <p>按文档分组缓存：一份文档的切片进了同一份 JSON，重算粒度就是"这份文档"。
     *
     * <p><b>并发（P0-3）</b>：补算走 {@link EmbedBatcher}——批 32、并发 8（embed 信号量全局共享），
     * 手册实测 147.9 条/s（旧的串行批 32 约 18.5 条/s，约 8×）。
     *
     * @param queryPath true = 本次调用来自**检索路径**（"查询侧补算"要记账，见
     *                  {@link #embedChunksForQuery(List)}）；false = 入库/重建路径的正常向量化
     */
    private Map<String, float[]> embedChunks(List<DocStore.Chunk> chunks, boolean queryPath) {
        Map<String, List<DocStore.Chunk>> byDoc = new LinkedHashMap<>();
        for (DocStore.Chunk chunk : chunks) {
            byDoc.computeIfAbsent(chunk.docId() == null ? "" : chunk.docId(), k -> new ArrayList<>()).add(chunk);
        }

        Map<String, float[]> out = new ConcurrentHashMap<>();
        for (Map.Entry<String, List<DocStore.Chunk>> entry : byDoc.entrySet()) {
            String docId = entry.getKey();
            List<DocStore.Chunk> docChunks = entry.getValue();
            List<String> keys = docChunks.stream().map(RetrievalService::chunkKey).toList();
            Map<String, float[]> cached = loadVectors(docId, Set.copyOf(keys));
            out.putAll(cached);

            List<DocStore.Chunk> missing = new ArrayList<>();
            for (DocStore.Chunk chunk : docChunks) {
                if (!cached.containsKey(chunkKey(chunk))) {
                    missing.add(chunk);
                }
            }
            if (missing.isEmpty()) {
                continue;
            }
            if (queryPath) {
                // 查询侧补算 = 异常路径：日志 + 指标（P0-3 明确要求"保留补齐能力但要有明确日志与计数"）。
                // 入库/重建路径不算——那本来就是该算向量的地方。
                lazyBackfill.increment(missing.size());
                log.warn("向量缓存缺失，查询侧补算 {} 个切片（docId={}）：正常路径应在解析入库时算完"
                                + "（见 DocIndexer）；持续出现说明解析链路漏了向量化",
                        missing.size(), docId);
            }
            List<float[]> vectors = embedBatcher.embedAll(missing.stream().map(DocStore.Chunk::text).toList());
            for (int i = 0; i < missing.size() && i < vectors.size(); i++) {
                out.put(chunkKey(missing.get(i)), vectors.get(i));
            }
            Map<String, float[]> toSave = new LinkedHashMap<>();
            for (String key : keys) {
                float[] vector = out.get(key);
                if (vector != null) {
                    toSave.put(key, vector);
                }
            }
            saveVectors(docId, toSave);
        }
        return out;
    }

    /** 向量缓存文件：{@code workDir/vectors/<doc_id>.json}。 */
    public Path vectorPath(String docId) {
        return settings.getWorkDir().resolve("vectors").resolve(docId + ".json");
    }

    /**
     * 读本地向量缓存。<b>模型名变了、维度不符、或流水线版本（{@code clean_rev/chunk_rev}）变了
     * → 视为失效</b>（设计 §3.3.3 的 L2 防护：不匹配即整体失效并重算）。
     *
     * <p>{@code VEC_EMBED_DIMENSIONS=0}（不传维度、用平台默认）时<b>不校验维度</b>：
     * 缓存里存的是实际维度，换部署导致维度变化会让余弦算不出来（长度不等 → 0 分），
     * 届时删掉 {@code workDir/vectors/} 重算即可（向量本来就是可重建物）。
     * 配了维度时反而要校验：维度对不上说明缓存来自另一套参数，直接用会算出一堆 0 分。
     *
     * <p>缓存文件损坏一样当作"没有缓存"——重算的代价远小于让检索失败。
     */
    Map<String, float[]> loadVectors(String docId, Set<String> keep) {
        Path path = vectorPath(docId);
        if (!Files.isRegularFile(path)) {
            return Map.of();
        }
        try {
            JsonNode payload = MAPPER.readTree(Files.readString(path, StandardCharsets.UTF_8));
            if (!settings.getVec().getEmbedModel().equals(payload.path("model").asText(null))) {
                return Map.of();
            }
            int configured = settings.getVec().getDimensions();
            if (configured > 0 && payload.path("dimensions").asInt(0) != configured) {
                return Map.of();
            }
            // ── 流水线版本校验（T7 / §3.3.3 L2）──
            // 清洗或切分规则版本变了 ⇒ 旧向量配不上新文本，必须整体重算。
            // 缺这两个字段 = 本版本之前写的缓存 ⇒ 同样视为失效（宁可重算一次，也不能拿旧向量配新文本）。
            PipelineRev.Revisions rev = PipelineRev.current();
            if (payload.path("clean_rev").asInt(-1) != rev.cleanRev()
                    || payload.path("chunk_rev").asInt(-1) != rev.chunkRev()) {
                log.info("向量缓存失效（流水线版本变化）：docId={} 缓存={} 当前={}；将重算",
                        docId, payload.path("clean_rev").asInt(-1) + "/" + payload.path("chunk_rev").asInt(-1),
                        rev.cleanRev() + "/" + rev.chunkRev());
                return Map.of();
            }
            Map<String, float[]> out = new LinkedHashMap<>();
            JsonNode items = payload.path("items");
            if (items.isObject()) {
                items.fields().forEachRemaining(item -> {
                    if (keep.contains(item.getKey()) && item.getValue().isArray()) {
                        out.put(item.getKey(), toVector(item.getValue()));
                    }
                });
            }
            return out;
        } catch (Exception e) {
            // 缓存坏了直接重算，不影响功能
            return Map.of();
        }
    }

    /**
     * 写本地向量缓存。维度写<b>实际长度</b>（平台默认 4096，且不支持 MRL 降维）。
     *
     * <p>分量保留 6 位小数：4096 维 × 每切片一份 JSON，全精度浮点会让缓存体积翻倍，
     * 而 6 位对余弦排序毫无影响（本缓存只是过渡，正式向量归 OpenSearch）。
     * 写文件同样走"临时文件 + 原子替换"，避免并发检索读到写了一半的 JSON。
     */
    synchronized void saveVectors(String docId, Map<String, float[]> items) {
        Path path = vectorPath(docId);
        try {
            Files.createDirectories(path.getParent());
            ObjectNode payload = MAPPER.createObjectNode();
            payload.put("model", settings.getVec().getEmbedModel());
            int dims = items.isEmpty() ? 0 : items.values().iterator().next().length;
            payload.put("dimensions", dims);
            // 流水线版本写进缓存头部：下次读的时候版本不符即整体失效（§3.3.3 L2）。
            payload.put("clean_rev", PipelineRev.current().cleanRev());
            payload.put("chunk_rev", PipelineRev.current().chunkRev());
            ObjectNode rows = payload.putObject("items");
            for (Map.Entry<String, float[]> item : new TreeMap<>(items).entrySet()) {
                var array = rows.putArray(item.getKey());
                for (float value : item.getValue()) {
                    array.add(round(value, 6));
                }
            }
            Path tmp = Files.createTempFile(path.getParent(), "vectors-", ".tmp");
            Files.writeString(tmp, MAPPER.writeValueAsString(payload), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("向量缓存写入失败：" + path, e);
        }
    }

    private static float[] toVector(JsonNode array) {
        float[] out = new float[array.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = (float) array.get(i).asDouble();
        }
        return out;
    }

    // ══════════════════════════════════════════════════════════════
    // 工具
    // ══════════════════════════════════════════════════════════════

    static String sha1Hex(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JDK 缺少 SHA-1（不可能发生）", e);
        }
    }

    /** 四舍五入到 n 位小数（结果里的分数都按这个精度对外，与 Python 的 round 对齐）。 */
    static double round(double value, int digits) {
        double factor = Math.pow(10, digits);
        return Math.round(value * factor) / factor;
    }
}
