package com.pmgt.module.ai.tool.core;

import java.util.Map;

/**
 * 工具执行结果。
 *
 * <p><b>失败也要结构化</b>：模型需要知道"是没权限、还是没数据、还是参数错"，
 * 才能给出有意义的回复。所以我们不抛异常给模型看，而是返回 {@code ok=false} + {@code code}。
 *
 * @param ok      是否成功
 * @param code    失败时的机器可读原因（DENIED / NOT_FOUND / BAD_ARGS / NOT_IMPLEMENTED / ERROR）
 * @param data    成功时的结构化数据（会进模型上下文，**必须控制体积**）
 * @param summary 一句话摘要（给人看，也便于日志与模型转述）
 */
public record ToolResult(boolean ok, String code, Map<String, Object> data, String summary) {

    public static ToolResult ok(Map<String, Object> data, String summary) {
        return new ToolResult(true, null, data, summary);
    }

    public static ToolResult fail(String code, String summary) {
        return new ToolResult(false, code, Map.of(), summary);
    }
}
