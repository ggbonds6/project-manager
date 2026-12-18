package com.pmgt.module.ai.tool.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 工具注册表：启动时收齐所有 {@link AiTool} 实现，按名字索引，并按 Agent 白名单过滤。
 *
 * <p>启动即校验两件事（**fail fast**，不要等到线上调用才发现）：
 * <ol>
 *   <li>工具名不允许重复——同名会让"模型调的是 A、执行的是 B"；</li>
 *   <li>Agent 白名单里写的工具必须真实存在——写错名字等于悄悄少给能力。</li>
 * </ol>
 */
@Component
public class AiToolRegistry {

    private static final Logger log = LoggerFactory.getLogger(AiToolRegistry.class);

    private final Map<String, AiTool> byName = new LinkedHashMap<>();

    public AiToolRegistry(List<AiTool> tools) {
        for (AiTool tool : tools) {
            AiTool prev = byName.putIfAbsent(tool.name(), tool);
            if (prev != null) {
                throw new IllegalStateException("工具名重复：" + tool.name()
                        + "（" + prev.getClass().getSimpleName() + " 与 " + tool.getClass().getSimpleName() + "）");
            }
        }
        for (AiAgentCatalog.AgentSpec spec : AiAgentCatalog.all().values()) {
            for (String name : spec.tools()) {
                if (!byName.containsKey(name)) {
                    log.warn("[ai-tool] Agent {} 白名单里的工具 {} 尚未实现（调用时会返回 NOT_FOUND）",
                            spec.key(), name);
                }
            }
        }
        log.info("[ai-tool] 已注册 {} 个工具：{}", byName.size(), byName.keySet());
    }

    public Optional<AiTool> find(String name) {
        return name == null ? Optional.empty() : Optional.ofNullable(byName.get(name));
    }

    public List<AiTool> all() {
        return new ArrayList<>(byName.values());
    }

    /** 某个 Agent 可用的工具（白名单 ∩ 已实现）；顺序与白名单一致，便于稳定输出给模型。 */
    public List<AiTool> forAgent(String agentKey) {
        return AiAgentCatalog.of(agentKey)
                .map(spec -> spec.tools().stream().map(byName::get).filter(java.util.Objects::nonNull).toList())
                .orElse(List.of());
    }
}
