package com.pmgt.module.ai.draft;

import com.pmgt.module.ai.entity.AiAgentDraft;
import com.pmgt.module.log.service.OperationLogService;
import com.pmgt.module.project.entity.ProjectPhase;
import com.pmgt.module.project.mapper.ProjectPhaseMapper;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 动作 {@code phase.update}：推进阶段（状态/实际起止/说明/完成度）。
 *
 * <p>阶段推进是"项目管理 Agent"最高频的动作之一（"第三期验收通过了，推进一下"），
 * 但它直接改流程状态，所以照样走草稿 + 确认。
 */
@Component
public class PhaseUpdateDraftHandler implements DraftActionHandler {

    private final ProjectPhaseMapper phaseMapper;
    private final OperationLogService operationLogService;

    public PhaseUpdateDraftHandler(ProjectPhaseMapper phaseMapper, OperationLogService operationLogService) {
        this.phaseMapper = phaseMapper;
        this.operationLogService = operationLogService;
    }

    @Override
    public String action() {
        return "phase.update";
    }

    @Override
    public Map<String, Object> before(AiAgentDraft draft, Map<String, Object> payload) {
        Long id = DraftPayload.longOf(payload, "phaseId");
        ProjectPhase p = id == null ? null : phaseMapper.selectById(id);
        if (p == null) {
            return Map.of();
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("phaseName", p.getPhaseName());
        m.put("status", p.getStatus());
        m.put("percent", p.getPercent());
        m.put("actualStartDate", p.getActualStartDate());
        m.put("actualFinishDate", p.getActualFinishDate());
        m.put("note", p.getNote());
        return m;
    }

    @Override
    public Long apply(AiAgentDraft draft, Map<String, Object> payload, Long userId) {
        Long id = DraftPayload.longOf(payload, "phaseId");
        ProjectPhase p = id == null ? null : phaseMapper.selectById(id);
        if (p == null) {
            throw new IllegalStateException("阶段不存在：" + id);
        }
        if (DraftPayload.text(payload, "status") != null) {
            p.setStatus(DraftPayload.text(payload, "status"));
        }
        if (DraftPayload.text(payload, "percent") != null) {
            p.setPercent(DraftPayload.intOf(payload, "percent"));
        }
        if (DraftPayload.text(payload, "actualStartDate") != null) {
            p.setActualStartDate(DraftPayload.dateOf(payload, "actualStartDate"));
        }
        if (DraftPayload.text(payload, "actualFinishDate") != null) {
            p.setActualFinishDate(DraftPayload.dateOf(payload, "actualFinishDate"));
        }
        if (DraftPayload.text(payload, "note") != null) {
            p.setNote(DraftPayload.text(payload, "note"));
        }
        phaseMapper.updateById(p);
        operationLogService.log("PROJECT", p.getProjectId(), "AI_DRAFT_CONFIRM",
                "AI 草稿落库：推进阶段「" + p.getPhaseName() + "」→ " + p.getStatus()
                        + "（草稿 " + draft.getDraftId() + "）");
        return p.getId();
    }
}
