package com.pmgt.module.ai.draft;

import com.pmgt.module.ai.entity.AiAgentDraft;
import com.pmgt.module.log.service.OperationLogService;
import com.pmgt.module.project.entity.Contract;
import com.pmgt.module.project.mapper.ContractMapper;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 动作 {@code contract.update}：修改合同要素（金额/工期/质保/收款等），改前给现值供 diff。 */
@Component
public class ContractUpdateDraftHandler implements DraftActionHandler {

    private final ContractMapper contractMapper;
    private final OperationLogService operationLogService;

    public ContractUpdateDraftHandler(ContractMapper contractMapper, OperationLogService operationLogService) {
        this.contractMapper = contractMapper;
        this.operationLogService = operationLogService;
    }

    @Override
    public String action() {
        return "contract.update";
    }

    @Override
    public Map<String, Object> before(AiAgentDraft draft, Map<String, Object> payload) {
        Long id = DraftPayload.longOf(payload, "contractId");
        Contract c = id == null ? null : contractMapper.selectById(id);
        if (c == null) {
            return Map.of();
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("contractAmount", c.getContractAmount());
        m.put("contractNo", c.getContractNo());
        m.put("vendorName", c.getVendorName());
        m.put("signDate", c.getSignDate());
        m.put("startDate", c.getStartDate());
        m.put("endDate", c.getEndDate());
        m.put("contractStatus", c.getContractStatus());
        return m;
    }

    @Override
    public Long apply(AiAgentDraft draft, Map<String, Object> payload, Long userId) {
        Long id = DraftPayload.longOf(payload, "contractId");
        Contract c = id == null ? null : contractMapper.selectById(id);
        if (c == null) {
            throw new IllegalStateException("合同不存在：" + id);
        }
        if (DraftPayload.text(payload, "contractAmount") != null) {
            c.setContractAmount(DraftPayload.decimalOf(payload, "contractAmount"));
        }
        if (DraftPayload.text(payload, "contractNo") != null) {
            c.setContractNo(DraftPayload.text(payload, "contractNo"));
        }
        if (DraftPayload.text(payload, "vendorName") != null) {
            c.setVendorName(DraftPayload.text(payload, "vendorName"));
        }
        if (DraftPayload.text(payload, "signDate") != null) {
            c.setSignDate(DraftPayload.dateOf(payload, "signDate"));
        }
        if (DraftPayload.text(payload, "startDate") != null) {
            c.setStartDate(DraftPayload.dateOf(payload, "startDate"));
        }
        if (DraftPayload.text(payload, "endDate") != null) {
            c.setEndDate(DraftPayload.dateOf(payload, "endDate"));
        }
        if (DraftPayload.text(payload, "contractStatus") != null) {
            c.setContractStatus(DraftPayload.text(payload, "contractStatus"));
        }
        contractMapper.updateById(c);
        operationLogService.log("CONTRACT", c.getId(), "AI_DRAFT_CONFIRM",
                "AI 草稿落库：修改合同「" + c.getName() + "」（草稿 " + draft.getDraftId() + "）");
        return c.getId();
    }
}
