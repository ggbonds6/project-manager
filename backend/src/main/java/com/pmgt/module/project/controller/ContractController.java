package com.pmgt.module.project.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pmgt.common.api.R;
import com.pmgt.common.exception.BizException;
import com.pmgt.common.security.RequireRole;
import com.pmgt.common.security.Role;
import com.pmgt.module.log.service.OperationLogService;
import com.pmgt.module.project.dto.ContractSaveRequest;
import com.pmgt.module.project.entity.Contract;
import com.pmgt.module.project.entity.Project;
import com.pmgt.module.project.mapper.ContractMapper;
import com.pmgt.module.project.mapper.ProjectMapper;
import com.pmgt.module.project.entity.ContractExtractSuggestion;
import com.pmgt.module.project.service.ContractExtractService;
import com.pmgt.module.project.service.ContractLinkService;
import com.pmgt.module.project.service.ProjectScopeService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 合同管理（金额按合同由管理员录入）。
 *
 * <p>关联模型（V12 起）：一个（子）项目可签**多份合同**（施工主合同 / 监理服务 /
 * 第三方测评 / 预算编制 / 方案评估…），由 {@code project_contract} 关联表承载；
 * 一份合同仍只挂一个（子）项目（子项目独立签订，同一供应商也分开登记）。
 * {@code project.contract_id} 由 {@link ContractLinkService} 自动维护为「主合同」指针。</p>
 */
@RestController
@RequestMapping("/api")
public class ContractController {

    private final ContractMapper contractMapper;
    private final ProjectMapper projectMapper;
    private final ContractLinkService contractLinkService;
    private final OperationLogService operationLogService;
    private final ProjectScopeService projectScopeService;
    private final ContractExtractService contractExtractService;

    public ContractController(ContractMapper contractMapper, ProjectMapper projectMapper,
                              ContractLinkService contractLinkService,
                              OperationLogService operationLogService,
                              ProjectScopeService projectScopeService,
                              ContractExtractService contractExtractService) {
        this.contractMapper = contractMapper;
        this.projectMapper = projectMapper;
        this.contractLinkService = contractLinkService;
        this.operationLogService = operationLogService;
        this.projectScopeService = projectScopeService;
        this.contractExtractService = contractExtractService;
    }

    /**
     * 某项目**自身**登记的合同（不含父项目）。
     *
     * <p>2026-11-06 用户明确：**子项目不应展示父项目的合同**。原先这里走
     * {@code visibleContractIds}（自身 + 各级父项目），导致子项目页面的「合同管理」里
     * 出现总项目的施工合同，点开还能看它的付款与附件——看起来像子项目自己的数据。
     *
     * <p>业务规则本来就是「一份合同只挂一个项目」（见 {@code ContractLinkService} 注释），
     * 所以"共享"只发生在数据没挂对时；这里按自身关联取，父项目合同只出现在父项目页。
     * 注意：AI 作用域（{@code AiScopeResolver}）仍保留向上可见，那是"查资料"的语义，与本页展示不同。
     */
    @GetMapping("/projects/{projectId}/contracts")
    public R<List<Contract>> listByProject(@PathVariable Long projectId) {
        projectScopeService.assertCanRead(projectId);
        Project cur = projectMapper.selectById(projectId);
        if (cur == null) {
            throw new BizException(404, "项目不存在");
        }
        List<Long> contractIds = contractLinkService.contractIdsOfProject(projectId);
        if (contractIds.isEmpty()) {
            return R.ok(List.of());
        }
        // 主合同（MAIN）排最前，其余按 id——列表默认第一条即主合同
        List<Contract> list = contractMapper.selectList(new LambdaQueryWrapper<Contract>()
                .in(Contract::getId, contractIds));
        list.sort(java.util.Comparator
                .comparing((Contract c) -> "MAIN".equals(c.getContractType()) ? 0 : 1)
                .thenComparing(Contract::getId));
        return R.ok(list);
    }

    @GetMapping("/contracts/{id}")
    public R<Contract> get(@PathVariable Long id) {
        Contract c = contractMapper.selectById(id);
        if (c == null) {
            throw new BizException(404, "合同不存在");
        }
        // 项目级数据权限：合同必须覆盖至少一个可见项目才可读
        if (!projectScopeService.anyVisible(contractLinkService.projectIdsOfContract(id))) {
            throw new BizException(403, "无权访问该合同（未分配到所属项目）");
        }
        return R.ok(c);
    }

    /** 该合同覆盖的(子)项目（用于编辑回显/展示覆盖范围） */
    @GetMapping("/contracts/{id}/projects")
    public R<List<Map<String, Object>>> coveredProjects(@PathVariable Long id) {
        if (contractMapper.selectById(id) == null) {
            throw new BizException(404, "合同不存在");
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Long pid : contractLinkService.projectIdsOfContract(id)) {
            Project p = projectMapper.selectById(pid);
            if (p == null) {
                continue;
            }
            Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("id", p.getId());
            row.put("name", p.getName());
            row.put("code", p.getCode());
            rows.add(row);
        }
        return R.ok(rows);
    }

