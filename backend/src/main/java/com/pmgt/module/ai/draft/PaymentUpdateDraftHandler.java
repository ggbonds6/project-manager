package com.pmgt.module.ai.draft;

import com.pmgt.module.ai.entity.AiAgentDraft;
import com.pmgt.module.log.service.OperationLogService;
import com.pmgt.module.project.entity.Payment;
import com.pmgt.module.project.mapper.PaymentMapper;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 动作 {@code payment.update}：修改付款记录（发票号/日期/金额/账户等）。
 *
 * <p>改金额是审计最敏感的操作，所以 before 快照**必须逐字段给现值**——
 * 用户要在 Diff 里看到"原 10,601,268.35 → 新 10,601,268.00"这种差异，否则等于蒙着眼改账。
 */
@Component
public class PaymentUpdateDraftHandler implements DraftActionHandler {

    private final PaymentMapper paymentMapper;
    private final OperationLogService operationLogService;

    public PaymentUpdateDraftHandler(PaymentMapper paymentMapper, OperationLogService operationLogService) {
        this.paymentMapper = paymentMapper;
        this.operationLogService = operationLogService;
    }

    @Override
    public String action() {
        return "payment.update";
    }

    @Override
    public Map<String, Object> before(AiAgentDraft draft, Map<String, Object> payload) {
        Long id = DraftPayload.longOf(payload, "paymentId");
        Payment p = id == null ? null : paymentMapper.selectById(id);
        if (p == null) {
            return Map.of();
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("paidAmount", p.getPaidAmount());
        m.put("paidDate", p.getPaidDate());
        m.put("invoiceNo", p.getInvoiceNo());
        m.put("voucherNo", p.getVoucherNo());
        m.put("status", p.getStatus());
        m.put("handler", p.getHandler());
        return m;
    }

    @Override
    public Long apply(AiAgentDraft draft, Map<String, Object> payload, Long userId) {
        Long id = DraftPayload.longOf(payload, "paymentId");
        Payment p = id == null ? null : paymentMapper.selectById(id);
        if (p == null) {
            throw new IllegalStateException("付款记录不存在：" + id);
        }
        // 只改明确给出的字段：没给的不动（避免"改发票号顺手把金额清空"）
        String paidAmount = DraftPayload.text(payload, "paidAmount");
        if (paidAmount != null) {
            p.setPaidAmount(DraftPayload.decimalOf(payload, "paidAmount"));
        }
        if (DraftPayload.text(payload, "paidDate") != null) {
            p.setPaidDate(DraftPayload.dateOf(payload, "paidDate"));
        }
        if (DraftPayload.text(payload, "invoiceNo") != null) {
            p.setInvoiceNo(DraftPayload.text(payload, "invoiceNo"));
        }
        if (DraftPayload.text(payload, "voucherNo") != null) {
            p.setVoucherNo(DraftPayload.text(payload, "voucherNo"));
        }
        if (DraftPayload.text(payload, "status") != null) {
            p.setStatus(DraftPayload.text(payload, "status"));
        }
        if (DraftPayload.text(payload, "handler") != null) {
            p.setHandler(DraftPayload.text(payload, "handler"));
        }
        paymentMapper.updateById(p);
        operationLogService.log("PROJECT", p.getProjectId(), "AI_DRAFT_CONFIRM",
                "AI 草稿落库：修改付款 " + p.getId() + "（草稿 " + draft.getDraftId() + "）");
        return p.getId();
    }
}
