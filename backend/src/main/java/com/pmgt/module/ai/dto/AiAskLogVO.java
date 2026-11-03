package com.pmgt.module.ai.dto;

import com.pmgt.module.ai.entity.AiAskLog;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 问答历史条目（V17）：历史回看列表与详情共用。
 *
 * <p>{@code answer} 在 V17 之前的存量行为 {@code null}（只有摘要）——
 * 前端按「无全文，仅显示摘要」兜底。
 */
@Data
public class AiAskLogVO {

    private Long id;
    private String question;
    private String answer;
    private String answerDigest;
    private Long projectId;
    private String attachmentIds;
    private Integer citedCount;
    private Long elapsedMs;
    private Integer degraded;
    private String notice;
    private LocalDateTime createTime;

    public static AiAskLogVO from(AiAskLog log) {
        AiAskLogVO vo = new AiAskLogVO();
        vo.setId(log.getId());
        vo.setQuestion(log.getQuestion());
        vo.setAnswer(log.getAnswer());
        vo.setAnswerDigest(log.getAnswerDigest());
        vo.setProjectId(log.getProjectId());
        vo.setAttachmentIds(log.getAttachmentIds());
        vo.setCitedCount(log.getCitedCount());
        vo.setElapsedMs(log.getElapsedMs());
        vo.setDegraded(log.getDegraded());
        vo.setNotice(log.getNotice());
        vo.setCreateTime(log.getCreateTime());
        return vo;
    }
}