    /** 业务规则（v1.4）：分子项目后每个（子）项目单独签订合同（同一供应商也各自合同）；
     *  合同仅与单个项目关联。一个项目可挂多份合同，但一份合同只挂一个项目。 */
    private void requireSingleProject(List<Long> projectIds) {
        if (projectIds == null || projectIds.isEmpty()) {
            throw new BizException(400, "合同必须关联一个项目");
        }
        if (projectIds.size() > 1) {
            throw new BizException(400, "合同仅关联单个（子）项目：子项目独立签订合同，请分别登记");
        }
    }

    @RequireRole({Role.ADMIN})
    @PostMapping("/contracts")
    public R<Long> create(@Valid @RequestBody ContractSaveRequest req) {
        requireSingleProject(req.getProjectIds());
        Contract c = new Contract();
        apply(c, req);
        contractMapper.insert(c);
        contractLinkService.replaceContractProjects(c.getId(), req.getProjectIds());
        operationLogService.log("CONTRACT", c.getId(), "CONTRACT_CREATE",
                "创建合同「" + c.getName() + "」金额 " + c.getContractAmount());
        return R.ok(c.getId());
    }

    @RequireRole({Role.ADMIN})
    @PutMapping("/contracts/{id}")
    public R<Void> update(@PathVariable Long id, @Valid @RequestBody ContractSaveRequest req) {
        Contract exist = contractMapper.selectById(id);
        if (exist == null) {
            throw new BizException(404, "合同不存在");
        }
        requireSingleProject(req.getProjectIds());
        apply(exist, req);
        contractMapper.updateById(exist);
        contractLinkService.replaceContractProjects(id, req.getProjectIds());
        operationLogService.log("CONTRACT", id, "CONTRACT_UPDATE", "更新合同「" + exist.getName() + "」");
        return R.ok();
    }

    @RequireRole({Role.ADMIN})
    @DeleteMapping("/contracts/{id}")
    public R<Void> delete(@PathVariable Long id) {
        Contract exist = contractMapper.selectById(id);
        if (exist == null) {
            throw new BizException(404, "合同不存在");
        }
        contractLinkService.unlinkContract(id);
        contractMapper.deleteById(id);
        operationLogService.log("CONTRACT", id, "CONTRACT_DELETE", "删除合同「" + exist.getName() + "」");
        return R.ok();
    }

    private void apply(Contract c, ContractSaveRequest req) {
        c.setName(req.getName());
        c.setContractNo(req.getContractNo());
        c.setVendorName(req.getVendorName());
        c.setVendorContact(req.getVendorContact());
        c.setBidType(req.getBidType());
        c.setBidAmount(req.getBidAmount());
        c.setContractAmount(req.getContractAmount());
        c.setChangeAmount(req.getChangeAmount() == null ? java.math.BigDecimal.ZERO : req.getChangeAmount());
        c.setPlanAmount(req.getPlanAmount());
        c.setScopeRemark(req.getScopeRemark());
        c.setRemark(req.getRemark());
        // ── V10：政府合同常见字段 ──
        c.setContractType(req.getContractType());
        c.setPartyA(req.getPartyA());
        c.setSignDate(req.getSignDate());
        c.setEffectiveDate(req.getEffectiveDate());
        c.setStartDate(req.getStartDate());
        c.setEndDate(req.getEndDate());
        c.setContractStatus(req.getContractStatus());
        c.setPayeeName(req.getPayeeName());
        c.setPayeeBank(req.getPayeeBank());
        c.setPayeeAccount(req.getPayeeAccount());
        c.setAcceptanceStandard(req.getAcceptanceStandard());
        c.setWarrantyMonths(req.getWarrantyMonths());
        c.setWarrantyAmount(req.getWarrantyAmount());
        c.setSettleAmount(req.getSettleAmount());
    }

    // ── 合同要素抽取的「待确认建议」（V22，2026-11-06）─────────────────────
    //
    // 为什么不是"解析完自动写合同"：抽取是异步的（上传→排队→OCR→模型，可能几分钟），
    // 用户早就离开页面；金额/日期自动落库一旦抽错，比不填更糟。
    // 所以解析完成只生成 PENDING 建议，合同页显示「待确认 N 项」，由人对比后勾选保存。

    /** 待确认建议列表（默认只看 PENDING；传 status=ALL 看全部历史）。 */
    @GetMapping("/contracts/{id}/suggestions")
    public R<List<ContractExtractSuggestion>> suggestions(@PathVariable Long id,
                                                          @RequestParam(required = false) String status) {
        assertContractReadable(id);
        String st = (status == null || status.isBlank() || "ALL".equalsIgnoreCase(status))
                ? null : status.trim().toUpperCase(Locale.ROOT);
        return R.ok(contractExtractService.list(id, st));
    }

