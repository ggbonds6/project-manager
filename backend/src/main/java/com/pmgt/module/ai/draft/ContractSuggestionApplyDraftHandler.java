package com.pmgt.module.ai.draft;

import com.pmgt.module.ai.entity.AiAgentDraft;
import com.pmgt.module.project.service.ContractExtractService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 动作 {@code contract_suggestion.apply}：采纳合同抽取建议。
 *
 * <p>不自己写合同字段，而是复用 {@link ContractExtractService#apply}——
 * 那里已有白名单字段映射与"只写非空"的规则，重写一遍必然出现两套口径。
 */
@Component
public class ContractSuggestionApplyDraftHandler implements DraftActionHandler {

    private final ContractExtractService contractExtractService;

    public ContractSuggestionApplyDraftHandler(ContractExtractService contractExtractService) {
        this.contractExtractService = contractExtractService;
    }

    @Override
    public String action() {
        return "contract_suggestion.apply";
    }

    @Override
    public Map<String, Object> before(AiAgentDraft draft, Map<String, Object> payload) {
        // 建议采纳的"现值"由抽取服务在应用时比对，这里不重复算
        return Map.of();
    }

    @Override
    public Long apply(AiAgentDraft draft, Map<String, Object> payload, Long userId) {
        Long contractId = DraftPayload.longOf(payload, "contractId");
        Long suggestionId = DraftPayload.longOf(payload, "suggestionId");
        if (contractId == null || suggestionId == null) {
            throw new IllegalStateException("缺少 contractId 或 suggestionId");
        }
        List<String> keys = new ArrayList<>();
        if (payload.get("keys") instanceof List<?> list) {
            for (Object o : list) {
                if (o != null) {
                    keys.add(String.valueOf(o));
                }
            }
        }
        int applied = contractExtractService.apply(contractId, suggestionId, keys);
        if (applied <= 0) {
            throw new IllegalStateException("没有字段被采纳（可能已处理或字段未变化）");
        }
        return contractId;
    }
}
