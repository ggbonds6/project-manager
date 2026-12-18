package com.pmgt.module.ai.tool.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 工具执行入口：查表 → 权限 → 执行 → 结构化结果。
 *
 * <p>为什么要单独一层而不是让 Agent 运行时直接调 tool：权限、审计、异常收敛都必须在**同一个地方**做。
 * 分散到每个工具里，早晚会出现"某个新工具忘了校验"。
 */
@Component
public class AiToolExecutor {

    private static final Logger log = LoggerFactory.getLogger(AiToolExecutor.class);

    private final AiToolRegistry registry;
    private final AiToolPolicy policy;

    public AiToolExecutor(AiToolRegistry registry, AiToolPolicy policy) {
        this.registry = registry;
        this.policy = policy;
    }

    public ToolResult execute(String toolName, ToolContext ctx, Map<String, Object> args) {
        AiTool tool = registry.find(toolName).orElse(null);
        if (tool == null) {
            return ToolResult.fail("NOT_FOUND", "工具不存在：" + toolName);
        }
        try {
            policy.check(ctx, tool);
        } catch (ToolDeniedException e) {
            // 拒绝也要留痕：审计上"谁试图调什么被拒"是安全排查的关键
            log.warn("[ai-tool] 拒绝调用 name={} user={} 原因={}",
                    toolName, ctx == null ? null : ctx.userId(), e.getMessage());
            return ToolResult.fail("DENIED", e.getMessage());
        }
        long started = System.nanoTime();
        try {
            ToolResult result = tool.execute(ctx, args == null ? Map.of() : args);
            log.info("[ai-tool] {} kind={} ok={} {}ms user={}", toolName, tool.kind(),
                    result.ok(), (System.nanoTime() - started) / 1_000_000,
                    ctx == null ? null : ctx.userId());
            return result;
        } catch (Exception e) {
            // 工具内部异常也要变成结构化结果：模型看到"执行失败"比看到堆栈有用
            log.warn("[ai-tool] 执行失败 name={}：{}", toolName, e.toString());
            return ToolResult.fail("ERROR", "工具执行失败：" + e.getMessage());
        }
    }
}