    /**
     * 采纳建议：body 形如 {@code {"keys":["contractAmount","signDate"]}}；
     * 不传 keys = 全部采纳（仅供脚本/批量用，前端必须传勾选项）。
     */
    @RequireRole({Role.ADMIN, Role.MANAGER})
    @PostMapping("/contracts/{id}/suggestions/{sid}/apply")
    public R<Map<String, Object>> applySuggestion(@PathVariable Long id, @PathVariable Long sid,
                                                  @RequestBody(required = false) Map<String, Object> body) {
        assertContractReadable(id);
        List<String> keys = new ArrayList<>();
        Object raw = body == null ? null : body.get("keys");
        if (raw instanceof List<?> list) {
            for (Object o : list) {
                if (o != null) {
                    keys.add(String.valueOf(o));
                }
            }
        }
        int applied = contractExtractService.apply(id, sid, keys);
        return R.ok(Map.of("applied", applied));
    }

    /** 忽略建议（不写合同，保留记录用于统计抽取准确率）。 */
    @RequireRole({Role.ADMIN, Role.MANAGER})
    @PostMapping("/contracts/{id}/suggestions/{sid}/reject")
    public R<Void> rejectSuggestion(@PathVariable Long id, @PathVariable Long sid) {
        assertContractReadable(id);
        contractExtractService.reject(id, sid);
        return R.ok();
    }

    /** 合同可读性：必须覆盖至少一个当前用户可见的项目。 */
    private void assertContractReadable(Long contractId) {
        if (!projectScopeService.anyVisible(contractLinkService.projectIdsOfContract(contractId))) {
            throw new BizException(403, "无权访问该合同（未分配到所属项目）");
        }
    }

    /**
     * 「从 AI 解析加载」：对合同下**已解析完成**的附件做一次同步抽取，返回字段供表单直接填充。
     *
     * <p>与「待确认建议」的分工：建议是解析完成后自动生成的"事后发现"；
     * 这条是用户在合同表单里主动点按钮时的"现在就要"。两者共用同一套字段白名单与解析逻辑。
     */
    @GetMapping("/contracts/{id}/extract-preview")
    public R<Map<String, Object>> extractPreview(@PathVariable Long id,
                                                 @RequestParam(required = false) Long attachmentId) {
        assertContractReadable(id);
        return R.ok(contractExtractService.preview(id, attachmentId));
    }

    // ── 项目维度的抽取入口（V23）──────────────────────────────────────
    //
    // 为什么要有项目维度：合同**还不存在**时（用户刚上传合同文件），一切"按合同"的接口都无从调用。
    // 上传合同文件的本意就是"建合同"，所以抽取与拉取都必须先支持"这个项目"这个粒度。

    /** 本项目下尚未归属合同的待确认建议（合同页顶部提示）。 */
    @GetMapping("/projects/{projectId}/contract-suggestions")
    public R<List<ContractExtractSuggestion>> projectSuggestions(@PathVariable Long projectId) {
        projectScopeService.assertCanRead(projectId);
        return R.ok(contractExtractService.listUnassigned(projectId));
    }

    /**
     * 认领：把"项目级待归属建议"指定给某份合同并按勾选字段写入。
     * body：{@code {"contractId":105,"keys":["contractAmount"]}}；不传 keys = 全部。
     */
    @RequireRole({Role.ADMIN, Role.MANAGER})
    @PostMapping("/projects/{projectId}/contract-suggestions/{sid}/apply")
    public R<Map<String, Object>> applyProjectSuggestion(@PathVariable Long projectId,
                                                         @PathVariable Long sid,
                                                         @RequestBody Map<String, Object> body) {
        projectScopeService.assertCanRead(projectId);
        Object cid = body == null ? null : body.get("contractId");
        if (cid == null) {
            throw new BizException(400, "contractId 不能为空：请先选择归属合同");
        }
        Long contractId = Long.valueOf(String.valueOf(cid));
        List<String> keys = new ArrayList<>();
        Object raw = body.get("keys");
        if (raw instanceof List<?> list) {
            for (Object o : list) {
                if (o != null) {
                    keys.add(String.valueOf(o));
                }
            }
        }
        int applied = contractExtractService.applyToProject(projectId, sid, contractId, keys);
        return R.ok(Map.of("applied", applied));
    }

    /**
     * 「从 AI 解析加载」的**项目维度**版本：新建合同时还没有 contractId，用它拉取本项目
     * 最近一份已解析的合同类附件（合同正本 / 中标通知书 / 补充协议…）。
     */
    @GetMapping("/projects/{projectId}/extract-preview")
    public R<Map<String, Object>> projectExtractPreview(@PathVariable Long projectId,
                                                        @RequestParam(required = false) Long attachmentId) {
        projectScopeService.assertCanRead(projectId);
        return R.ok(contractExtractService.previewByProject(projectId, attachmentId));
    }
}
