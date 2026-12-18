package com.pmgt.module.ai.capability;

/**
 * AI 能力边界策略（V24）。
 *
 * <p>为什么抽成接口而不是一堆 static 常量：能力边界将来会变（接新表、开新动作、按租户定制），
 * 甚至可能从数据库/配置中心下发。**先定协议、再定实现**，以后换实现时调用方一行不用改。
 *
 * <p>三层语义（与用户确认过的模型一致）：
 * <ol>
 *   <li><b>表级白名单</b>：只有登记过的表可读——默认拒绝，新表不会自动泄漏；</li>
 *   <li><b>列级默认全量 + 敏感列清单</b>：表进来了就默认能读全部列（避免"读不到数据"），
 *       敏感列单独屏蔽或脱敏；</li>
 *   <li><b>动作级白名单</b>：写操作只允许登记过的动作，且一律"先草稿、人确认"。</li>
 * </ol>
 */
public interface AiCapabilityPolicy {

    /** 该表是否允许 AI 读取（未登记 = 不允许）。 */
    boolean canReadTable(String table);

    /**
     * 该写动作是否允许（未登记 = 不允许）。
     *
     * @return 动作规格；不允许时返回 {@code null}
     */
    WriteAction writeAction(String action);

    /** 某列是否敏感（敏感列不直接进模型上下文，按 {@link #mask} 脱敏）。 */
    boolean isSensitive(String table, String column);

    /** 脱敏：账号类保留后四位，其余整列掩码。value 为 null 时返回 null。 */
    String mask(String table, String column, String value);

    /**
     * 写动作规格。
     *
     * @param key            动作键（如 {@code payment.create}），与草稿表的 action 对齐
     * @param entityType     落到哪个实体（payment / phase / contract / division）
     * @param requiredRoles  允许执行的角色（沿用系统既有角色口径）
     * @param requiresConfirm 是否必须人工确认（金额/日期类一律 true；文本类可放宽，本轮全 true）
     */
    record WriteAction(String key, String entityType, java.util.Set<String> requiredRoles,
                       boolean requiresConfirm) {
    }
}
