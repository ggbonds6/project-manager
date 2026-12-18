package com.pmgt.module.ai.tool.core;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 原子工具（Agent 与业务系统之间唯一的操作面）。
 *
 * <h2>为什么工具在主系统而不是 AI 服务</h2>
 * 权限、事务、审计都在主系统；AI 服务保持无状态才能多副本。把工具放 AI 侧等于让它直连业务库，
 * 权限会出现第二条路径——这是企业落地最常见的事故源。
 *
 * <h2>实现约定</h2>
 * <ul>
 *   <li>只做**一件事**，参数尽量扁平（模型更容易正确填）；</li>
 *   <li>返回数据要**裁剪**：只给模型做判断需要的字段，不要把整行塞进去；</li>
 *   <li>读工具可以自由调用；写工具**只能产出草稿**，不得直接改业务表；</li>
 *   <li>权限校验由 {@link AiToolPolicy} 统一做，工具内部不要各写一套。</li>
 * </ul>
 */
public interface AiTool {

    /** 工具名（snake_case，与模型看到的函数名一致） */
    String name();

    /** 给模型看的说明：什么时候该用它、用了能得到什么 */
    String description();

    /** 副作用等级 */
    AiToolKind kind();

    /** 涉及的业务表（用于权限判定与审计；只读工具列全，写工具列它要改的表） */
    default String[] tables() {
        return new String[0];
    }

    /**
     * 参数 JSON Schema（OpenAI function calling 的 parameters 形状）。
     *
     * <p>默认无参数；有参数的工具覆盖它。用 Map 而不是注解，是为了能原样透传给模型，
     * 不引入第二套描述语言。
     */
    default Map<String, Object> inputSchema() {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", Map.of());
        return schema;
    }

    /**
     * 写动作键（仅写工具需要，默认与 {@link #name()} 相同）。
     *
     * <p>为什么要分开：工具名是给模型看的（{@code draft_payment}），而动作白名单是业务语义
     * （{@code payment.create}）——同一个动作将来可能被多个工具触发（如批量导入也调它），
     * 用工具名当动作键会把两者绑死。
     */
    default String action() {
        return name();
    }

    /** 执行。**不要在这里抛业务异常**：用 {@link ToolResult#fail} 返回原因。 */
    ToolResult execute(ToolContext ctx, Map<String, Object> args);
}
