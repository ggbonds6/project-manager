package com.pmgt.module.ai.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pmgt.module.ai.entity.AiAskLog;
import lombok.Data;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 问答历史条目（V17 全文 / V21 结构化明细）：历史回看列表与详情共用。
 *
 * <p>{@code answer} 在 V17 之前的存量行为 {@code null}（只有摘要）——
 * 前端按「无全文，仅显示摘要」兜底。
 *
 * <p>三个明细列表（{@code citations} / {@code toolTrace} / {@code systemData}）在 V21 之前的
 * 存量行为 {@code null}，含义是「这一轮没有留存结构化明细」。**不要**把 null 统一成空列表：
 * 「当时没有引用」与「当时没存下来」是两种不同的事实，历史回看的可信度就靠这个区分。
 * 相反，payload 存在但确实没有引用时，给的是**空列表**。
 */
@Data
public class AiAskLogVO {

    private static final Logger LOG = LoggerFactory.getLogger(AiAskLogVO.class);
    private static final ObjectMapper JSON = new ObjectMapper();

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

    /**
     * 所属会话（V20）：留痕页据此「跳到该轮所在的对话线程」。
     * V20 之前的存量行为 null（不属于任何会话，只能单独看）。
     */
    private String conversationId;

    /** 引用明细（V21）：可点击跳原文第 N 页的那一份。null = 未留存。 */
    private List<AiCitationVO> citations;
    /** 工具调用轨迹（V21）：模型查了什么、命中几条。null = 未留存。 */
    private List<AiToolTraceVO> toolTrace;
    /** 来自系统数据的条目（V21）：与附件引用互证。null = 未留存。 */
    private List<AiSystemDataVO> systemData;

    /**
     * 作用域 doc_id 完整值（V26，CLOB）——审计事实源。
     * 优先读它；存量数据为 null 时回退到 doc_ids 列（V26 前该列即全量）。
     */
    private String docIdsFull;
    /** 作用域附件 id 完整值（V26，CLOB）；存量数据为 null 时回退到 attachmentIds 列。 */
    private String attachmentIdsFull;

    public static AiAskLogVO from(AiAskLog log) {
        AiAskLogVO vo = new AiAskLogVO();
        vo.setId(log.getId());
        vo.setQuestion(log.getQuestion());
        vo.setAnswer(log.getAnswer());
        vo.setAnswerDigest(log.getAnswerDigest());
        vo.setProjectId(log.getProjectId());
        vo.setAttachmentIds(log.getAttachmentIds());
        // V26：完整值优先；存量行 full 列为 null 时回退旧列（那时旧列未截断、即全量）。
        vo.setDocIdsFull(log.getDocIdsFull() != null ? log.getDocIdsFull() : log.getDocIds());
        vo.setAttachmentIdsFull(log.getAttachmentIdsFull() != null
                ? log.getAttachmentIdsFull() : log.getAttachmentIds());
        vo.setCitedCount(log.getCitedCount());
        vo.setElapsedMs(log.getElapsedMs());
        vo.setDegraded(log.getDegraded());
        vo.setNotice(log.getNotice());
        vo.setCreateTime(log.getCreateTime());
        vo.setConversationId(log.getConversationId());
        applyPayload(vo, log.getAnswerPayload());
        return vo;
    }

    /**
     * 把 V21 的明细快照填进 VO。
     *
     * <p>解析失败只记 WARN、三列保持 null：一条坏数据不该让整页历史 500，
     * 也不该被判成"这一轮没有引用"。
     */
    private static void applyPayload(AiAskLogVO vo, String payload) {
        if (payload == null || payload.isBlank()) {
            return;
        }
        try {
            JsonNode root = JSON.readTree(payload);
            vo.setCitations(readList(root, "citations", AiCitationVO.class));
            vo.setToolTrace(readList(root, "toolTrace", AiToolTraceVO.class));
            vo.setSystemData(readList(root, "systemData", AiSystemDataVO.class));
        } catch (Exception e) {
            LOG.warn("问答留痕明细解析失败（id={}）：{}", vo.getId(), e.toString());
        }
    }

    private static <T> List<T> readList(JsonNode root, String field, Class<T> type) {
        JsonNode node = root.get(field);
        if (node == null || !node.isArray()) {
            return List.of();
        }
        return JSON.convertValue(node, JSON.getTypeFactory().constructCollectionType(List.class, type));
    }
}
