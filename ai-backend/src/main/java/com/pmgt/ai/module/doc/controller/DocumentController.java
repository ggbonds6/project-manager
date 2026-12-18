package com.pmgt.ai.module.doc.controller;

import com.pmgt.ai.common.gate.GateResult;
import com.pmgt.ai.common.gate.PipelineGate;
import com.pmgt.ai.common.util.ProgressFn;
import com.pmgt.ai.common.web.ApiException;
import com.pmgt.ai.common.web.ApiResponse;
import com.pmgt.ai.common.web.TempUploads;
import com.pmgt.ai.module.doc.DocumentReader;
import com.pmgt.ai.module.doc.DocumentText;
import com.pmgt.ai.module.pipeline.PipelineRev;
import com.pmgt.ai.module.retrieval.DocMeta;
import com.pmgt.ai.module.retrieval.DocMetaStore;
import com.pmgt.ai.module.store.DocRepository;
import com.pmgt.ai.module.store.DocStore;
import com.pmgt.ai.module.store.StoredDoc;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 文档库：上传解析入库 / 列表 / 详情 / 删除。
 *
 * <p>与 `/ocr/file` 的区别：这里会把解析结果**持久化**，作为问答检索的基础。
 * 同步接口，扫描件可能耗时数十秒到数分钟——前端要上传大文件请用 `/upload-tasks`。
 */
@Slf4j
@RestController
@RequestMapping("/documents")
@RequiredArgsConstructor
public class DocumentController {

    private final DocumentReader documentReader;
    private final DocStore docStore;
    /** 文档库统一入口（无状态化 A 项）：读路径本地优先 + OS 回源，写路径解析后同步写 OS。 */
    private final DocRepository docRepository;
    private final DocMetaStore docMetaStore;
    private final TempUploads tempUploads;
    private final PipelineGate gate;
    private final com.pmgt.ai.module.retrieval.OpenSearchIndex openSearchIndex;
    private final com.pmgt.ai.common.config.AiSettings settings;
    /** 抽取服务（复用已解析文本，不重传文件）。 */
    private final com.pmgt.ai.module.llm.AnalyzeService analyzeService;

