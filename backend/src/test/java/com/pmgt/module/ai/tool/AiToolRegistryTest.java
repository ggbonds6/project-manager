package com.pmgt.module.ai.tool;

import com.pmgt.module.ai.capability.DefaultAiCapabilityPolicy;
import com.pmgt.module.ai.tool.core.AiTool;
import com.pmgt.module.ai.tool.core.AiToolExecutor;
import com.pmgt.module.ai.tool.core.AiToolKind;
import com.pmgt.module.ai.tool.core.AiToolPolicy;
import com.pmgt.module.ai.tool.core.AiToolRegistry;
import com.pmgt.module.ai.tool.core.ToolContext;
import com.pmgt.module.ai.tool.core.ToolResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工具层骨架的三条底线：名字唯一、白名单生效、权限 fail-closed。
 */
class AiToolRegistryTest {

    /** 最小假工具：只声明名字/类型/表，执行返回固定结果。 */
    private record FakeTool(String name, AiToolKind kind, String[] tables, String action) implements AiTool {
        @Override
        public String description() {
            return "fake";
        }

        @Override
        public String action() {
            return action == null ? name : action;
        }

        @Override
        public ToolResult execute(ToolContext ctx, Map<String, Object> args) {
            return ToolResult.ok(Map.of("ok", true), "fake ok");
        }
    }

    @Test
    void 同名工具启动即失败_否则会出现调A执行B() {
        AiTool a = new FakeTool("dup", AiToolKind.READ, new String[0], null);
        AiTool b = new FakeTool("dup", AiToolKind.READ, new String[0], null);
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new AiToolRegistry(List.of(a, b)));
        assertTrue(e.getMessage().contains("工具名重复"));
    }

    @Test
    void 按Agent白名单过滤_qa只拿到三个只读工具() {
        AiToolRegistry registry = new AiToolRegistry(List.of(
                new FakeTool("get_project", AiToolKind.READ, new String[]{"project"}, null),
                new FakeTool("list_attachments", AiToolKind.READ, new String[]{"attachment"}, null),
                new FakeTool("list_payments", AiToolKind.READ, new String[]{"payment"}, null),
                new FakeTool("draft_payment", AiToolKind.WRITE_DRAFT, new String[]{"payment"}, "payment.create")));

        assertEquals(3, registry.forAgent("qa").size(), "问答 Agent 不应拿到写工具");
        assertTrue(registry.forAgent("qa").stream().noneMatch(t -> t.name().startsWith("draft_")));
    }

    @Test
    void 读工具声明了未授权表则拒绝() {
        AiCapabilityPolicyHolder holder = new AiCapabilityPolicyHolder();
        AiTool bad = new FakeTool("read_secret", AiToolKind.READ, new String[]{"sys_user"}, null);
        ToolResult r = holder.executor(bad).execute("read_secret", ctx(), Map.of());
        assertEquals(false, r.ok());
        assertEquals("DENIED", r.code());
        assertTrue(r.summary().contains("未授权"));
    }

    @Test
    void 未登记的写动作拒绝_登记了但角色不够也拒绝() {
        AiCapabilityPolicyHolder holder = new AiCapabilityPolicyHolder();
        AiTool notRegistered = new FakeTool("draft_whatever", AiToolKind.WRITE_DRAFT, new String[]{"payment"}, "whatever.create");
        assertEquals("DENIED", holder.executor(notRegistered).execute("draft_whatever", ctx(), Map.of()).code());

        AiTool registered = new FakeTool("draft_payment", AiToolKind.WRITE_DRAFT, new String[]{"payment"}, "payment.create");
        ToolContext vendor = new ToolContext(9L, Set.of("VENDOR"), 1L, "c1");
        ToolResult denied = holder.executor(registered).execute("draft_payment", vendor, Map.of());
        assertEquals("DENIED", denied.code());
        assertTrue(denied.summary().contains("角色"));

        ToolContext admin = new ToolContext(1L, Set.of("ADMIN"), 1L, "c1");
        assertEquals(true, holder.executor(registered).execute("draft_payment", admin, Map.of()).ok());
    }

    @Test
    void 未知工具返回NOT_FOUND而不是抛异常() {
        AiCapabilityPolicyHolder holder = new AiCapabilityPolicyHolder();
        ToolResult r = holder.executor(null).execute("no_such_tool", ctx(), Map.of());
        assertEquals("NOT_FOUND", r.code());
    }

    private static ToolContext ctx() {
        return new ToolContext(1L, Set.of("ADMIN"), 1L, "c1");
    }

    /** 组合出 executor（每次按给定工具建一个只含它的注册表）。 */
    private static final class AiCapabilityPolicyHolder {
        private final AiToolPolicy policy = new AiToolPolicy(new DefaultAiCapabilityPolicy());

        AiToolExecutor executor(AiTool tool) {
            AiToolRegistry registry = new AiToolRegistry(tool == null ? List.of() : List.of(tool));
            return new AiToolExecutor(registry, policy);
        }
    }
}
