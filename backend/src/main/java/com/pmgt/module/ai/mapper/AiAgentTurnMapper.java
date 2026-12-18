package com.pmgt.module.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pmgt.module.ai.entity.AiAgentTurn;

/**
 * 挂起轮次（V24）。
 *
 * <p>没有自定义 SQL：查询永远是"按 turn_id 取一条"或"按会话取未完成"，wrapper 足够；
 * 加自定义方法只会让"谁是唯一查询口径"变模糊。
 */
public interface AiAgentTurnMapper extends BaseMapper<AiAgentTurn> {
}
