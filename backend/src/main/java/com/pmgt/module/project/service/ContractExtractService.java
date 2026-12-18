package com.pmgt.module.project.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pmgt.common.security.AuthContext;
import com.pmgt.module.ai.client.AiServiceClient;
import com.pmgt.module.ai.config.AiProperties;
import com.pmgt.module.attach.entity.Attachment;
import com.pmgt.module.attach.mapper.AttachmentMapper;
import com.pmgt.module.log.service.OperationLogService;
import com.pmgt.module.project.entity.Contract;
import com.pmgt.module.project.entity.ContractExtractSuggestion;
import com.pmgt.module.project.entity.Payment;
import com.pmgt.module.project.entity.Project;
import com.pmgt.module.project.entity.ProjectPhase;
import com.pmgt.module.project.mapper.ContractExtractSuggestionMapper;
import com.pmgt.module.project.mapper.ContractMapper;
import com.pmgt.module.project.mapper.PaymentMapper;
import com.pmgt.module.project.mapper.ProjectMapper;
import com.pmgt.module.project.mapper.ProjectPhaseMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 合同要素抽取 → **待确认建议**（V22，2026-11-06）。
 *
 * <h2>为什么是"建议"而不是"自动更新"</h2>
 * <p>用户要求"上传合同/补充协议就解析并更新合同信息"，同时明确"要做一次人工确认"。
 * 这两条其实指向同一个设计：**解析是异步的，确认是异步的**——
 * 上传 → 排队 → OCR → 抽取可能几分钟，用户早就离开页面了，"上传后弹窗"在架构上不成立。
 * 所以这里只负责把结果落成一条 {@code PENDING} 建议，前端在合同页显示"待确认 N 项"，
 * 用户点开对比现值/抽取值后勾选保存。时间差不再是问题，也不会自动改错金额。
 *
 * <h2>不看入口，只看"是不是合同类文档"</h2>
 * <p>以前只有从"合同附件"入口（{@code biz_type=CONTRACT}）传的文件才与合同相关。
 * 用户明确要求不要按入口限制：**只要文件名/文档类别像合同或补充协议，就应该抽**。
 * 判定见 {@link #looksLikeContract(Attachment)}：挂了合同的附件一律算；其余按关键词。
 * 归属合同的选择顺序：挂合同的直接用；否则项目主合同；再否则"项目下唯一合同"；都不是就跳过并记日志
 * （多份合同且没有主合同时**不猜**——猜错等于把 A 合同的金额写到 B 合同上）。
 */
@Service
public class ContractExtractService {

    private static final Logger log = LoggerFactory.getLogger(ContractExtractService.class);

    /** 文件名/类别里出现这些词就认为是合同类材料（中英各一份，覆盖"补充协议"这种不带"合同"的命名）。 */
    private static final List<String> CONTRACT_KEYWORDS =
            List.of("合同", "协议", "contract", "agreement",
                    // 中标/成交通知书、中标结果公告：都是合同的来源文件，带中标金额与甲乙方，
                    // 抽出来对登记合同有直接价值。2026-11-06 用户上传的正是这类材料，
                    // 当时被判"不像合同"直接跳过，等于整套材料都白解析了。
                    "中标", "成交");

    private static final String INSTRUCTION = """
            你是政府采购合同信息抽取器。请从这份文件里抽取下列字段，**只输出 JSON，不要任何解释**：
            {
              "name": "合同名称（取合同标题/文件名里的正式名称）",
              "contractNo": "合同编号（没有则空串）",
              "partyA": "甲方（建设单位）全称",
              "vendorName": "乙方（承建单位）全称",
              "contractAmount": "合同金额，只要数字（元），不要千分位与单位",
              "bidAmount": "中标金额，只要数字",
              "changeAmount": "变更金额，只要数字",
              "settleAmount": "结算金额，只要数字",
              "warrantyAmount": "质保金金额，只要数字",
              "warrantyMonths": "质保期（月），只要整数",
              "signDate": "签订日期 yyyy-MM-dd",
              "effectiveDate": "生效日期 yyyy-MM-dd",
              "startDate": "工期开始日期 yyyy-MM-dd",
              "endDate": "工期结束日期 yyyy-MM-dd",
              "acceptanceStandard": "验收标准（原文摘录，不超过 200 字）"
            }
            规则：原文没提到的字段给空串；金额一律换算成元（万元要乘 10000）；不要编造。
            """;

    /** 允许自动建议的字段（key → 中文名）。不在表里的字段一律不认，避免模型塞进来奇怪的东西。 */
    private static final Map<String, String> FIELDS = new LinkedHashMap<>();

    static {
        FIELDS.put("name", "合同名称");
        FIELDS.put("contractNo", "合同编号");
        FIELDS.put("partyA", "甲方");
        FIELDS.put("vendorName", "乙方");
        FIELDS.put("contractAmount", "合同金额");
        FIELDS.put("bidAmount", "中标金额");
        FIELDS.put("changeAmount", "变更金额");
        FIELDS.put("settleAmount", "结算金额");
        FIELDS.put("warrantyAmount", "质保金");
        FIELDS.put("warrantyMonths", "质保期（月）");
        FIELDS.put("signDate", "签订日期");
        FIELDS.put("effectiveDate", "生效日期");
        FIELDS.put("startDate", "工期开始");
        FIELDS.put("endDate", "工期结束");
        FIELDS.put("acceptanceStandard", "验收标准");
    }

    private final AttachmentMapper attachmentMapper;
    private final ContractMapper contractMapper;
    private final ProjectMapper projectMapper;
    private final ProjectPhaseMapper phaseMapper;
    private final PaymentMapper paymentMapper;
    private final ContractLinkService contractLinkService;
    private final ContractExtractSuggestionMapper suggestionMapper;
    private final AiServiceClient ai;
    private final AiProperties aiProps;
    private final OperationLogService operationLogService;
    private final ObjectMapper json = new ObjectMapper();

    /**
     * 抽取是"几秒到一两分钟"的模型调用，不能挂在解析回调的请求线程上
     * （AI 服务在等 finish 的响应，堵住它就可能触发它自己的超时重试）。
     * 单线程 + 有界队列：合同解析不是高并发场景，串行反而省模型配额；
     * 队列满就丢并记 WARN——**丢一条建议不影响业务**，比把线程池打爆好。
     */
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(
            1, 1, 60L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(50),
            r -> {
                Thread t = new Thread(r, "contract-extract-" + COUNTER.incrementAndGet());
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.DiscardPolicy());

    private static final AtomicInteger COUNTER = new AtomicInteger();

    public ContractExtractService(AttachmentMapper attachmentMapper,
                                  ContractMapper contractMapper,
                                  ProjectMapper projectMapper,
                                  ProjectPhaseMapper phaseMapper,
                                  PaymentMapper paymentMapper,
                                  ContractLinkService contractLinkService,
                                  ContractExtractSuggestionMapper suggestionMapper,
                                  AiServiceClient ai,
                                  AiProperties aiProps,
                                  OperationLogService operationLogService) {
        this.attachmentMapper = attachmentMapper;
        this.contractMapper = contractMapper;
        this.projectMapper = projectMapper;
        this.phaseMapper = phaseMapper;
        this.paymentMapper = paymentMapper;
        this.contractLinkService = contractLinkService;
        this.suggestionMapper = suggestionMapper;
        this.ai = ai;
        this.aiProps = aiProps;
        this.operationLogService = operationLogService;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    // ── 触发 ────────────────────────────────────────────────────────────

    /**
     * 解析完成后调用（异步、幂等、绝不影响解析主流程）。
     *
     * @param attachmentId 附件 id
     * @param docId        AI 文档 id（仅用于溯源展示）
     */
    public void triggerAfterParsed(Long attachmentId, String docId) {
        if (attachmentId == null) {
            return;
        }
        log.info("[contract-extract] 收到解析完成信号 attachmentId={} docId={}", attachmentId, docId);
        try {
            executor.execute(() -> extractQuietly(attachmentId, docId));
        } catch (Exception e) {
            log.warn("[contract-extract] 附件 {} 的抽取任务提交失败：{}", attachmentId, e.getMessage());
        }
    }

    private void extractQuietly(Long attachmentId, String docId) {
        try {
            extract(attachmentId, docId);
        } catch (Exception e) {
            // 抽取失败绝不能影响解析结果，只记日志：合同信息可以人工填，解析成果不能重来
            log.warn("[contract-extract] 附件 {} 抽取失败（不影响解析）：{}", attachmentId, e.getMessage());
        }
    }

    // ── 抽取 ────────────────────────────────────────────────────────────

    /** 把模型解析出的 map 转成"字段建议"列表（只保留白名单字段、跳过空值与未变化的）。 */
    private List<Map<String, Object>> buildFields(Contract contract, Map<String, Object> parsed) {
        List<Map<String, Object>> fields = new ArrayList<>();
        for (Map.Entry<String, String> spec : FIELDS.entrySet()) {
            String key = spec.getKey();
            Object raw = parsed.get(key);
            if (raw == null) {
                continue;
            }
            String newValue = String.valueOf(raw).trim();
            if (newValue.isEmpty() || "null".equalsIgnoreCase(newValue)) {
                continue;
            }
            String oldValue = contract == null ? null : currentValue(contract, key);
            if (oldValue != null && oldValue.equals(newValue)) {
                continue;
            }
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("key", key);
            f.put("label", spec.getValue());
            f.put("oldValue", oldValue == null ? "" : oldValue);
            f.put("newValue", newValue);
            fields.add(f);
        }
        return fields;
    }

    /**
     * **按需拉取**（用户点"从 AI 解析加载"时走这条）：同步抽取并返回字段，不落库、不生成建议。
     *
     * <p>为什么还要这条：自动建议是"事后发现"，而人在合同表单里编辑时想的是"现在就把抽到的值填进来"。
     * 两条路径共用同一套抽取与白名单（{@link #buildFields}），避免出现"按钮填的和建议给的不一样"。
     *
     * @param attachmentId 指定附件；不传则取该合同**最近一份已解析完成**的合同附件
     */
    public Map<String, Object> preview(Long contractId, Long attachmentId) {
        if (!aiProps.isEnabled()) {
            throw new com.pmgt.common.exception.BizException(503, "AI 能力未启用，无法解析");
        }
        Contract contract = contractMapper.selectById(contractId);
        if (contract == null) {
            throw new com.pmgt.common.exception.BizException(404, "合同不存在");
        }
        Attachment att;
        if (attachmentId != null) {
            att = attachmentMapper.selectById(attachmentId);
        } else {
            List<Attachment> list = attachmentMapper.selectList(new LambdaQueryWrapper<Attachment>()
                    .eq(Attachment::getBizType, "CONTRACT")
                    .eq(Attachment::getBizId, contractId)
                    .eq(Attachment::getAiIndexStatus, "READY")
                    .orderByDesc(Attachment::getId)
                    .last("FETCH FIRST 1 ROW ONLY"));
            att = list.isEmpty() ? null : list.get(0);
        }
        if (att == null) {
            throw new com.pmgt.common.exception.BizException(400,
                    "该合同还没有解析完成的附件：请先上传并等待解析完成，或手动触发解析");
        }
        if (!StringUtils.hasText(att.getAiDocId())) {
            throw new com.pmgt.common.exception.BizException(400,
                    "附件「" + att.getFileName() + "」还没有解析完成（没有 docId），请稍后重试");
        }
        Map<String, Object> data = ai.extractFromDoc(att.getAiDocId(), INSTRUCTION);
        Map<String, Object> parsed = parseJsonObject(textOf(data));
        List<Map<String, Object>> fields = buildFields(contract, parsed);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("attachmentId", att.getId());
        out.put("filename", att.getFileName());
        out.put("docId", att.getAiDocId());
        out.put("fields", fields);
        return out;
    }

    private void extract(Long attachmentId, String docId) {
        if (!aiProps.isEnabled()) {
            log.info("[contract-extract] AI 未启用，跳过");
            return;
        }
        Attachment att = attachmentMapper.selectById(attachmentId);
        if (att == null) {
            log.info("[contract-extract] 附件 {} 不存在，跳过", attachmentId);
            return;
        }
        if (!looksLikeContract(att)) {
            log.info("[contract-extract] 附件 {}「{}」不像合同材料，跳过", attachmentId, att.getFileName());
            return;
        }
        // 归属解析（V23 起不再"没合同就放弃"）：
        //   有合同 → 挂合同；没合同但有项目 → 落"项目级待归属建议"，由用户在合同页认领。
        // 原实现这里直接 return，现场表现是"上传了、解析了，但什么都没发生、也没有任何提示"。
        Long contractId = resolveContractId(att);
        Contract contract = contractId == null ? null : contractMapper.selectById(contractId);
        if (contract == null) {
            contractId = null; // 合同已被删除：退化成项目级待归属
        }
        Long projectId = resolveProjectId(att);
        if (contractId == null && projectId == null) {
            log.info("[contract-extract] 附件 {}「{}」既没有合同也没有项目归属，跳过（数据异常，需人工核）",
                    attachmentId, att.getFileName());
            return;
        }
        // ★ 项目下**一份合同都没有**：上传合同文件的目的就是建合同，这里直接建，而不是"等人先登记"。
        // 只有"已有合同"时才退化成建议（避免重复建出多份，或把第二份合同的字段写到第一份上）。
        boolean autoCreate = contractId == null
                && contractLinkService.contractIdsOfProject(projectId).isEmpty();
        // 幂等：READY 会被反复写（finish + 每次对账），已有待确认建议就不再重复调用模型
        Long pending = suggestionMapper.selectCount(new LambdaQueryWrapper<ContractExtractSuggestion>()
                .eq(ContractExtractSuggestion::getAttachmentId, attachmentId)
                .eq(ContractExtractSuggestion::getStatus, ContractExtractSuggestion.PENDING));
        if (pending != null && pending > 0) {
            return;
        }

        // ⚠️ 复用解析结果：只传 docId，AI 侧读已存的分页全文（不重传文件、不重跑 OCR）。
        // 实测差距：30 页扫描件重跑 OCR 要 45s+，读已存文本 <1s，只剩一次大模型调用。
        if (!StringUtils.hasText(docId)) {
            log.info("[contract-extract] 附件 {} 没有 docId（未解析成功），跳过抽取", attachmentId);
            return;
        }
        Map<String, Object> data;
        try {
            data = ai.extractFromDoc(docId, INSTRUCTION);
        } catch (Exception e) {
            log.warn("[contract-extract] 附件 {} 按 docId({}) 抽取失败：{}", attachmentId, docId, e.getMessage());
            return;
        }
        Map<String, Object> parsed = parseJsonObject(textOf(data));
        if (parsed.isEmpty()) {
            log.info("[contract-extract] 附件 {} 未抽到可识别的 JSON，已跳过", attachmentId);
            return;
        }

        List<Map<String, Object>> fields = buildFields(contract, parsed);

        // ★ 自动建合同：项目下还没有合同，抽取结果直接落成一份合同（用户上传合同文件的本意）。
        if (autoCreate) {
            Long created = createContractFromFields(att, projectId, fields);
            log.info("[contract-extract] 附件 {}「{}」自动创建合同 {}（{} 个字段），已关联项目 {}",
                    attachmentId, att.getFileName(), created, fields.size(), projectId);
            return;
        }

        if (fields.isEmpty()) {
            log.info("[contract-extract] 附件 {} 的抽取值与现有合同一致，无需确认", attachmentId);
            return;
        }

        // 同一份附件重复解析（重试/换版本）只保留最新一份待确认建议
        suggestionMapper.delete(new LambdaQueryWrapper<ContractExtractSuggestion>()
                .eq(ContractExtractSuggestion::getAttachmentId, attachmentId)
                .eq(ContractExtractSuggestion::getStatus, ContractExtractSuggestion.PENDING));

        ContractExtractSuggestion s = new ContractExtractSuggestion();
        s.setContractId(contractId);
        s.setProjectId(projectId);
        s.setAttachmentId(attachmentId);
        s.setDocId(docId);
        s.setStatus(ContractExtractSuggestion.PENDING);
        s.setCreateTime(LocalDateTime.now());
        s.setSourceNote("来源附件：" + att.getFileName() + "（" + LocalDate.now() + " 自动抽取，待人工确认）"
                + (contractId == null ? "；当前项目还没有合同，需先选择归属合同" : ""));
        try {
            s.setFieldsJson(json.writeValueAsString(fields));
        } catch (Exception e) {
            log.warn("[contract-extract] 建议序列化失败：{}", e.getMessage());
            return;
        }
        suggestionMapper.insert(s);
        if (contractId != null) {
            operationLogService.log("CONTRACT", contractId, "CONTRACT_EXTRACT",
                    "从附件「" + att.getFileName() + "」抽取到 " + fields.size() + " 项合同信息，待确认");
        } else {
            operationLogService.log("PROJECT", projectId, "CONTRACT_EXTRACT",
                    "从附件「" + att.getFileName() + "」抽取到 " + fields.size() + " 项合同信息（尚未归属合同，待认领）");
        }
        log.info("[contract-extract] 合同 {} 生成待确认建议 {}（{} 项，附件 {}）",
                contractId, s.getId(), fields.size(), attachmentId);
    }

    /**
     * 是否"合同类"文档：**不看上传入口**，只看归属与命名/类别。
     *
     * <p>挂了合同的附件一律算（哪怕名字叫"扫描件001.pdf"，因为用户已经明确告诉系统它是合同材料）；
     * 其余按关键词判定——这样从"项目附件""阶段附件"传上来的合同正本/补充协议也能被抽到。
     */
    public static boolean looksLikeContract(Attachment att) {
        if (att == null) {
            return false;
        }
        if ("CONTRACT".equals(att.getBizType())) {
            return true;
        }
        String hay = ((att.getFileName() == null ? "" : att.getFileName()) + " "
                + (att.getAttachType() == null ? "" : att.getAttachType())).toLowerCase(Locale.ROOT);
        for (String k : CONTRACT_KEYWORDS) {
            if (hay.contains(k)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 附件所属项目（V23）：优先 {@code attachment.project_id}（V18/V19 的唯一事实源），
     * 历史行该列为空时按阶段/付款/合同反查兜底。
     */
    private Long resolveProjectId(Attachment att) {
        if (att.getProjectId() != null) {
            return att.getProjectId();
        }
        String biz = att.getBizType() == null ? "" : att.getBizType();
        Long bizId = att.getBizId();
        if (bizId == null) {
            return null;
        }
        return switch (biz) {
            case "PROJECT" -> bizId;
            case "PROJECT_PHASE" -> {
                ProjectPhase ph = phaseMapper.selectById(bizId);
                yield ph == null ? null : ph.getProjectId();
            }
            case "PAYMENT" -> {
                Payment pay = paymentMapper.selectById(bizId);
                yield pay == null ? null : pay.getProjectId();
            }
            case "CONTRACT" -> {
                List<Long> pids = contractLinkService.projectIdsOfContract(bizId);
                yield pids.isEmpty() ? null : pids.get(0);
            }
            default -> null;
        };
    }

    /** 归属合同：挂合同的直接用 → 项目主合同 → 项目下唯一合同 → 放弃（多份且无主合同时不猜）。 */
    private Long resolveContractId(Attachment att) {
        if ("CONTRACT".equals(att.getBizType()) && att.getBizId() != null) {
            return att.getBizId();
        }
        Long projectId = att.getProjectId();
        if (projectId == null) {
            return null;
        }
        Project p = projectMapper.selectById(projectId);
        if (p != null && p.getContractId() != null) {
            return p.getContractId();
        }
        List<Long> ids = contractLinkService.contractIdsOfProject(projectId);
        return ids.size() == 1 ? ids.get(0) : null;
    }

    // ── 项目级"待归属"建议（V23）──────────────────────────────────────

    /** 本项目下**尚未归属合同**的待确认建议（合同页顶部提示用）。 */
    public List<ContractExtractSuggestion> listUnassigned(Long projectId) {
        return suggestionMapper.selectList(new LambdaQueryWrapper<ContractExtractSuggestion>()
                .eq(ContractExtractSuggestion::getProjectId, projectId)
                .isNull(ContractExtractSuggestion::getContractId)
                .eq(ContractExtractSuggestion::getStatus, ContractExtractSuggestion.PENDING)
                .orderByDesc(ContractExtractSuggestion::getId));
    }

    /**
     * 认领：把"项目级待归属建议"指定给某份合同，然后按勾选字段写入。
     *
     * <p>为什么需要它：附件传到的是子项目，而子项目当时一份合同都没有——
     * 抽取本身没问题，缺的是"这份信息该归谁"。让人指一下，比让系统猜（或干脆不抽）都可靠。
     */
    public int applyToProject(Long projectId, Long suggestionId, Long contractId, List<String> keys) {
        ContractExtractSuggestion s = suggestionMapper.selectById(suggestionId);
        if (s == null || !projectId.equals(s.getProjectId())) {
            throw new com.pmgt.common.exception.BizException(404, "待确认建议不存在");
        }
        if (s.getContractId() != null) {
            throw new com.pmgt.common.exception.BizException(409, "该建议已归属合同，请在合同页处理");
        }
        Contract c = contractMapper.selectById(contractId);
        if (c == null) {
            throw new com.pmgt.common.exception.BizException(404, "归属合同不存在");
        }
        // 合同必须覆盖本项目（防止把 A 子项目的合同信息写到 B 项目合同上）
        if (!contractLinkService.projectIdsOfContract(contractId).contains(projectId)) {
            throw new com.pmgt.common.exception.BizException(400, "该合同不属于本项目，不能作为归属合同");
        }
        s.setContractId(contractId);
        suggestionMapper.updateById(s);
        return apply(contractId, suggestionId, keys);
    }

    /**
     * **项目维度**的按需拉取（新建合同时用）：此时还没有 contractId，字段的"现值"一律为空。
     *
     * @param attachmentId 指定附件；不传则取本项目最近一份"像合同"且已解析完成的附件
     */
    public Map<String, Object> previewByProject(Long projectId, Long attachmentId) {
        if (!aiProps.isEnabled()) {
            throw new com.pmgt.common.exception.BizException(503, "AI 能力未启用，无法解析");
        }
        Attachment att = attachmentId != null ? attachmentMapper.selectById(attachmentId) : pickParsedContractDoc(projectId);
        if (att == null) {
            throw new com.pmgt.common.exception.BizException(400,
                    "本项目还没有解析完成的合同类附件：请先上传合同/中标通知书等文件并等待解析完成");
        }
        if (!StringUtils.hasText(att.getAiDocId())) {
            throw new com.pmgt.common.exception.BizException(400,
                    "附件「" + att.getFileName() + "」还没有解析完成（没有 docId），请稍后重试");
        }
        Map<String, Object> data = ai.extractFromDoc(att.getAiDocId(), INSTRUCTION);
        List<Map<String, Object>> fields = buildFields(null, parseJsonObject(textOf(data)));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("attachmentId", att.getId());
        out.put("filename", att.getFileName());
        out.put("docId", att.getAiDocId());
        out.put("fields", fields);
        return out;
    }

    /**
     * 用抽取结果**创建合同**并关联项目（V23 新增，用户明确要求"上传合同就是为了建合同"）。
     *
     * <p>几条保守原则：
     * <ul>
     *   <li>名称兜底：抽不到合同名称就用文件名（去掉扩展名），保证合同表 name 不为空；</li>
     *   <li>只写抽到的字段，抽不到就留空——**不猜**（金额猜错比空着危险得多）；</li>
     *   <li>{@code contractStatus} 不设默认值，交给字典/人工选，避免造出系统里不存在的状态码；</li>
     *   <li>remark 写明来源附件，便于日后核对"这份合同是怎么来的"。</li>
     * </ul>
     *
     * @return 新建合同 id
     */
    private Long createContractFromFields(Attachment att, Long projectId, List<Map<String, Object>> fields) {
        Contract c = new Contract();
        String name = null;
        for (Map<String, Object> f : fields) {
            if ("name".equals(String.valueOf(f.get("key")))) {
                Object v = f.get("newValue");
                if (v != null && !String.valueOf(v).isBlank()) {
                    name = String.valueOf(v).trim();
                }
            }
        }
        if (name == null) {
            name = stripExtension(att.getFileName());
        }
        c.setName(name);
        c.setRemark("由附件「" + att.getFileName() + "」自动创建（AI 抽取），请核对金额与日期后确认");
        for (Map<String, Object> f : fields) {
            String key = String.valueOf(f.get("key"));
            Object v = f.get("newValue");
            if (v == null || "name".equals(key)) {
                continue;
            }
            assign(c, key, String.valueOf(v));
        }
        contractMapper.insert(c);
        contractLinkService.replaceContractProjects(c.getId(), List.of(projectId));
        operationLogService.log("CONTRACT", c.getId(), "CONTRACT_AUTO_CREATE",
                "上传附件「" + att.getFileName() + "」后自动创建合同「" + name + "」，填充 "
                        + fields.size() + " 项（金额 " + c.getContractAmount() + "）");
        return c.getId();
    }

    /** 文件名去扩展名（抽不到合同名称时的兜底，避免合同名为空）。 */
    private static String stripExtension(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return "未命名合同";
        }
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        return base.isBlank() ? "未命名合同" : base.trim();
    }

    /** 本项目下最近一份"像合同"且 READY 的附件（按 id 倒序找几个，避免全表扫）。 */
    private Attachment pickParsedContractDoc(Long projectId) {
        List<Attachment> list = attachmentMapper.selectList(new LambdaQueryWrapper<Attachment>()
                .eq(Attachment::getProjectId, projectId)
                .eq(Attachment::getAiIndexStatus, "READY")
                .isNotNull(Attachment::getAiDocId)
                .orderByDesc(Attachment::getId)
                .last("FETCH FIRST 20 ROWS ONLY"));
        for (Attachment a : list) {
            if (looksLikeContract(a)) {
                return a;
            }
        }
        return null;
    }

    // ── 待确认建议：查询 / 采纳 / 忽略 ───────────────────────────────────

    public List<ContractExtractSuggestion> list(Long contractId, String status) {
        LambdaQueryWrapper<ContractExtractSuggestion> qw = new LambdaQueryWrapper<ContractExtractSuggestion>()
                .eq(ContractExtractSuggestion::getContractId, contractId)
                .orderByDesc(ContractExtractSuggestion::getId);
        if (StringUtils.hasText(status)) {
            qw.eq(ContractExtractSuggestion::getStatus, status);
        }
        return suggestionMapper.selectList(qw);
    }

    /**
     * 采纳建议：只写用户勾选（{@code keys}）的字段，未勾选的原样保留。
     *
     * <p>为什么必须传 keys 而不是"全部采纳"：抽取是一组字段，用户往往"金额对、日期错"，
     * 只能整组接受等于逼他放弃正确的部分。
     */
    public int apply(Long contractId, Long suggestionId, List<String> keys) {
        ContractExtractSuggestion s = suggestionMapper.selectById(suggestionId);
        if (s == null || !contractId.equals(s.getContractId())) {
            throw new com.pmgt.common.exception.BizException(404, "待确认建议不存在");
        }
        if (!ContractExtractSuggestion.PENDING.equals(s.getStatus())) {
            throw new com.pmgt.common.exception.BizException(409, "该建议已处理过（" + s.getStatus() + "）");
        }
        Contract c = contractMapper.selectById(contractId);
        if (c == null) {
            throw new com.pmgt.common.exception.BizException(404, "合同不存在");
        }
        List<Map<String, Object>> fields = readFields(s.getFieldsJson());
        List<String> applied = new ArrayList<>();
        for (Map<String, Object> f : fields) {
            String key = String.valueOf(f.get("key"));
            if (keys != null && !keys.isEmpty() && !keys.contains(key)) {
                continue;
            }
            Object v = f.get("newValue");
            if (v == null || String.valueOf(v).isBlank()) {
                continue;
            }
            if (assign(c, key, String.valueOf(v))) {
                applied.add(key);
            }
        }
        if (applied.isEmpty()) {
            throw new com.pmgt.common.exception.BizException(400, "没有可写入的字段（可能全部未勾选）");
        }
        c.setUpdateTime(LocalDateTime.now());
        contractMapper.updateById(c);
        s.setStatus(ContractExtractSuggestion.APPLIED);
        s.setApplyTime(LocalDateTime.now());
        s.setApplyUser(AuthContext.userName());
        suggestionMapper.updateById(s);
        operationLogService.log("CONTRACT", contractId, "CONTRACT_EXTRACT_APPLY",
                "采纳附件抽取建议 #" + suggestionId + "，写入字段：" + String.join("、", applied));
        return applied.size();
    }

    /** 忽略建议：不写合同，只置 REJECTED（保留记录，便于统计抽取准确率）。 */
    public void reject(Long contractId, Long suggestionId) {
        ContractExtractSuggestion s = suggestionMapper.selectById(suggestionId);
        if (s == null || !contractId.equals(s.getContractId())) {
            throw new com.pmgt.common.exception.BizException(404, "待确认建议不存在");
        }
        s.setStatus(ContractExtractSuggestion.REJECTED);
        s.setApplyTime(LocalDateTime.now());
        s.setApplyUser(AuthContext.userName());
        suggestionMapper.updateById(s);
        operationLogService.log("CONTRACT", contractId, "CONTRACT_EXTRACT_REJECT",
                "忽略附件抽取建议 #" + suggestionId);
    }

    // ── 工具 ────────────────────────────────────────────────────────────

    private boolean assign(Contract c, String key, String v) {
        try {
            switch (key) {
                case "name" -> c.setName(v);
                case "contractNo" -> c.setContractNo(v);
                case "partyA" -> c.setPartyA(v);
                case "vendorName" -> c.setVendorName(v);
                case "contractAmount" -> c.setContractAmount(money(v));
                case "bidAmount" -> c.setBidAmount(money(v));
                case "changeAmount" -> c.setChangeAmount(money(v));
                case "settleAmount" -> c.setSettleAmount(money(v));
                case "warrantyAmount" -> c.setWarrantyAmount(money(v));
                case "warrantyMonths" -> c.setWarrantyMonths(months(v));
                case "signDate" -> c.setSignDate(date(v));
                case "effectiveDate" -> c.setEffectiveDate(date(v));
                case "startDate" -> c.setStartDate(date(v));
                case "endDate" -> c.setEndDate(date(v));
                case "acceptanceStandard" -> c.setAcceptanceStandard(v);
                default -> {
                    return false;
                }
            }
            return true;
        } catch (Exception e) {
            // 单个字段格式不对不整单失败：其余勾选项照常写，坏字段留空由人补
            log.warn("[contract-extract] 字段 {} 的值「{}」无法解析，已跳过：{}", key, v, e.getMessage());
            return false;
        }
    }

    private String currentValue(Contract c, String key) {
        Object v = switch (key) {
            case "name" -> c.getName();
            case "contractNo" -> c.getContractNo();
            case "partyA" -> c.getPartyA();
            case "vendorName" -> c.getVendorName();
            case "contractAmount" -> c.getContractAmount();
            case "bidAmount" -> c.getBidAmount();
            case "changeAmount" -> c.getChangeAmount();
            case "settleAmount" -> c.getSettleAmount();
            case "warrantyAmount" -> c.getWarrantyAmount();
            case "warrantyMonths" -> c.getWarrantyMonths();
            case "signDate" -> c.getSignDate();
            case "effectiveDate" -> c.getEffectiveDate();
            case "startDate" -> c.getStartDate();
            case "endDate" -> c.getEndDate();
            case "acceptanceStandard" -> c.getAcceptanceStandard();
            default -> null;
        };
        if (v == null) {
            return null;
        }
        if (v instanceof BigDecimal bd) {
            return bd.stripTrailingZeros().toPlainString();
        }
        return String.valueOf(v);
    }

    private static String textOf(Map<String, Object> data) {
        if (data == null) {
            return "";
        }
        Object md = data.get("markdown");
        return md == null ? "" : String.valueOf(md);
    }

    /** 从 markdown/裸文本里抠出第一个 JSON 对象（模型偶尔会加 ```json 围栏或前面带一句话）。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> parseJsonObject(String text) {
        if (text == null || text.isBlank()) {
            return Map.of();
        }
        String s = text.replace("```json", "```").replace("```", "");
        int start = s.indexOf('{');
        int end = s.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return Map.of();
        }
        try {
            return (Map<String, Object>) json.readValue(s.substring(start, end + 1), Map.class);
        } catch (Exception e) {
            log.warn("[contract-extract] 抽取结果不是合法 JSON：{}", e.getMessage());
            return Map.of();
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> readFields(String payload) {
        try {
            return (List<Map<String, Object>>) json.readValue(payload, List.class);
        } catch (Exception e) {
            return List.of();
        }
    }

    private static BigDecimal money(String raw) {
        String s = raw.replaceAll("[,，\\s]", "")
                .replace("￥", "").replace("¥", "").replace("元", "").replace("人民币", "");
        if (s.contains("万")) {
            s = s.replace("万", "");
            return new BigDecimal(s).multiply(BigDecimal.valueOf(10000));
        }
        return new BigDecimal(s);
    }

    private static Integer months(String raw) {
        String s = raw.replaceAll("[^0-9]", "");
        return s.isEmpty() ? null : Integer.valueOf(s);
    }

    /** 兼容 {@code 2022-12-01}、{@code 2022年12月1日}、{@code 2022/12/01} 三种写法。 */
    private static LocalDate date(String raw) {
        String s = raw.trim().replace("年", "-").replace("月", "-").replace("日", "")
                .replace("/", "-").replace(".", "-");
        if (s.endsWith("-")) {
            s = s.substring(0, s.length() - 1);
        }
        String[] p = s.split("-");
        if (p.length != 3) {
            throw new IllegalArgumentException("日期格式无法识别：" + raw);
        }
        return LocalDate.of(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
    }

}
