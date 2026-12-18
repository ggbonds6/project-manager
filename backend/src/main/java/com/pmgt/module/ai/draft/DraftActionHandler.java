package com.pmgt.module.ai.draft;

import com.pmgt.module.ai.entity.AiAgentDraft;

import java.util.Map;

/**
 * 草稿动作执行器：把"确认后的草稿"落成业务数据。
 *
 * <p><b>为什么按动作注册而不是一个大 switch</b>：每个动作的落库逻辑、依赖的 Service、要写的审计都不同；
 * 用注册表 + 接口，新增动作只需加一个类，不必改草稿服务。也让单测可以只测一个动作。
 *
 * <p><b>约定</b>：`apply` 必须**幂等**（同一草稿被重复调用不应产生两条数据），
 * 但真正的幂等由草稿状态机保证（DRAFT→CONFIRMED 条件更新），这里只需保证"不重复插入"。
 */
public interface DraftActionHandler {

    /** 动作键，与 `AiCapabilityPolicy` 的动作白名单一致（如 {@code payment.create}） */
    String action();

    /**
     * 变更前的当前值（用于前端 diff）。
     *
     * <p>新增类动作为空 Map；修改类动作返回"要改的那几列的现值"。
     */
    Map<String, Object> before(AiAgentDraft draft, Map<String, Object> payload);

    /**
     * 执行写入。
     *
     * @return 业务主键（如 payment.id），写回草稿的 result_id，便于追溯"这条草稿变成了什么"
     */
    Long apply(AiAgentDraft draft, Map<String, Object> payload, Long userId);
}
