package com.pmgt.module.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pmgt.module.ai.entity.AiAgentDraft;

/** 写操作草稿（V24）。确认时的并发安全靠"状态条件更新"，不需要额外 SQL。 */
public interface AiAgentDraftMapper extends BaseMapper<AiAgentDraft> {
}
