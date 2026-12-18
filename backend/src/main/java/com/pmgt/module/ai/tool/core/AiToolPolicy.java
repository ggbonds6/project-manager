package com.pmgt.module.ai.tool.core;

import com.pmgt.module.ai.capability.AiCapabilityPolicy;
import org.springframework.stereotype.Component;

/**
 * 工具级权限闸门：**所有**读/写判定都走这里，工具内部不许各写一套。
 *
 * <p>判定顺序（fail-closed）：
 * <ol>
 *   <li>读工具：它声明的每张表都必须在可读白名单里；</li>
 *   <li>写工具：动作必须在动作白名单里，且当前用户角色满足要求；</li>
 *   <li>未声明表的工具视为"不涉及业务表"（如只调 AI 服务），直接放行。</li>
 * </ol>
 */
@Component
public class AiToolPolicy {

    private final AiCapabilityPolicy capability;

    public AiToolPolicy(AiCapabilityPolicy capability) {
        this.capability = capability;
    }

    /**
     * @throws ToolDeniedException 拒绝时抛出，由注册表统一转成 {@code ToolResult.fail("DENIED", ...)}
     */
    public void check(ToolContext ctx, AiTool tool) {
        if (tool.kind() == AiToolKind.READ) {
            for (String table : tool.tables()) {
                if (!capability.canReadTable(table)) {
                    throw new ToolDeniedException("工具 " + tool.name() + " 需要读取未授权的表：" + table);
                }
            }
            return;
        }
        // 写草稿 / 动作：动作必须登记，且角色匹配
        AiCapabilityPolicy.WriteAction action = capability.writeAction(tool.action());
        if (action == null) {
            throw new ToolDeniedException("动作未登记，禁止调用：" + tool.action() + "（工具 " + tool.name() + "）");
        }
        boolean roleOk = ctx != null && action.requiredRoles().stream().anyMatch(ctx.roles()::contains);
        if (!roleOk) {
            throw new ToolDeniedException("当前角色无权执行：" + tool.action()
                    + "（需要 " + String.join("/", action.requiredRoles()) + "）");
        }
    }
}
