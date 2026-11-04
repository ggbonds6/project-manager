package com.pmgt.module.ai.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 会话条目（V20）：会话列表的一行。
 *
 * <p>{@code title} 取该会话<b>第一轮</b>的提问（截断由前端负责渲染）；
 * {@code turns} 是会话内的问答轮数；{@code lastTime} 是最近一轮的提问时间（列表排序依据）。
 */
@Data
public class AiConversationVO {

    private String conversationId;
    /** 会话轮数（ai_ask_log 里该会话的记录条数）。 */
    private Integer turns;
    /** 最近一轮提问时间。 */
    private LocalDateTime lastTime;
    /** 首问原文（会话标题）。 */
    private String question;
    /** 首轮提问时的项目作用域（未限定为空）。 */
    private Long projectId;
}
