package com.pmgt.module.ai.tool.core;

/**
 * 工具的副作用等级（决定"能不能给模型自主调用"）。
 *
 * <p>这个划分比"读/写"更细一档：{@link #WRITE_DRAFT} 与 {@link #ACTION} 都不直接改业务表，
 * 但后者会触发**系统行为**（如重新解析），失败代价不同，权限与确认策略也不同。
 */
public enum AiToolKind {

    /** 只读：查库/检索/读文档，无副作用，可自由调用 */
    READ,

    /** 写草稿：只写 ai_agent_draft，不碰业务表；必须人工确认后才生效 */
    WRITE_DRAFT,

    /** 动作：触发系统行为（重解析、重跑索引），虽不改业务数据但会消耗资源 */
    ACTION
}
