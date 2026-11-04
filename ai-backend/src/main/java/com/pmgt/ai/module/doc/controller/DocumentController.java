package com.pmgt.ai.module.doc.controller;

import com.pmgt.ai.common.gate.GateResult;
import com.pmgt.ai.common.gate.PipelineGate;
import com.pmgt.ai.common.util.ProgressFn;
import com.pmgt.ai.common.web.ApiException;
import com.pmgt.ai.common.web.ApiResponse;
import com.pmgt.ai.common.web.TempUploads;
import com.pmgt.ai.module.doc.DocumentReader;
import com.pmgt.ai.module.doc.DocumentText;
import com.pmgt.ai.module.retrieval.DocMeta;
import com.pmgt.ai.module.retrieval.DocMetaStore;
import com.pmgt.ai.module.store.DocRepository;
import com.pmgt.ai.module.store.DocStore;
import com.pmgt.ai.module.store.StoredDoc;
import lombok.RequiredArgsConstructor;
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
            StoredDoc stored = docStore.save(tempUploads.originalName(file), doc, sizeOf(path));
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

    @DeleteMapping("/{docId}")
    public Map<String, Object> delete(@PathVariable String docId) {
        // 无状态化 A 项：产物可能在 OS 里而本地没有（work/ 被清空的副本），两处都没有才算不存在
        if (docRepository.get(docId) == null) {
            throw ApiException.notFound("文档不存在");
        }
        docStore.delete(docId);
        // ★ 级联清理检索产物（2026-11-04）：只删 work/docs 会让 OS 里的切片变成"检索不到但删不掉"的孤儿
        //   （OS 驱动候选后，残留切片仍会进候选池）。三步（产物/切片/向量缓存）都 best-effort：
        //   文档本体已删，清理失败只记日志（残留可由 delete_by_query 兜底）。
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("deleted", docId);
        try {
            docRepository.deleteFromOs(docId);
            out.put("index_doc_deleted", true);
        } catch (Exception e) {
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
     * <p>请求体是 snake_case 的键值对象（缺的字段按空处理），例如
     * {@code {"attachment_id":"8842","project_id":"55","security_level":"内部"}}。
     */
    @PutMapping("/{docId}/meta")
    public Map<String, Object> putMeta(@PathVariable String docId, @RequestBody(required = false)
                                       Map<String, Object> body) {
        StoredDoc doc = docRepository.get(docId);
        if (doc == null) {
            throw ApiException.notFound("文档不存在：" + docId);
        }
        DocMeta meta = DocMeta.fromMap(body);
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
}
