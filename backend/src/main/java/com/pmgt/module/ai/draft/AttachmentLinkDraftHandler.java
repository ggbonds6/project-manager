package com.pmgt.module.ai.draft;

import com.pmgt.module.ai.entity.AiAgentDraft;
import com.pmgt.module.attach.entity.Attachment;
import com.pmgt.module.attach.mapper.AttachmentMapper;
import com.pmgt.module.log.service.OperationLogService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 动作 {@code attachment.link}：把附件改挂到某个阶段/合同/付款。
 *
 * <p>典型场景：材料先传到项目上，之后才确定归属——重新上传一份是浪费，
 * 改归属才是对的动作。**不动 AI 索引**：docId 里带的是 attachmentId，改归属不影响检索。
 */
@Component
public class AttachmentLinkDraftHandler implements DraftActionHandler {

    private final AttachmentMapper attachmentMapper;
    private final OperationLogService operationLogService;

    public AttachmentLinkDraftHandler(AttachmentMapper attachmentMapper, OperationLogService operationLogService) {
        this.attachmentMapper = attachmentMapper;
        this.operationLogService = operationLogService;
    }

    @Override
    public String action() {
        return "attachment.link";
    }

    @Override
    public Map<String, Object> before(AiAgentDraft draft, Map<String, Object> payload) {
        Long id = DraftPayload.longOf(payload, "attachmentId");
        Attachment a = id == null ? null : attachmentMapper.selectById(id);
        if (a == null) {
            return Map.of();
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("bizType", a.getBizType());
        m.put("bizId", a.getBizId());
        return m;
    }

    @Override
    public Long apply(AiAgentDraft draft, Map<String, Object> payload, Long userId) {
        Long id = DraftPayload.longOf(payload, "attachmentId");
        Attachment a = id == null ? null : attachmentMapper.selectById(id);
        if (a == null) {
            throw new IllegalStateException("附件不存在：" + id);
        }
        String bizType = DraftPayload.text(payload, "bizType");
        Long bizId = DraftPayload.longOf(payload, "bizId");
        if (bizType == null || bizId == null) {
            throw new IllegalStateException("缺少目标归属（bizType / bizId）");
        }
        a.setBizType(bizType);
        a.setBizId(bizId);
        attachmentMapper.updateById(a);
        operationLogService.log("PROJECT", a.getProjectId(), "AI_DRAFT_CONFIRM",
                "AI 草稿落库：附件「" + a.getFileName() + "」改挂到 " + bizType + "#" + bizId
                        + "（草稿 " + draft.getDraftId() + "）");
        return a.getId();
    }
}
