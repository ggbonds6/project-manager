package com.pmgt.module.ai.capability;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 默认能力边界（V24）：代码常量，可评审、可回归。
 *
 * <p>为什么放代码而不是放库：表/列/动作与业务表的映射属于**代码契约**，
 * 一旦被人改错，错误会静默扩散（与"清洗规则清单回代码"同一取舍）。
 * 将来要动态化，换一个 {@link AiCapabilityPolicy} 实现即可，调用方无感。
 */
@Component
public class DefaultAiCapabilityPolicy implements AiCapabilityPolicy {

    /** 允许 AI 读的表：全部是业务事实表；用户表/权限表永不在列（不做"先给再排除"）。 */
    private static final Set<String> READABLE_TABLES = Set.of(
            "project", "project_contract", "project_phase", "project_division", "project_overview",
            "contract", "payment", "attachment", "dict_item", "operation_log");

    /**
     * 允许 AI 起草的写动作。**注意：这里只表示"可以起草"**，
     * 真正写库必须经过草稿确认（{@code ai_agent_draft}），模型没有直接写权限。
     */
    private static final Map<String, WriteAction> WRITE_ACTIONS = new LinkedHashMap<>();

    static {
        WRITE_ACTIONS.put("payment.create", new WriteAction("payment.create", "payment",
                Set.of("ADMIN", "MANAGER"), true));
        WRITE_ACTIONS.put("payment.update", new WriteAction("payment.update", "payment",
                Set.of("ADMIN", "MANAGER"), true));
        WRITE_ACTIONS.put("phase.update", new WriteAction("phase.update", "phase",
                Set.of("ADMIN", "MANAGER", "VENDOR", "SUPERVISOR"), true));
        WRITE_ACTIONS.put("contract.create", new WriteAction("contract.create", "contract",
                Set.of("ADMIN", "MANAGER"), true));
        WRITE_ACTIONS.put("contract.update", new WriteAction("contract.update", "contract",
                Set.of("ADMIN", "MANAGER"), true));
        WRITE_ACTIONS.put("division.update", new WriteAction("division.update", "division",
                Set.of("ADMIN", "MANAGER"), true));
        WRITE_ACTIONS.put("project.update", new WriteAction("project.update", "project",
                Set.of("ADMIN", "MANAGER"), true));
        WRITE_ACTIONS.put("contract_suggestion.apply", new WriteAction("contract_suggestion.apply",
                "contract", Set.of("ADMIN", "MANAGER"), true));
        WRITE_ACTIONS.put("attachment.link", new WriteAction("attachment.link", "attachment",
                Set.of("ADMIN", "MANAGER"), true));
    }

    /**
     * 敏感列：表 → 列。命中即**脱敏后**再进模型上下文。
     *
     * <p>现在只有两类：账户（保留后四位，够核对、不够盗用）与其他系统的口令列（永远不会给）。
     * 新增敏感列必须在这里显式登记——这是"默认全量"的必要代价，也是唯一需要人审的地方。
     */
    private static final Map<String, Set<String>> SENSITIVE_COLUMNS = Map.of(
            "payment", Set.of("payee_account"),
            "sys_user", Set.of("password"));

    @Override
    public boolean canReadTable(String table) {
        return StringUtils.hasText(table) && READABLE_TABLES.contains(normalize(table));
    }

    @Override
    public WriteAction writeAction(String action) {
        return StringUtils.hasText(action) ? WRITE_ACTIONS.get(normalize(action)) : null;
    }

    @Override
    public boolean isSensitive(String table, String column) {
        if (!StringUtils.hasText(table) || !StringUtils.hasText(column)) {
            return false;
        }
        Set<String> columns = SENSITIVE_COLUMNS.get(normalize(table));
        return columns != null && columns.contains(normalize(column));
    }

    @Override
    public String mask(String table, String column, String value) {
        if (value == null || !isSensitive(table, column)) {
            return value;
        }
        // 账号：保留后四位（审计核对时够用，且无法拼出完整账号）
        if ("payee_account".equals(normalize(column))) {
            String digits = value.trim();
            if (digits.length() <= 4) {
                return "****";
            }
            return "****" + digits.substring(digits.length() - 4);
        }
        return "******";
    }

    private static String normalize(String raw) {
        return raw.trim().toLowerCase(Locale.ROOT);
    }
}
