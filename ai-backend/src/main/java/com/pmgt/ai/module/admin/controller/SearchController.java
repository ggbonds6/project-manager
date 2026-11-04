package com.pmgt.ai.module.admin.controller;

import com.pmgt.ai.common.gate.GateResult;
import com.pmgt.ai.common.gate.PipelineGate;
import com.pmgt.ai.common.web.ApiException;
import com.pmgt.ai.common.web.ApiResponse;
import com.pmgt.ai.module.retrieval.RetrievalService;
import com.pmgt.ai.module.retrieval.SearchPort;
import com.pmgt.ai.module.retrieval.SearchScope;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 检索调试端点（评估基线用，2026-11-04 新增）。
 *
 * <p>为什么需要它：评估体系要算 <b>recall@5 / MRR@10</b>，必须能看到"检索返回了哪些切片、第几页"，
 * 而 {@code /chat} 只给最终引用（经过生成裁剪，不是召回全集）。本端点直接暴露
 * {@link RetrievalService#searchInScope} 的 top-k，命中里带 {@code page_no} 与 {@code chunk_key}。
 *
 * <p>位置与边界：{@code /admin/**} 同 {@code /admin/reindex} 一样是运维面（本服务无入站鉴权，
 * 只在内网使用）；<b>不参与任何业务链路</b>，仅供脚本/人工排查。
 *
 * <pre>
 *   curl -XPOST 'http://127.0.0.1:8100/admin/search' -H 'Content-Type: application/json' \
 *     -d '{"query":"合同第二期付款比例是多少","docIds":["57b34440a8ba417e"],"topK":5}'
 * </pre>
 */
@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
public class SearchController {

    private final RetrievalService retrievalService;
    /** 交互式闸门：检索会调 embed 模型，必须持有 L1 permit（否则触发 H1 顺序校验，2026-11-04 现场）。 */
    private final PipelineGate gate;

    @PostMapping("/search")
    public Map<String, Object> search(@RequestBody(required = false) Map<String, Object> body) {
        if (body == null) {
            throw ApiException.badRequest("请求体不能为空：{\"query\":\"...\",\"docIds\":[...]}");
        }
        Object q = body.get("query");
        String query = q == null ? "" : String.valueOf(q).strip();
        if (query.isEmpty()) {
            throw ApiException.badRequest("query 不能为空");
        }
        List<String> docIds = new ArrayList<>();
        Object rawIds = body.get("docIds");
        if (rawIds instanceof List<?> list) {
            for (Object id : list) {
                if (id != null && !String.valueOf(id).isBlank()) {
                    docIds.add(String.valueOf(id).strip());
                }
            }
        }
        int topK = intOf(body.get("topK"), 5);
        Integer recall = body.get("recall") == null ? null : intOf(body.get("recall"), 0);

        SearchScope scope = docIds.isEmpty() ? SearchScope.empty() : SearchScope.ofDocIds(docIds);
        // 检索会调 embed 模型（L2 资源）：必须先拿 L1 业务 permit，否则触发「违反 L1→L2 获取顺序（H1）」。
        GateResult admission = null;
        SearchPort.SearchResult result;
        try {
            if (gate != null) {
                admission = gate.admitInteractive(null);
                if (!admission.admitted()) {
                    throw ApiException.unavailable(admission.describe());
                }
            }
            result = recall == null
                    ? retrievalService.searchInScope(query, topK, scope)
                    : retrievalService.searchInScope(query, topK, scope, recall);
        } finally {
            if (admission != null) {
                admission.close();
            }
        }

        List<Map<String, Object>> hits = new ArrayList<>();
        for (SearchPort.Hit hit : result.hits()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("doc_id", hit.docId());
            item.put("filename", hit.filename());
            item.put("page_no", hit.pageNo());
            item.put("chunk_key", hit.chunkKey());
            item.put("score", hit.score());
            item.put("keyword_score", hit.keywordScore());
            item.put("vector_score", hit.vectorScore());
            item.put("is_table", hit.isTable());
            String text = hit.text() == null ? "" : hit.text();
            item.put("text", text.length() > 160 ? text.substring(0, 160) : text);
            hits.add(item);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("found", result.found());
        out.put("retrieval", result.retrieval());
        out.put("reranked", result.reranked());
        out.put("note", result.note());
        out.put("hits", hits);
        return ApiResponse.ok(out);
    }

    private static int intOf(Object value, int fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
