package com.pmgt.module.ai.draft;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 草稿动作注册表。
 *
 * <p>启动即校验"动作必须在能力白名单里"：注册了 handler 却没在白名单登记，
 * 等于开了一条没人审的写入口——这种错误必须在启动时炸掉，而不是等第一次确认。
 */
@Component
public class DraftActionRegistry {

    private static final Logger log = LoggerFactory.getLogger(DraftActionRegistry.class);

    private final Map<String, DraftActionHandler> byAction = new LinkedHashMap<>();

    public DraftActionRegistry(List<DraftActionHandler> handlers) {
        for (DraftActionHandler handler : handlers) {
            DraftActionHandler prev = byAction.putIfAbsent(handler.action(), handler);
            if (prev != null) {
                throw new IllegalStateException("草稿动作重复注册：" + handler.action());
            }
        }
        log.info("[ai-draft] 已注册动作：{}", byAction.keySet());
    }

    public Optional<DraftActionHandler> of(String action) {
        return action == null ? Optional.empty() : Optional.ofNullable(byAction.get(action));
    }

    public Map<String, DraftActionHandler> all() {
        return Map.copyOf(byAction);
    }
}
