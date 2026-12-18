package com.pmgt.module.project.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pmgt.module.project.entity.ContractExtractSuggestion;

/**
 * 合同要素抽取建议（V22）。
 *
 * <p>没有自定义 SQL：查询永远是"按合同 + 状态"，用 {@code LambdaQueryWrapper} 表达足够，
 * 加自定义方法只会让"谁是唯一查询口径"变模糊。
 */
public interface ContractExtractSuggestionMapper extends BaseMapper<ContractExtractSuggestion> {
}