    @PostMapping
    public Map<String, Object> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(name = "dpi", defaultValue = "0") int dpi) {
        Path path = tempUploads.save(file);
        // 同步入库同样要调模型（扫描件走 OCR、之后还可能向量化）：与 /chat 同一套交互式准入，
        // 拿不到就 503 快速失败——不排长队、也不留"裸调模型"的后门。
        GateResult admission = null;
        try {
            if (gate != null) {
                admission = gate.admitInteractive(null);
                if (!admission.admitted()) {
                    throw ApiException.unavailable(admission.describe());
                }
            }
            DocumentText doc = documentReader.read(path, dpi > 0 ? dpi : null, false, ProgressFn.NONE);
            if (doc.getError() != null && !doc.getError().isBlank()) {
                throw ApiException.badRequest(doc.getError());
            }
            if (doc.text().isBlank()) {
                throw ApiException.badRequest(
                        "未从文件中提取到任何文本（扫描件请确认清晰度；本地 OCR 兜底已移除，平台识别失败会如实报错）");
            }
            // 无状态化 D 项：同步入库也走确定性 doc_id（同内容 + 同 pipeline_rev ⇒ 同 id），
            // 否则每调一次这个接口就多一份"切片永不覆盖"的重复文档。
            // 该接口没有附件上下文（主系统走 /upload-tasks），归属维度留空 = "无归属文档"。
            String contentSha1 = PipelineRev.sha1OfFile(path);
            String docId = PipelineRev.docIdOf(contentSha1);
            StoredDoc stored = docId == null
                    ? docStore.save(tempUploads.originalName(file), doc, sizeOf(path))
                    : docStore.saveWithId(docId, tempUploads.originalName(file), doc, sizeOf(path));
            // 无状态化补漏：与 /upload-tasks 同一套"入库即自证元数据"纪律。
            // 本接口没有附件/项目上下文 ⇒ 归属维度留空（无归属文档），只标来源与时间；
            // 主系统若要把它纳入某个项目，走 PUT /documents/{docId}/meta 补录（补空不覆盖）。
            docMetaStore.put(stored.getDocId(), docMetaStore.get(stored.getDocId())
                    .fillMissing(new DocMeta("", "", "", "", "", "upload",
                            java.time.Instant.now().toString())));
            // 无状态化 A 项：产物同步写 OS（best-effort），任意副本可回源
            docRepository.persistToOs(stored);
            return ApiResponse.ok(stored.meta());
        } finally {
            if (admission != null) {
                admission.close();
            }
            tempUploads.deleteQuietly(path);
        }
    }

    /** 清单（M2，OS 驱动）：多副本一致——不再依赖本实例的 work/docs 有哪些文件。 */
    @GetMapping
    public Map<String, Object> list() {
        return ApiResponse.ok(docRepository.listMetas());
    }

    @GetMapping("/{docId}")
    public Map<String, Object> get(@PathVariable String docId) {
        StoredDoc doc = docRepository.get(docId);
        if (doc == null) {
            throw ApiException.notFound("文档不存在");
        }
        return ApiResponse.ok(doc.toDict());
    }

    /**
     * 删除文档：本地产物 + OS 产物索引 + OS 切片索引 + 向量缓存，<b>四处都清</b>。
     *
     * <h2>存在性判定的口径（2026-11-05 修）</h2>
     * <p>以前只判"产物是否还在"，于是出现半删状态（产物已删、切片残留）时接口直接 404——
     * 孤儿切片反而永远清不掉，还会继续被检索到、被生成引用。现在只要
     * <b>产物或切片任一处存在</b>就允许删，只有两处都空才 404。
     */
    @DeleteMapping("/{docId}")
    public Map<String, Object> delete(@PathVariable String docId) {
        boolean docExists = docRepository.get(docId) != null;
        long chunkCount = 0;
        try {
            chunkCount = docRepository.countChunks(docId);
        } catch (RuntimeException e) {
            // 数不出来不当"不存在"：宁可继续走删除（下面每一步都是 best-effort）
            log.warn("删除文档前统计切片数失败（docId={}）：{}", docId, e.getMessage());
        }
        if (!docExists && chunkCount == 0) {
            throw ApiException.notFound("文档不存在");
        }
        if (docExists) {
            docStore.delete(docId);
        }
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("deleted", docId);
        // ★ 切片必须删（2026-11-05 修）：这两个索引生命周期不同，只删 pm-ai-docs 会留下
        //   "检索得到、回源不到"的孤儿切片——引用照样生成，主系统却映射不到附件，
        //   用户看到的就是"出处「附件」在主系统中已查不到对应附件"。
        if (docRepository.osDocsAvailable()) {
            try {
                out.put("chunks_deleted", docRepository.deleteChunks(docId));
                out.put("index_chunks_deleted", true);
            } catch (RuntimeException e) {
                out.put("chunks_deleted", 0);
                out.put("index_chunks_deleted", false);
                out.put("index_chunks_warning", "OS 切片删除失败（可手工 delete_by_query doc_id）："
                        + e.getMessage());
            }
        }
        try {
            docRepository.deleteFromOs(docId);
            out.put("index_doc_deleted", true);
        } catch (RuntimeException e) {
            out.put("index_doc_deleted", false);
            out.put("index_doc_warning", "OS 产物删除失败（可手工 delete_by_query doc_id）："
                    + e.getMessage());
        }
        try {
            java.nio.file.Files.deleteIfExists(settings.getWorkDir()
                    .resolve("vectors").resolve(docId + ".json"));
            out.put("vector_cache_deleted", true);
        } catch (Exception e) {
            out.put("vector_cache_deleted", false);
        }
        // 本地中间产物也要删（2026-11-06 补）：以前只删 docs/ 与 vectors/，
        // chunks/<docId>.json（切片原文）与 clean/<docId>.json（清洗前后对照）永久留在盘上。
        // 它们不会被检索（检索走 OS），但"删了还占盘、还能被人工翻到"就是没删干净。
        int leftovers = 0;
        for (String dir : new String[]{"chunks", "clean"}) {
            try {
                if (java.nio.file.Files.deleteIfExists(settings.getWorkDir()
                        .resolve(dir).resolve(docId + ".json"))) {
                    leftovers++;
                }
            } catch (Exception e) {
                out.put(dir + "_warning", e.getMessage());
            }
        }
        out.put("local_artifacts_deleted", leftovers);
        // 元数据 side-car 必须跟着删：它按 docId 存，文档删了还留着就是"只增不减"的泄漏，
        // 而且 size() 指标会一直涨，运维看不出真实文档数。
        try {
            out.put("meta_removed", docMetaStore.remove(docId));
        } catch (RuntimeException e) {
            out.put("meta_removed", false);
            out.put("meta_warning", "元数据清理失败（不影响文档删除，可在 doc-meta.json 里手工删该键）："
                    + e.getMessage());
        }
        // 本身就没有产物、只是来清残留切片的，明确告诉调用方"清干净了"，避免误判失败
        if (!docExists) {
            out.put("note", "该文档的产物已不存在，本次只清理了残留切片");
        }
        return ApiResponse.ok(out);
    }

    /**
     * 补录/覆盖一份文档的<b>过滤元数据</b>（{@code attachment_id} / {@code project_id} /
     * {@code phase_code} / {@code security_level} / {@code doc_type} / {@code source}）。
     *
     * <p>为什么需要这个入口：这些字段是检索侧"先过滤再检索"（{@code doc_ids} / {@code attachmentIds} /
     * {@code projectId} 硬作用域）的<b>前提</b>，而切片本身没有项目/密级信息
     * （事实源在主系统的附件表：{@code attachment_id → project_id/密级}）。
     * AI 侧提供这条补录通道之后，主系统可以：① 解析入库后回填一次；
     * ② 元数据变更时<b>只回填不重解析</b>（重解析要重跑 OCR，代价高得多）。
     * 回填完调 {@code POST /admin/reindex?docIds=<id>} 即可把新元数据写进索引。
     *
     * <p>请求体是 snake_case 的键值对象，例如
     * {@code {"attachment_id":"8842","project_id":"55","security_level":"内部"}}。
     *
     * <p><b>默认是"补录"（只补空字段，已有值不动）</b>，与解析入库时的自证写入同一套纪律：
     * 元数据的知情人不同（附件/项目由解析侧知道，阶段/资料类型只有主系统知道），
     * 若每次推送都整体覆盖，一次只带 {@code project_id} 的调用就会把 {@code attachment_id} 抹空，
     * 重索引后按附件过滤全部失效，而且没有任何报错。确需整体重置时在请求体里加
     * {@code "replace": true}。
     */
    @PutMapping("/{docId}/meta")
    public Map<String, Object> putMeta(@PathVariable String docId, @RequestBody(required = false)
                                       Map<String, Object> body) {
        StoredDoc doc = docRepository.get(docId);
        if (doc == null) {
            throw ApiException.notFound("文档不存在：" + docId);
        }
        DocMeta incoming = DocMeta.fromMap(body);
        boolean replace = body != null && Boolean.parseBoolean(String.valueOf(body.get("replace")));
        DocMeta meta = replace ? incoming : docMetaStore.get(docId).fillMissing(incoming);
        docMetaStore.put(docId, meta);
        // 无状态化 A 项：元数据变了就重写 OS 产物（pm-ai-docs 的过滤字段随之更新，
        // 清单按项目过滤、删除级联对账读的都是它）
        docRepository.persistToOs(doc);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("doc_id", docId);
        out.put("meta", meta.toMap());
        out.put("hint", "元数据已落 work/doc-meta.json 与 OS 产物索引；"
                + "要让切片索引里的元数据也带上它，请再调 POST /admin/reindex?docIds=" + docId);
        return ApiResponse.ok(out);
    }

    /** 读取已补录的元数据（没有就是空值，不编造）。 */
    @GetMapping("/{docId}/meta")
    public Map<String, Object> getMeta(@PathVariable String docId) {
        if (docRepository.get(docId) == null) {
            throw ApiException.notFound("文档不存在：" + docId);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("doc_id", docId);
        out.put("meta", docMetaStore.get(docId).toMap());
        return ApiResponse.ok(out);
    }

    private long sizeOf(Path path) {
        try {
            return Files.size(path);
        } catch (Exception e) {
            return 0L;
        }
    }

    /**
     * 对**已解析文档**做要素抽取（复用已存全文，不重传、不重跑 OCR）。
     *
     * <p>与 {@code POST /analyze} 的区别：那条要传文件，会把 OCR 再跑一遍；
     * 这条直接读 {@code work/docs/<docId>.json} / OS 里的分页文本，只做一次大模型调用。
     * 合同信息回填走这条（上传时已经解析过，没必要为了抽字段再 OCR 一遍）。
     *
     * <p>{@code instruction} 用表单参数而不是 JSON 体：与 {@code /analyze} 的参数形状一致，
     * 主系统两处调用可以共用一个请求构造器。
     */
    @PostMapping("/{docId}/extract")
    public Map<String, Object> extract(@PathVariable String docId,
                                       @RequestParam(name = "instruction", defaultValue = "") String instruction) {
        StoredDoc doc = docRepository.get(docId);
        if (doc == null) {
            throw ApiException.notFound("文档不存在");
        }
        // L1 交互式准入：抽取要调 chat 模型，与 /analyze、/chat 同口径。
        // 不拿 permit 直接调模型会被 PipelineGate 判定"违反 L1→L2 顺序"并抛错
        // （真机首跑就是这样：抽取永远拿不到结果，主系统只看到"未抽到可识别的 JSON"）。
        com.pmgt.ai.common.gate.GateResult admission = null;
        try {
            if (gate != null) {
                admission = gate.admitInteractive(null);
                if (!admission.admitted()) {
                    throw ApiException.unavailable(admission.describe());
                }
            }
            return ApiResponse.ok(analyzeService.analyzeParsed(doc, instruction,
                    com.pmgt.ai.module.llm.AnalyzeService.EXTRACT_SYSTEM_PROMPT).toPayload());
        } finally {
            if (admission != null) {
                admission.close();
            }
        }
    }
}
