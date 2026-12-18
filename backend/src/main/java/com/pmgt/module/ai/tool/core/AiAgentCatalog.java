package com.pmgt.module.ai.tool.core;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Agent 注册表（V24 的"多 Agent"落地）。
 *
 * <p>每个 Agent = 一份**工具白名单** + 写策略 + 提示词版本。新增 Agent 只加一条配置，
 * 不改运行时——这是"后续还会有更多 Agent"能成立的前提。
 *
 * <p>为什么用具名工具清单而不是"全部工具减黑名单"：Agent 的能力边界应该是**显式枚举**的，
 * 新加一个工具时默认没有人能用它，需要人主动放进某个 Agent，避免能力扩散。
 */
public final class AiAgentCatalog {

    /**
     * @param key          agent 标识（与 ai_agent_turn.agent_key / ai_ask_log.agent_key 对齐）
     * @param name         展示名
     * @param tools        工具白名单
     * @param draftOnly    true = 只能产出草稿，不能执行写操作
     */
    public record AgentSpec(String key, String name, Set<String> tools, boolean draftOnly) {
    }

    private static final Map<String, AgentSpec> ALL = new LinkedHashMap<>();

    static {
        // 问答 Agent：只读。它的价值是"找到并解释"，任何写操作都不该由它发起
        ALL.put("qa", new AgentSpec("qa", "智能问答",
                Set.of("get_project", "list_attachments", "list_payments"), true));

        // 项目管理 Agent：读 + 起草（写操作必须人工确认，draftOnly 恒为 true 直到 P2 放开）
        Set<String> pm = new LinkedHashSet<>();
        pm.addAll(ALL.get("qa").tools());
        pm.addAll(Set.of(
                "list_projects", "list_contracts", "get_contract", "list_phases", "list_divisions",
                "search_docs", "read_doc_pages", "extract_fields",
                "draft_payment", "draft_payment_update", "draft_phase_update",
                "draft_contract_create", "draft_contract_update", "draft_division_update",
                "draft_project_update"));
        ALL.put("pm", new AgentSpec("pm", "项目管理", Set.copyOf(pm), true));
    }

    private AiAgentCatalog() {
    }

    public static Optional<AgentSpec> of(String agentKey) {
        return agentKey == null ? Optional.empty() : Optional.ofNullable(ALL.get(agentKey));
    }

    public static Map<String, AgentSpec> all() {
        return Map.copyOf(ALL);
    }
}
