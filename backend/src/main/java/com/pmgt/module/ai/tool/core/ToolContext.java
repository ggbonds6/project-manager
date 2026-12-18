package com.pmgt.module.ai.tool.core;

import java.util.Set;

/**
 * 一次工具调用的上下文：**谁、在哪个项目、哪次会话**。
 *
 * <p>为什么必须显式传而不是从 ThreadLocal 取：工具会被 Agent 运行时在异步线程里调用，
 * 依赖 ThreadLocal 容易拿到 null 或上一个请求的用户（权限判断直接失效）。
 *
 * @param userId         操作人
 * @param roles          角色集合（ADMIN / MANAGER / VENDOR / SUPERVISOR）
 * @param projectId      当前项目（可为空 = 未限定，工具需自行拒绝越权查询）
 * @param conversationId 会话 id（草稿/审计关联用）
 */
public record ToolContext(Long userId, Set<String> roles, Long projectId, String conversationId) {

    public ToolContext {
        roles = roles == null ? Set.of() : Set.copyOf(roles);
    }

    public boolean hasRole(String role) {
        return roles.contains(role);
    }
}
