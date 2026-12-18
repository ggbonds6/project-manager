package com.pmgt.module.ai.tool.tools;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pmgt.module.ai.tool.core.AiTool;
import com.pmgt.module.ai.tool.core.AiToolKind;
import com.pmgt.module.ai.tool.core.ToolContext;
import com.pmgt.module.ai.tool.core.ToolResult;
import com.pmgt.module.project.entity.Payment;
import com.pmgt.module.project.mapper.PaymentMapper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 读工具：列付款/发票/凭证。
 *
 * <p>审计问得最多的就是这一类（"第几期付了多少、发票号多少、谁经办"），
 * 所以投影里保留发票号、凭证号、经办人与收款户名；**收款账号不进上下文**（够用且少泄露，
 * 真要对账号，页面上看原文更合适）。
 */
@Component
public class ListPaymentsTool implements AiTool {

    private static final int MAX_LIMIT = 50;
    private static final int DEFAULT_LIMIT = 20;

    private final PaymentMapper paymentMapper;

    public ListPaymentsTool(PaymentMapper paymentMapper) {
        this.paymentMapper = paymentMapper;
    }

    @Override
    public String name() {
        return "list_payments";
    }

    @Override
    public String description() {
        return "列出项目的付款记录（节点/计划/实付/日期/状态/发票号/凭证号/经办人/收款户名）。";
    }

    @Override
    public AiToolKind kind() {
        return AiToolKind.READ;
    }

    @Override
    public String[] tables() {
        return new String[]{"payment"};
    }

    @Override
    public Map<String, Object> inputSchema() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("projectId", Map.of("type", "integer", "description", "项目 id；缺省用当前项目"));
        props.put("status", Map.of("type", "string", "description", "付款状态：UNPAID / PART / PAID"));
        props.put("limit", Map.of("type", "integer", "description", "最多返回几条，默认 20，上限 50"));
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", props);
        return schema;
    }

    @Override
    public ToolResult execute(ToolContext ctx, Map<String, Object> args) {
        Long projectId = GetProjectTool.longArg(args, "projectId");
        if (projectId == null) {
            projectId = ctx == null ? null : ctx.projectId();
        }
        if (projectId == null) {
            return ToolResult.fail("BAD_ARGS", "缺少 projectId，且当前对话没有指定项目");
        }
        Object statusRaw = args.get("status");
        String status = statusRaw == null ? null : String.valueOf(statusRaw).trim();
        int limit = clamp(GetProjectTool.longArg(args, "limit"));

        LambdaQueryWrapper<Payment> qw = new LambdaQueryWrapper<Payment>()
                .eq(Payment::getProjectId, projectId)
                .orderByAsc(Payment::getId)
                .last("FETCH FIRST " + limit + " ROWS ONLY");
        if (StringUtils.hasText(status)) {
            qw.eq(Payment::getStatus, status.toUpperCase());
        }
        List<Payment> rows = paymentMapper.selectList(qw);

        List<Map<String, Object>> list = new ArrayList<>();
        for (Payment p : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("paymentId", p.getId());
            m.put("nodeCode", p.getNodeCode());
            m.put("nodeName", p.getNodeName());
            m.put("planAmount", p.getPlanAmount());
            m.put("paidAmount", p.getPaidAmount());
            m.put("planDate", p.getPlanDate());
            m.put("paidDate", p.getPaidDate());
            m.put("status", p.getStatus());
            m.put("contractId", p.getContractId());
            m.put("invoiceNo", p.getInvoiceNo());
            m.put("voucherNo", p.getVoucherNo());
            m.put("handler", p.getHandler());
            m.put("payeeName", p.getPayeeName());
            m.put("payeeBank", p.getPayeeBank());
            list.add(m);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("projectId", projectId);
        data.put("count", list.size());
        data.put("payments", list);
        if (list.isEmpty()) {
            return ToolResult.ok(data, "该项目没有符合条件的付款记录");
        }
        return ToolResult.ok(data, "该项目返回 " + list.size() + " 条付款记录");
    }

    private static int clamp(Long raw) {
        if (raw == null || raw <= 0) {
            return DEFAULT_LIMIT;
        }
        return (int) Math.min(raw, MAX_LIMIT);
    }
}
