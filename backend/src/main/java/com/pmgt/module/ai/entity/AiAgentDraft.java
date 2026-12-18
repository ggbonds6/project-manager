package com.pmgt.module.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Agent 写操作草稿（V24）：模型**只能起草**，人确认后才执行。
 *
 * <p>为什么不直接写：审计场景里"金额被 AI 改错且无人察觉"的代价，远高于多点一次确认；
 * 而且有草稿才能让用户看到 diff（改了什么、依据哪份附件第几页）。
 *
 * <p>状态机：{@code DRAFT → CONFIRMED | REJECTED | EXPIRED}，只前进不回退；
 * 确认动作是**幂等**的（同 draftId 重复确认只生效一次，靠唯一索引 + 状态条件更新）。
 */
@Data
@TableName("ai_agent_draft")
public class AiAgentDraft implements Serializable {

    public static final String DRAFT = "DRAFT";
    public static final String CONFIRMED = "CONFIRMED";
    public static final String REJECTED = "REJECTED";
    public static final String EXPIRED = "EXPIRED";

    @TableId(type = IdType.AUTO)
    private Long id;

    private String draftId;
    private String agentKey;
    private String conversationId;
    private Long projectId;
    /** payment / phase / contract / division —— 与可写动作注册表一致 */
    private String entityType;
    /** 动作白名单里的 key，如 payment.create */
    private String action;
    /** 要写入的字段（JSON）：确认时按它与 before 一起做 diff */
    private String payloadJson;
    /** 依据（附件 id + 页码 + 原文片段），前端 diff 要展示"凭什么这么改" */
    private String evidenceJson;
    private String status;
    private String createUser;
    private LocalDateTime createTime;
    private LocalDateTime confirmTime;
    private String confirmUser;
    /** 确认后写入的业务主键（如 payment.id），便于追溯"这条草稿最后变成了什么" */
    private Long resultId;
    private String remark;
}
