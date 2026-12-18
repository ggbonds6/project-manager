package com.pmgt.module.ai.service;

import com.pmgt.module.ai.client.AiJson;
import com.pmgt.module.ai.dto.AiChatResponse;
import com.pmgt.module.ai.dto.AiCitationVO;
import com.pmgt.module.ai.dto.AiSystemDataVO;
import com.pmgt.module.ai.dto.AiToolTraceVO;
import com.pmgt.module.attach.entity.Attachment;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 服务 {@code /chat} 响应 → §9 #9 契约的<b>适配器</b>。
 *
 * <p>单独成类的理由：这是整个集成里字段映射最密集的一段（snake_case→camelCase、
 * 秒→毫秒、trace→toolTrace、引用回填 attachmentId），把它做成一个<b>纯函数式组件</b>
 * 就能用单测把契约钉死，而不必启动 Spring 上下文或连数据库。
 *
 * <h2>引用（citations）怎么来的</h2>
 * 直接读 AI 服务的 {@code data.citations}：
 * {@code [{index, doc_id, filename, page_no, snippet, score}]}，编号由 AI 服务内部的引用
 * 注册表分配，与答案里的 {@code [1]}、{@code [2]} 一一对应。
 * <b>字段缺失（AI 服务尚未发版）时一律给空数组</b>——绝不从 {@code trace.brief} 里
 * 正则抠页码来"凑"引用：那种引用页码不可靠，而"引用可核验"是本项目建立信任的关键，
 * 宁可前端显示"本次没有可跳转的出处"。
 *
 * <h2>为什么会 degraded</h2>
 * AI 服务在向量检索不可用时会降级为关键词召回，并把说明写进检索工具的 {@code note}
 * （随 {@code trace.brief} 带出，形如"…（向量服务不可用，本次仅关键词召回）"）。
 * 这个标记必须透给用户，否则"答不出来"会被误判成"文档里没有"。
 */
@Component
public class AiAnswerAdapter {

    private static final String NO_DOC_ANSWER_HINT = "还没有可问答的文档";

    /** 从 brief 里取命中条数：AI 服务的 search_documents 摘要形如「命中 3 段：…」。 */
    private static final Pattern HIT_COUNT = Pattern.compile("(?:命中|找到)\\s*(\\d+)\\s*(?:段|条)");

    /**
     * 把 AI 响应组装成前端契约。
     *
     * @param data           AI 服务 {@code /chat} 的 {@code data} 段
     * @param attachmentsById 作用域内附件（key = 主系统附件 id），用于回填引用
     * @param conversationId 原样回显的会话 id
     * @param elapsedMs      主系统侧统计的总耗时
     */
    public AiChatResponse adapt(Map<String, Object> data,
                               Map<Long, Attachment> attachmentsById,
                               String conversationId,
                               long elapsedMs) {
        AiChatResponse out = new AiChatResponse();
        out.setConversationId(conversationId);
        out.setAnswer(AiJson.text(data, "answer"));
        out.setCitations(citations(data, attachmentsById));
        out.setSystemData(systemData(data));
        out.setToolTrace(toolTrace(data));
        out.setDegraded(degraded(data));
        // 反问协议（2026-11-06）：AI 侧在答案里识别到 clarify 时会给 status=NEED_INPUT。
        // 这里原样透传，**不解释、不补全**——语义由 AI 侧一处决定，主系统只负责落库与恢复。
        out.setStatus(AiJson.has(data, "status") ? AiJson.text(data, "status") : "ANSWERED");
        Object clarify = data.get("clarify");
        out.setClarify(clarify);
        out.setNotice(notice(data));
        out.setElapsedMs(elapsedMs);
        return out;
    }

    /** 引用：snake_case → camelCase，并用 {@code attachment.ai_doc_id} 回填 {@code attachmentId}。 */
    private List<AiCitationVO> citations(Map<String, Object> data, Map<Long, Attachment> attachmentsById) {
        List<AiCitationVO> out = new ArrayList<>();
        Map<String, Attachment> byDocId = byDocId(attachmentsById);
        List<Map<String, Object>> raw = AiJson.asList(data.get("citations"));
        int fallbackIndex = 0;
        for (Map<String, Object> item : raw) {
            AiCitationVO vo = new AiCitationVO();
            // index 缺失时按出现顺序兜底编号——前端要靠它和答案里的 [n] 对上，
            // 给 null 会让整条引用无法定位，顺序编号至少不比现状更差
            vo.setIndex(AiJson.has(item, "index") ? AiJson.intValue(item, "index", ++fallbackIndex) : ++fallbackIndex);
            vo.setDocId(AiJson.nullableText(item, "doc_id"));
            vo.setFilename(AiJson.nullableText(item, "filename"));
            vo.setPageNo(AiJson.has(item, "page_no") ? AiJson.intValue(item, "page_no", 0) : null);
            vo.setSnippet(AiJson.nullableText(item, "snippet"));
            vo.setScore(AiJson.has(item, "score") ? AiJson.doubleValue(item, "score", 0.0) : null);
            Attachment att = vo.getDocId() == null ? null : byDocId.get(vo.getDocId());
            // 映射不到（文档已删 / 不在本次活动范围）时保持 null：前端会渲染成
            // 不可点击的「文件名 第 N 页（附件已删除）」，而不是把映射责任推给前端
            vo.setAttachmentId(att == null ? null : att.getId());
            out.add(vo);
        }
        return out;
    }

