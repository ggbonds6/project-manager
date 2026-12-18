package com.pmgt.module.ai.draft;

import com.pmgt.module.ai.entity.AiAgentDraft;
import com.pmgt.module.log.service.OperationLogService;
import com.pmgt.module.project.entity.Project;
import com.pmgt.module.project.mapper.ProjectMapper;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 动作 {@code project.update}：修改项目基本信息（批复号/批复金额/日期等）。
 *
 * <p>项目归属只认草稿上的 projectId：不允许 payload 指定别的项目 id，
 * 否则模型可以把 A 项目的批复号写到 B 项目上。
 */
@Component
public class ProjectUpdateDraftHandler implements DraftActionHandler {

    private final ProjectMapper projectMapper;
    private final OperationLogService operationLogService;

    public ProjectUpdateDraftHandler(ProjectMapper projectMapper, OperationLogService operationLogService) {
        this.projectMapper = projectMapper;
        this.operationLogService = operationLogService;
    }

    @Override
    public String action() {
        return "project.update";
    }

    @Override
    public Map<String, Object> before(AiAgentDraft draft, Map<String, Object> payload) {
        Project p = draft.getProjectId() == null ? null : projectMapper.selectById(draft.getProjectId());
        if (p == null) {
            return Map.of();
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("approveNo", p.getApproveNo());
        m.put("budgetAmount", p.getBudgetAmount());
        m.put("approveDate", p.getApproveDate());
        m.put("fundSource", p.getFundSource());
        m.put("planStartDate", p.getPlanStartDate());
        m.put("planFinishDate", p.getPlanFinishDate());
        return m;
    }

    @Override
    public Long apply(AiAgentDraft draft, Map<String, Object> payload, Long userId) {
        Project p = draft.getProjectId() == null ? null : projectMapper.selectById(draft.getProjectId());
        if (p == null) {
            throw new IllegalStateException("项目不存在：" + draft.getProjectId());
        }
        if (DraftPayload.text(payload, "approveNo") != null) {
            p.setApproveNo(DraftPayload.text(payload, "approveNo"));
        }
        if (DraftPayload.text(payload, "budgetAmount") != null) {
            p.setBudgetAmount(DraftPayload.decimalOf(payload, "budgetAmount"));
        }
        if (DraftPayload.text(payload, "approveDate") != null) {
            p.setApproveDate(DraftPayload.dateOf(payload, "approveDate"));
        }
        if (DraftPayload.text(payload, "fundSource") != null) {
            p.setFundSource(DraftPayload.text(payload, "fundSource"));
        }
        if (DraftPayload.text(payload, "planStartDate") != null) {
            p.setPlanStartDate(DraftPayload.dateOf(payload, "planStartDate"));
        }
        if (DraftPayload.text(payload, "planFinishDate") != null) {
            p.setPlanFinishDate(DraftPayload.dateOf(payload, "planFinishDate"));
        }
        projectMapper.updateById(p);
        operationLogService.log("PROJECT", p.getId(), "AI_DRAFT_CONFIRM",
                "AI 草稿落库：修改项目信息（草稿 " + draft.getDraftId() + "）");
        return p.getId();
    }
}
