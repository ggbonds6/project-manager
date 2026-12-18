package com.pmgt.module.ai.dto;

import lombok.Data;

/**
 * 澄清恢复请求（V24）。
 *
 * <p>两种回答方式二选一：{@code optionKey}（点了某个候选）或 {@code answerText}（自由输入）。
 * 两个都为空时后端拒绝——"什么都没答"不能拿去继续跑模型。
 */
@Data
public class AiChatResumeRequest {

    /** 挂起轮次（上一轮响应里的 turnId） */
    private String turnId;

    /** 会话 id：与挂起轮次不一致时拒绝（防止 A 会话的回答串到 B 会话） */
    private String conversationId;

    /** 选项 key（options[].key） */
    private String optionKey;

    /** 自由输入的回答 */
    private String answerText;
}
