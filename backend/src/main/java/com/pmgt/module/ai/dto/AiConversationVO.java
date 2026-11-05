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
    /**
     * 项目名（code-1.45）：左栏按项目分组显示用。
     *
     * <p>未限定项目的会话为 {@code null}；项目已被逻辑删除时也为 {@code null}
     * （不显示成"未知项目"——那是伪造事实，前端按「未归属项目」分组）。
     */
    private String projectName;
}