    /**
     * 「来自系统数据」区块（2026-11-04 接通，L2 混合引用）。
     *
     * <p>数据来自 AI 侧工具轨迹里 {@code query_business_data} 的 {@code data} 段（受控查询原样返回）：
     * 单行结果（合同总额 / 资金执行 / 状态计数）逐字段拆成 label-value；多行结果（合同/付款清单）只给条数。
     *
     * <p>为什么在这里拆：主系统是"业务含义"的唯一持有者——AI 侧只知道自己查了什么，
     * 不知道"contractAmountTotal 对外该叫合同总额"。
     */
    private List<AiSystemDataVO> systemData(Map<String, Object> data) {
        List<AiSystemDataVO> out = new ArrayList<>();
        for (Map<String, Object> trace : AiJson.asList(data.get("trace"))) {
            Object raw = trace.get("data");
            if (!(raw instanceof Map<?, ?> rawMap)) {
                continue;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> payload = (Map<String, Object>) rawMap;
            String entity = AiJson.text(trace, "name");
            Map<?, ?> args = trace.get("arguments") instanceof Map<?, ?> a ? a : Map.of();
            String entityName = args.get("entity") == null ? entity : String.valueOf(args.get("entity"));
            Object filters = args.get("filters");
            String kind = filters instanceof Map<?, ?> f && f.get("kind") != null
                    ? String.valueOf(f.get("kind")) : null;

            String unit = AiJson.text(payload, "unit");
            String caliber = AiJson.text(payload, "caliber");
            String dataTime = AiJson.text(payload, "data_time");
            String scope = AiJson.text(payload, "scope");
            List<Map<String, Object>> rows = AiJson.asList(payload.get("rows"));

            if (rows.isEmpty()) {
                out.add(systemDatum(labelOf(entityName, kind, null), "无匹配数据", unit, caliber, dataTime, scope));
                continue;
            }
            if (rows.size() > 1) {
                out.add(systemDatum(labelOf(entityName, kind, null), rows.size() + " 条记录", "条",
                        caliber, dataTime, scope));
                continue;
            }
            // 单行：逐字段拆（跳过空值；最多 8 个，避免长表刷屏）
            int emitted = 0;
            for (Map.Entry<String, Object> entry : rows.get(0).entrySet()) {
                if (emitted >= 8) {
                    break;
                }
                Object value = entry.getValue();
                if (value == null || String.valueOf(value).isBlank() || value instanceof Map || value instanceof List) {
                    continue;
                }
                String fieldLabel = fieldLabel(entry.getKey());
                if (fieldLabel == null) {
                    continue;
                }
                out.add(systemDatum(fieldLabel, String.valueOf(value), unitFor(entry.getKey(), unit),
                        caliber, dataTime, scope));
                emitted++;
            }
        }
        return out;
    }

    private AiSystemDataVO systemDatum(String label, String value, String unit,
                                       String caliber, String dataTime, String scope) {
        AiSystemDataVO vo = new AiSystemDataVO();
        vo.setLabel(label);
        vo.setValue(value);
        vo.setUnit(unit);
        vo.setCaliber(caliber);
        vo.setDataTime(dataTime);
        vo.setScope(scope);
        return vo;
    }

    /** 字段中文名（只收录受控查询里会出现、且对外有意义的字段；其它字段跳过，不硬编造）。 */
    private static final Map<String, String> FIELD_LABELS = Map.ofEntries(
            Map.entry("contractAmountTotal", "合同总额"),
            Map.entry("paidAmountTotal", "已付款"),
            Map.entry("unpaidAmount", "未付款"),
            Map.entry("executionRatePercent", "资金执行率"),
            Map.entry("contractCount", "合同数"),
            Map.entry("paymentNodeCount", "付款节点数"),
            Map.entry("unpaidNodeCount", "未付节点数"),
            Map.entry("statusLabel", "状态"),
            Map.entry("count", "数量"),
            Map.entry("projectName", "项目"),
            Map.entry("name", "名称"));

    /** 列名 → 中文；未收录返回 null（调用方跳过该字段）。 */
    private static String fieldLabel(String key) {
        return key == null ? null : FIELD_LABELS.get(key);
    }

    /** 数值单位：比率补 %、计数补「个」、文本类无单位；其余（金额）沿用查询返回的 unit。 */
    private static String unitFor(String key, String fallback) {
        if (key == null) {
            return fallback;
        }
        if (key.endsWith("Percent")) {
            return "%";
        }
        if (key.endsWith("Count") || "count".equals(key)) {
            return "个";
        }
        if ("name".equals(key) || "projectName".equals(key) || "statusLabel".equals(key)) {
            return "";
        }
        return fallback;
    }

    /** 区块标签：统计口径优先用 kind 的中文名，其次 entity 名。 */
    private static String labelOf(String entityName, String kind, String fallback) {
        if (kind != null) {
            return switch (kind) {
                case "contract_amount_total" -> "合同金额合计";
                case "payment_progress" -> "合同与付款执行情况";
                case "project_status_count" -> "项目状态统计";
                case "phase_attachment_count" -> "阶段附件数";
                case "type_distribution" -> "项目类型分布";
                case "year_amount" -> "年度金额";
                default -> kind;
            };
        }
        if ("projects".equals(entityName)) {
            return "项目信息";
        }
        if ("contracts".equals(entityName)) {
            return "合同清单";
        }
        if ("payments".equals(entityName)) {
            return "付款记录";
        }
        return fallback == null ? "系统数据" : fallback;
    }

    /** 工具轨迹：{@code elapsed}（秒）→ {@code elapsedMs}（毫秒），{@code brief} → {@code summary}。 */
    private List<AiToolTraceVO> toolTrace(Map<String, Object> data) {
        List<AiToolTraceVO> out = new ArrayList<>();
        for (Map<String, Object> item : AiJson.asList(data.get("trace"))) {
            AiToolTraceVO vo = new AiToolTraceVO();
            vo.setName(AiJson.text(item, "name"));
            vo.setSummary(AiJson.nullableText(item, "brief"));
            vo.setElapsedMs(Math.round(AiJson.doubleValue(item, "elapsed", 0.0) * 1000));
            vo.setHitCount(hitCount(vo.getSummary()));
            out.add(vo);
        }
        return out;
    }

    /**
     * 命中条数：AI 服务只在 brief 文案里带了这个数字，没有独立字段。
     *
     * <p>解析失败就返回 null（前端把 null 当"未知"处理），不要用 0 冒充——
     * "命中 0 条"与"不知道命中几条"在排障时含义不同。
     */
    private Integer hitCount(String brief) {
        if (brief == null || brief.isBlank()) {
            return null;
        }
        Matcher m = HIT_COUNT.matcher(brief);
        return m.find() ? Integer.valueOf(m.group(1)) : null;
    }

    /**
     * 是否降级。
     *
     * <p>两个来源：① trace/brief 里的降级文案（向量不可用改关键词召回）；
     * ② 模型侧出错（{@code stopped_reason=error}，answer 里是"问答失败"）。
     * 第二种也标 degraded，因为用户必须知道"这次不是没有答案，而是没答成"。
     */
    private boolean degraded(Map<String, Object> data) {
        String stopped = AiJson.text(data, "stopped_reason");
        if ("error".equals(stopped)) {
            return true;
        }
        String note = retrievalNote(data);
        return note != null && (note.contains("降级") || note.contains("关键词"));
    }

    /**
     * 降级/异常说明。
     *
     * <p>AI 服务的 {@code note} 在检索工具返回值里，经过 ToolAgent 只留了 brief 文案，
     * 所以这里从 trace 的 brief 与 {@code error}/{@code stopped_reason} 综合判断。
     * 没有可说的就返回 null（前端不显示提示条），不要造一句"一切正常"。
     */
    private String notice(Map<String, Object> data) {
        String stopped = AiJson.text(data, "stopped_reason");
        String error = AiJson.text(data, "error");
        String answer = AiJson.text(data, "answer");
        if ("error".equals(stopped)) {
            return error.isBlank() ? "AI 服务报告本次问答失败（未给出原因）" : "问答失败：" + error;
        }
        String note = retrievalNote(data);
        if (note != null) {
            return note;
        }
        if (answer.contains(NO_DOC_ANSWER_HINT)) {
            return "当前作用域内没有可问答的文档";
        }
        if ("max_rounds".equals(stopped)) {
            return "已达到工具调用轮数上限，答案可能不完整";
        }
        return null;
    }

    /** 在 trace 的 brief 里找检索降级说明；找不到返回 null。 */
    private String retrievalNote(Map<String, Object> data) {
        for (Map<String, Object> item : AiJson.asList(data.get("trace"))) {
            String brief = AiJson.text(item, "brief");
            int start = brief.indexOf('（');
            int end = brief.indexOf('）');
            if (start >= 0 && end > start) {
                String inside = brief.substring(start + 1, end);
                if (inside.contains("降级") || inside.contains("关键词") || inside.contains("不可用")) {
                    return inside;
                }
            }
        }
        return null;
    }

    private Map<String, Attachment> byDocId(Map<Long, Attachment> attachmentsById) {
        Map<String, Attachment> out = new LinkedHashMap<>();
        if (attachmentsById != null) {
            for (Attachment a : attachmentsById.values()) {
                if (a != null && a.getAiDocId() != null && !a.getAiDocId().isBlank()) {
                    out.putIfAbsent(a.getAiDocId(), a);
                }
            }
        }
        return out;
    }
}
