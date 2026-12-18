package com.pmgt.module.ai.tool.tools;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pmgt.module.ai.tool.core.AiTool;
import com.pmgt.module.ai.tool.core.AiToolKind;
import com.pmgt.module.ai.tool.core.ToolContext;
import com.pmgt.module.ai.tool.core.ToolResult;
import com.pmgt.module.attach.entity.Attachment;
import com.pmgt.module.attach.mapper.AttachmentMapper;
import com.pmgt.module.project.entity.Payment;
import com.pmgt.module.project.entity.Project;
import com.pmgt.module.project.entity.ProjectContract;
import com.pmgt.module.project.entity.ProjectPhase;
import com.pmgt.module.project.mapper.PaymentMapper;
import com.pmgt.module.project.mapper.ProjectContractMapper;
import com.pmgt.module.project.mapper.ProjectMapper;
import com.pmgt.module.project.mapper.ProjectPhaseMapper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 读工具：项目概览（基本信息 + 阶段/合同/付款/附件的**计数**）。
 *
 * <p>为什么给计数而不给明细：模型追问时按需再调具体工具；一次塞全量明细会把上下文撑爆，
 * 而且多数问题只关心"有没有、几条"。
 */
@Component
public class GetProjectTool implements AiTool {

    private final ProjectMapper projectMapper;
    private final ProjectPhaseMapper phaseMapper;
    private final ProjectContractMapper contractMapper;
    private final PaymentMapper paymentMapper;
    private final AttachmentMapper attachmentMapper;

    public GetProjectTool(ProjectMapper projectMapper, ProjectPhaseMapper phaseMapper,
                          ProjectContractMapper contractMapper, PaymentMapper paymentMapper,
                          AttachmentMapper attachmentMapper) {
        this.projectMapper = projectMapper;
        this.phaseMapper = phaseMapper;
        this.contractMapper = contractMapper;
        this.paymentMapper = paymentMapper;
        this.attachmentMapper = attachmentMapper;
    }

    @Override
    public String name() {
        return "get_project";
    }

    @Override
    public String description() {
        return "查询单个项目的基本信息与阶段/合同/付款/附件的数量。参数 projectId 缺省时用当前对话所在项目。";
    }

    @Override
    public AiToolKind kind() {
        return AiToolKind.READ;
    }

    @Override
    public String[] tables() {
        return new String[]{"project", "project_phase", "project_contract", "payment", "attachment"};
    }

    @Override
    public Map<String, Object> inputSchema() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("projectId", Map.of("type", "integer", "description", "项目 id；不传则用当前项目"));
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", props);
        return schema;
    }

    @Override
    public ToolResult execute(ToolContext ctx, Map<String, Object> args) {
        Long projectId = longArg(args, "projectId");
        if (projectId == null) {
            projectId = ctx == null ? null : ctx.projectId();
        }
        if (projectId == null) {
            return ToolResult.fail("BAD_ARGS", "缺少 projectId，且当前对话没有指定项目");
        }
        Project p = projectMapper.selectById(projectId);
        if (p == null) {
            return ToolResult.fail("NOT_FOUND", "项目不存在：" + projectId);
        }
        long phases = count(phaseMapper.selectCount(new LambdaQueryWrapper<ProjectPhase>()
                .eq(ProjectPhase::getProjectId, projectId)));
        long contracts = count(contractMapper.selectCount(new LambdaQueryWrapper<ProjectContract>()
                .eq(ProjectContract::getProjectId, projectId)));
        List<Payment> payments = paymentMapper.selectList(new LambdaQueryWrapper<Payment>()
                .eq(Payment::getProjectId, projectId));
        BigDecimal paid = payments.stream()
                .map(Payment::getPaidAmount)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        long attachments = count(attachmentMapper.selectCount(new LambdaQueryWrapper<Attachment>()
                .eq(Attachment::getProjectId, projectId)));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("projectId", p.getId());
        data.put("name", p.getName());
        data.put("code", p.getCode());
        data.put("status", p.getStatus());
        data.put("type", p.getType());
        data.put("ownerUnit", p.getOwnerUnit());
        data.put("budgetAmount", p.getBudgetAmount());
        data.put("approveNo", p.getApproveNo());
        data.put("approveDate", p.getApproveDate());
        data.put("planStartDate", p.getPlanStartDate());
        data.put("planFinishDate", p.getPlanFinishDate());
        data.put("actualFinishDate", p.getActualFinishDate());
        data.put("phaseCount", phases);
        data.put("contractCount", contracts);
        data.put("paymentCount", payments.size());
        data.put("paidTotal", paid);
        data.put("attachmentCount", attachments);
        data.put("note", "计数口径：合同按 project_contract 关联表；付款按 payment.project_id；附件按 attachment.project_id");

        return ToolResult.ok(data, String.format("项目「%s」：%d 阶段 / %d 合同 / %d 付款（已付 %s）/ %d 附件",
                p.getName(), phases, contracts, payments.size(), paid.toPlainString(), attachments));
    }

    private static long count(Long v) {
        return v == null ? 0 : v;
    }

    /** 宽松取整数：模型常把 id 写成字符串，直接 Integer.valueOf 会抛异常。 */
    static Long longArg(Map<String, Object> args, String key) {
        Object raw = args.get(key);
        if (raw == null) {
            return null;
        }
        String text = String.valueOf(raw).trim();
        if (!StringUtils.hasText(text)) {
            return null;
        }
        try {
            return Long.valueOf(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
