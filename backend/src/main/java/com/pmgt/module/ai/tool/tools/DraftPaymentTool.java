package com.pmgt.module.ai.tool.tools;

import com.pmgt.module.ai.draft.AiAgentDraftService;
import com.pmgt.module.ai.entity.AiAgentDraft;
import com.pmgt.module.ai.tool.core.AiTool;
import com.pmgt.module.ai.tool.core.AiToolKind;
import com.pmgt.module.ai.tool.core.ToolContext;
import com.pmgt.module.ai.tool.core.ToolResult;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 写工具：起草一条付款记录（**只产草稿，不落库**）。
 *
 * <p>这是"对话办事"的第一个真实动作：模型从支付单/凭证里抽出字段 → 调它 → 生成草稿 →
 * 用户在 Diff 卡片上确认后才写 payment。
 *
 * <p>为什么把 evidence 做成必传：没有出处的草稿等于让用户盲签，界面上没法回答"凭什么"。
 */
@Component
public class DraftPaymentTool implements AiTool {

    private final AiAgentDraftService draftService;

    public DraftPaymentTool(AiAgentDraftService draftService) {
        this.draftService = draftService;
    }

    @Override
    public String name() {
        return "draft_payment";
    }

    @Override
    public String action() {
        // 工具名给模型看，动作键给权限用：动作用业务语义
        return "payment.create";
    }

    @Override
    public String description() {
        return "根据支付单/凭证起草一条付款记录（不直接写入，需用户确认）。"
                + "必须给出依据（附件 id 与页码）。金额与日期按原文填写，不要猜。";
    }

    @Override
    public AiToolKind kind() {
        return AiToolKind.WRITE_DRAFT;
    }

    @Override
    public String[] tables() {
        return new String[]{"payment"};
    }

    @Override
    public Map<String, Object> inputSchema() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("nodeCode", Map.of("type", "string",
                "description", "付款节点：PREPAY / ARRIVAL / FIRST_ACCEPT / FINAL_ACCEPT / WARRANTY"));
        props.put("nodeName", Map.of("type", "string", "description", "节点名称（如「第二期初验款」）"));
        props.put("paidAmount", Map.of("type", "string", "description", "本次实付金额（元，原文数字）"));
        props.put("paidDate", Map.of("type", "string", "description", "付款日期 YYYY-MM-DD"));
        props.put("invoiceNo", Map.of("type", "string", "description", "发票号"));
        props.put("voucherNo", Map.of("type", "string", "description", "凭证号"));
        props.put("handler", Map.of("type", "string", "description", "经办人"));
        props.put("payeeName", Map.of("type", "string", "description", "收款户名"));
        props.put("payeeBank", Map.of("type", "string", "description", "收款开户行"));
        props.put("contractId", Map.of("type", "integer", "description", "所属合同 id（可选）"));
        props.put("evidence", Map.of("type", "object",
                "description", "依据：{attachmentId, pageNo, snippet}"));

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", props);
        schema.put("required", java.util.List.of("paidAmount", "paidDate", "evidence"));
        return schema;
    }

    @Override
    public ToolResult execute(ToolContext ctx, Map<String, Object> args) {
        if (ctx == null || ctx.projectId() == null) {
            return ToolResult.fail("BAD_ARGS", "缺少项目上下文，无法起草付款记录");
        }
        Object amount = args.get("paidAmount");
        Object date = args.get("paidDate");
        Object evidence = args.get("evidence");
        if (amount == null || date == null) {
            return ToolResult.fail("BAD_ARGS", "金额与日期是必填（按原文填写，不要猜）");
        }
        if (!(evidence instanceof Map<?, ?> ev) || ev.isEmpty()) {
            return ToolResult.fail("BAD_ARGS", "必须提供依据（附件 id 与页码），否则用户无法核对");
        }

        Map<String, Object> payload = new LinkedHashMap<>(args);
        payload.remove("evidence");
        Map<String, Object> evidenceMap = new LinkedHashMap<>();
        ev.forEach((k, v) -> evidenceMap.put(String.valueOf(k), v));

        AiAgentDraft draft = draftService.create(ctx.conversationId() == null ? "pm" : "pm",
                ctx.conversationId(), ctx.projectId(), action(), payload, evidenceMap,
                ctx.userId(), ctx.roles());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("draftId", draft.getDraftId());
        data.put("action", draft.getAction());
        data.put("status", draft.getStatus());
        return ToolResult.ok(data, "已起草付款记录（草稿 " + draft.getDraftId() + "），等待用户确认");
    }
}
