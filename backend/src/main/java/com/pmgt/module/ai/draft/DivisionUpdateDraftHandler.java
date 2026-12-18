package com.pmgt.module.ai.draft;

import com.pmgt.module.ai.entity.AiAgentDraft;
import com.pmgt.module.log.service.OperationLogService;
import com.pmgt.module.project.entity.ProjectDivision;
import com.pmgt.module.project.mapper.ProjectDivisionMapper;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 动作 {@code division.update}：更新分工进度/状态/备注。 */
@Component
public class DivisionUpdateDraftHandler implements DraftActionHandler {

    private final ProjectDivisionMapper divisionMapper;
    private final OperationLogService operationLogService;

    public DivisionUpdateDraftHandler(ProjectDivisionMapper divisionMapper,
                                      OperationLogService operationLogService) {
        this.divisionMapper = divisionMapper;
        this.operationLogService = operationLogService;
    }

    @Override
    public String action() {
        return "division.update";
    }

    @Override
    public Map<String, Object> before(AiAgentDraft draft, Map<String, Object> payload) {
        Long id = DraftPayload.longOf(payload, "divisionId");
        ProjectDivision d = id == null ? null : divisionMapper.selectById(id);
        if (d == null) {
            return Map.of();
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("progress", d.getProgress());
        m.put("status", d.getStatus());
        m.put("remark", d.getRemark());
        return m;
    }

    @Override
    public Long apply(AiAgentDraft draft, Map<String, Object> payload, Long userId) {
        Long id = DraftPayload.longOf(payload, "divisionId");
        ProjectDivision d = id == null ? null : divisionMapper.selectById(id);
        if (d == null) {
            throw new IllegalStateException("分工记录不存在：" + id);
        }
        if (DraftPayload.text(payload, "progress") != null) {
            d.setProgress(DraftPayload.intOf(payload, "progress"));
        }
        if (DraftPayload.text(payload, "status") != null) {
            d.setStatus(DraftPayload.text(payload, "status"));
        }
        if (DraftPayload.text(payload, "remark") != null) {
            d.setRemark(DraftPayload.text(payload, "remark"));
        }
        divisionMapper.updateById(d);
        operationLogService.log("PROJECT", d.getProjectId(), "AI_DRAFT_CONFIRM",
                "AI 草稿落库：更新分工「" + d.getName() + "」进度 " + d.getProgress()
                        + "%（草稿 " + draft.getDraftId() + "）");
        return d.getId();
    }
}
