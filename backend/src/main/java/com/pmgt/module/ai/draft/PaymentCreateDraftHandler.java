package com.pmgt.module.ai.draft;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pmgt.module.ai.entity.AiAgentDraft;
import com.pmgt.module.log.service.OperationLogService;
import com.pmgt.module.project.entity.Payment;
import com.pmgt.module.project.mapper.PaymentMapper;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 动作 {@code payment.create}：把付款草稿落成一条 payment。
 *
 * <p>只接受白名单字段（节点/金额/日期/凭证/收款信息），**不接受**来自模型的 project_id 覆盖——
 * 项目归属以草稿创建时的 projectId 为准，防止"模型把款记到别的项目上"。
 */
@Component
public class PaymentCreateDraftHandler implements DraftActionHandler {

    private final PaymentMapper paymentMapper;
    private final OperationLogService operationLogService;
    private final ObjectMapper json = new ObjectMapper();

    public PaymentCreateDraftHandler(PaymentMapper paymentMapper, OperationLogService operationLogService) {
        this.paymentMapper = paymentMapper;
        this.operationLogService = operationLogService;
    }

    @Override
    public String action() {
        return "payment.create";
    }

    @Override
    public Map<String, Object> before(AiAgentDraft draft, Map<String, Object> payload) {
        // 新增类没有"现值"：前端据此把字段全部渲染成「新增」
        return Map.of();
    }

    @Override
    public Long apply(AiAgentDraft draft, Map<String, Object> payload, Long userId) {
        Payment p = new Payment();
        // 项目归属只认草稿上的 projectId（不看 payload）
        p.setProjectId(draft.getProjectId());
        p.setContractId(longOf(payload, "contractId"));
        p.setNodeCode(text(payload, "nodeCode"));
        p.setNodeName(text(payload, "nodeName"));
        p.setConditionDesc(text(payload, "conditionDesc"));
        p.setPlanAmount(decimalOf(payload, "planAmount"));
        p.setPaidAmount(decimalOf(payload, "paidAmount"));
        p.setPlanDate(dateOf(payload, "planDate"));
        p.setPaidDate(dateOf(payload, "paidDate"));
        p.setStatus(text(payload, "status") == null ? "UNPAID" : text(payload, "status"));
        p.setPayMethod(text(payload, "payMethod"));
        p.setHandler(text(payload, "handler"));
        p.setInvoiceNo(text(payload, "invoiceNo"));
        p.setVoucherNo(text(payload, "voucherNo"));
        p.setPayeeName(text(payload, "payeeName"));
        p.setPayeeBank(text(payload, "payeeBank"));
        p.setPayeeAccount(text(payload, "payeeAccount"));
        p.setRemark(text(payload, "remark"));
        paymentMapper.insert(p);

        operationLogService.log("PROJECT", draft.getProjectId(), "AI_DRAFT_CONFIRM",
                "AI 草稿落库：新增付款「" + nvl(p.getNodeName(), p.getNodeCode()) + "」金额 "
                        + (p.getPaidAmount() == null ? "0" : p.getPaidAmount().toPlainString())
                        + "（草稿 " + draft.getDraftId() + "）");
        return p.getId();
    }

    private String text(Map<String, Object> payload, String key) {
        Object v = payload.get(key);
        if (v == null) {
            return null;
        }
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }

    private Long longOf(Map<String, Object> payload, String key) {
        String s = text(payload, key);
        if (s == null) {
            return null;
        }
        try {
            return Long.valueOf(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private BigDecimal decimalOf(Map<String, Object> payload, String key) {
        String s = text(payload, key);
        if (s == null) {
            return null;
        }
        try {
            // 兼容"1,234.56""￥1234.56"这类从原文抄来的写法
            return new BigDecimal(s.replace(",", "").replace("￥", "").replace("元", "").trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private LocalDate dateOf(Map<String, Object> payload, String key) {
        String s = text(payload, key);
        if (s == null) {
            return null;
        }
        try {
            return LocalDate.parse(s.length() > 10 ? s.substring(0, 10) : s);
        } catch (Exception e) {
            return null;
        }
    }

    private static String nvl(String a, String b) {
        return a != null ? a : (b != null ? b : "");
    }

    /** 供单测/调试：把草稿 payload 的 JSON 转成 Map（与 Service 同一口径）。 */
    Map<String, Object> parse(String payloadJson) {
        try {
            return json.readValue(payloadJson, Map.class);
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }
}
