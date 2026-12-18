package com.pmgt.module.ai.draft;

import com.pmgt.module.ai.entity.AiAgentDraft;
import com.pmgt.module.log.service.OperationLogService;
import com.pmgt.module.project.entity.Contract;
import com.pmgt.module.project.mapper.ContractMapper;
import com.pmgt.module.project.service.ContractLinkService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 动作 {@code contract.create}：新建合同并关联项目。
 *
 * <p>关联关系走 {@link ContractLinkService}（项目↔合同是多对多，只能由它维护），
 * 不直接写 project.contract_id —— 那个字段只是"主合同指针"。
 */
@Component
public class ContractCreateDraftHandler implements DraftActionHandler {

    private final ContractMapper contractMapper;
    private final ContractLinkService contractLinkService;
    private final OperationLogService operationLogService;

    public ContractCreateDraftHandler(ContractMapper contractMapper, ContractLinkService contractLinkService,
                                      OperationLogService operationLogService) {
        this.contractMapper = contractMapper;
        this.contractLinkService = contractLinkService;
        this.operationLogService = operationLogService;
    }

    @Override
    public String action() {
        return "contract.create";
    }

    @Override
    public Map<String, Object> before(AiAgentDraft draft, Map<String, Object> payload) {
        return Map.of(); // 新增类：全部字段都是「新增」
    }

    @Override
    public Long apply(AiAgentDraft draft, Map<String, Object> payload, Long userId) {
        Contract c = new Contract();
        c.setName(DraftPayload.text(payload, "name"));
        if (c.getName() == null) {
            throw new IllegalStateException("合同名称不能为空");
        }
        c.setContractNo(DraftPayload.text(payload, "contractNo"));
        c.setContractType(DraftPayload.text(payload, "contractType"));
        c.setPartyA(DraftPayload.text(payload, "partyA"));
        c.setVendorName(DraftPayload.text(payload, "vendorName"));
        c.setContractAmount(DraftPayload.decimalOf(payload, "contractAmount"));
        c.setBidAmount(DraftPayload.decimalOf(payload, "bidAmount"));
        c.setSignDate(DraftPayload.dateOf(payload, "signDate"));
        c.setEffectiveDate(DraftPayload.dateOf(payload, "effectiveDate"));
        c.setStartDate(DraftPayload.dateOf(payload, "startDate"));
        c.setEndDate(DraftPayload.dateOf(payload, "endDate"));
        c.setContractStatus(DraftPayload.text(payload, "contractStatus"));
        c.setRemark(DraftPayload.text(payload, "remark"));
        contractMapper.insert(c);
        if (draft.getProjectId() != null) {
            contractLinkService.replaceContractProjects(c.getId(), List.of(draft.getProjectId()));
        }
        operationLogService.log("CONTRACT", c.getId(), "AI_DRAFT_CONFIRM",
                "AI 草稿落库：新建合同「" + c.getName() + "」（草稿 " + draft.getDraftId() + "）");
        return c.getId();
    }
}
