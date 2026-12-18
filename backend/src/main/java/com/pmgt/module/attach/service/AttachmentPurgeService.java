package com.pmgt.module.attach.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pmgt.common.storage.AttachmentStorage;
import com.pmgt.module.ai.entity.AttachmentAiTask;
import com.pmgt.module.ai.mapper.AttachmentAiTaskMapper;
import com.pmgt.module.ai.service.AiDocumentService;
import com.pmgt.module.attach.entity.Attachment;
import com.pmgt.module.attach.entity.AttachmentUploadTask;
import com.pmgt.module.attach.mapper.AttachmentMapper;
import com.pmgt.module.attach.mapper.AttachmentUploadTaskMapper;
import com.pmgt.module.log.service.OperationLogService;
import com.pmgt.module.project.entity.Payment;
import com.pmgt.module.project.entity.ContractExtractSuggestion;
import com.pmgt.module.project.entity.ProjectPhase;
import com.pmgt.module.project.mapper.ContractExtractSuggestionMapper;
import com.pmgt.module.project.mapper.PaymentMapper;
import com.pmgt.module.project.mapper.ProjectPhaseMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 附件「全链路」清理：<b>数据库 + 对象存储 + AI 侧索引/向量/元数据 + 解析历史</b>，一处收口。
 *
 * <h2>为什么单独抽一个服务</h2>
 * <p>2026-11-06 用户要求"删除附件/项目时 DB、缓存、OBS 文件、OpenSearch 索引都要清除"。
 * 改造前有两套写法、且各有缺口：
 * <ul>
 *   <li>{@code AttachmentController.delete} 有级联，但只清了 OBS + AI 文档；</li>
 *   <li>{@code ProjectService.deleteCascade} <b>完全没碰附件</b>——项目删了，附件行还在、
 *       OBS 对象还在、AI 索引还能被检索到，于是"文档库里有、点开说附件已删"。</li>
 * </ul>
 * 两条路径必须做同一件事，所以抽到这里；以后再新增删除入口（批量删、清理孤儿）
 * 只要调 {@link #purge(Long, String)}，就不会漏层。
 *
 * <h2>分层顺序（有依赖，不能乱）</h2>
 * <ol>
 *   <li><b>AI 文档</b>（需要 {@code attachment.ai_doc_id} 与附件归属做权限校验 ⇒ 必须在伪删除之前）；</li>
 *   <li><b>对象存储</b>（需要 {@code file_path}）；</li>
 *   <li><b>解析历史</b>（{@code attachment_ai_task} / {@code attachment_upload_task}）；</li>
 *   <li><b>附件行</b>（逻辑删除，保留审计痕迹）。</li>
 * </ol>
 * 每一步都 best-effort：前一步失败不影响后一步，全部结果汇总返回并写进操作日志，
 * 这样"删了但没删干净"能被看见，而不是静默留垃圾。
 *
 * <h2>缓存</h2>
 * <p>后端没有附件内容缓存（每次读存储）；会过期的只有前端 {@code docId → attachmentId} 映射，
 * 由前端在删除成功后调 {@code clearDocAttachmentCache()} 清（见 {@code api/ai.ts}）。
 * AI 侧的 {@code work/vectors/<docId>.json} 与切片文件由 AI 服务的删除接口一并清。
 */
@Service
public class AttachmentPurgeService {

    private static final Logger log = LoggerFactory.getLogger(AttachmentPurgeService.class);

    private final AttachmentMapper attachmentMapper;
    private final AttachmentUploadTaskMapper uploadTaskMapper;
    private final AttachmentAiTaskMapper aiTaskMapper;
    private final AttachmentStorage attachmentStorage;
    private final AiDocumentService aiDocumentService;
    private final OperationLogService operationLogService;
    private final ProjectPhaseMapper phaseMapper;
    private final PaymentMapper paymentMapper;
    private final ContractExtractSuggestionMapper suggestionMapper;

    public AttachmentPurgeService(AttachmentMapper attachmentMapper,
                                  AttachmentUploadTaskMapper uploadTaskMapper,
                                  AttachmentAiTaskMapper aiTaskMapper,
                                  AttachmentStorage attachmentStorage,
                                  AiDocumentService aiDocumentService,
                                  OperationLogService operationLogService,
                                  ProjectPhaseMapper phaseMapper,
                                  PaymentMapper paymentMapper,
                                  ContractExtractSuggestionMapper suggestionMapper) {
        this.attachmentMapper = attachmentMapper;
        this.uploadTaskMapper = uploadTaskMapper;
        this.aiTaskMapper = aiTaskMapper;
        this.attachmentStorage = attachmentStorage;
        this.aiDocumentService = aiDocumentService;
        this.operationLogService = operationLogService;
        this.phaseMapper = phaseMapper;
        this.paymentMapper = paymentMapper;
        this.suggestionMapper = suggestionMapper;
    }

    /** 一次清理的结果（全部为"实际发生"的计数，便于日志与排错）。 */
    public static class PurgeResult {
        public Long attachmentId;
        public String fileName;
        public boolean aiCleaned;
        public boolean storageCleaned;
        public int aiTasksRemoved;
        public int uploadTasksRemoved;
        public int suggestionsRemoved;
        public boolean rowDeleted;
        public final List<String> warnings = new ArrayList<>();

        public boolean clean() {
            return aiCleaned && storageCleaned && rowDeleted;
        }
    }

    /**
     * 清理单个附件（best-effort，不抛业务异常：调用方可能正在删项目，不能因为一个附件卡住）。
     */
    public PurgeResult purge(Long attachmentId, String reason) {
        PurgeResult r = new PurgeResult();
        r.attachmentId = attachmentId;
        Attachment att = attachmentMapper.selectById(attachmentId);
        if (att == null) {
            r.warnings.add("附件不存在（可能已被删除），跳过");
            return r;
        }
        r.fileName = att.getFileName();

        // ① AI 文档：先删——它要靠 attachment 反查项目做权限校验
        if (StringUtils.hasText(att.getAiDocId())) {
            try {
                aiDocumentService.delete(att.getAiDocId());
                r.aiCleaned = true;
            } catch (Exception e) {
                r.warnings.add("AI 文档清理失败：" + e.getMessage());
                log.warn("[attach-purge] 附件 {} 的 AI 文档 {} 清理失败：{}",
                        attachmentId, att.getAiDocId(), e.getMessage());
            }
        } else {
            r.aiCleaned = true; // 本来就没有解析产物，视为干净
        }

        // ② 对象存储（OBS / 本地盘）
        if (StringUtils.hasText(att.getFilePath())) {
            try {
                attachmentStorage.delete(att.getFilePath());
                r.storageCleaned = true;
            } catch (Exception e) {
                r.warnings.add("存储对象删除失败：" + e.getMessage());
                log.warn("[attach-purge] 附件 {} 的存储对象删除失败（{}）：{}",
                        attachmentId, att.getFilePath(), e.getMessage());
            }
        } else {
            r.storageCleaned = true;
        }

        // ③ 解析历史与上传记录（用户明确要求"解析历史"一并清除）
        try {
            r.aiTasksRemoved = aiTaskMapper.delete(new LambdaQueryWrapper<AttachmentAiTask>()
                    .eq(AttachmentAiTask::getAttachmentId, attachmentId));
        } catch (Exception e) {
            r.warnings.add("解析历史清理失败：" + e.getMessage());
        }
        try {
            r.uploadTasksRemoved = uploadTaskMapper.delete(new LambdaQueryWrapper<AttachmentUploadTask>()
                    .eq(AttachmentUploadTask::getAttachmentId, attachmentId));
        } catch (Exception e) {
            r.warnings.add("上传记录清理失败：" + e.getMessage());
        }
        // ③b 合同抽取建议（V22）：它引用的就是这份附件，留着会变成"点开无来源"的幽灵待办
        try {
            r.suggestionsRemoved = suggestionMapper.delete(new LambdaQueryWrapper<ContractExtractSuggestion>()
                    .eq(ContractExtractSuggestion::getAttachmentId, attachmentId));
        } catch (Exception e) {
            r.warnings.add("合同抽取建议清理失败：" + e.getMessage());
        }

        // ④ 附件行（逻辑删除，保留审计）
        try {
            attachmentMapper.deleteById(attachmentId);
            r.rowDeleted = true;
        } catch (Exception e) {
            r.warnings.add("附件行删除失败：" + e.getMessage());
        }

        Long projectId = projectIdOf(att);
        String note = "删除附件「" + att.getFileName() + "」（" + reason + "）："
                + "AI 索引 " + (r.aiCleaned ? "已清" : "未清")
                + "、存储对象 " + (r.storageCleaned ? "已删" : "未删")
                + "、解析历史 " + r.aiTasksRemoved + " 条、上传记录 " + r.uploadTasksRemoved + " 条"
                + (r.warnings.isEmpty() ? "" : "；⚠️ " + String.join("；", r.warnings));
        try {
            operationLogService.log(projectId == null ? "ATTACHMENT" : "PROJECT", projectId,
                    "ATTACH_DELETE", note);
        } catch (Exception e) {
            log.warn("[attach-purge] 操作日志写入失败（不阻断）：{}", e.getMessage());
        }
        log.info("[attach-purge] 附件 {}「{}」清理完成：{}", attachmentId, att.getFileName(), note);
        return r;
    }

    /**
     * 按项目批量清理（删除项目时调用）：把该项目下（含子项目，调用方传全量 id）的每个附件
     * 都走一遍 {@link #purge(Long, String)}，并额外清掉"附件行已不存在但任务还在"的残留。
     *
     * <p>为什么用 {@code project_id} 而不是 biz_type/biz_id 反查：V18/V19 之后
     * {@code attachment.project_id} 是归属的唯一事实源，阶段/合同重建都不影响它。
     */
    public List<PurgeResult> purgeByProjectIds(Collection<Long> projectIds, String reason) {
        List<PurgeResult> results = new ArrayList<>();
        if (projectIds == null || projectIds.isEmpty()) {
            return results;
        }
        List<Attachment> list = attachmentMapper.selectList(new LambdaQueryWrapper<Attachment>()
                .in(Attachment::getProjectId, projectIds));
        for (Attachment a : list) {
            results.add(purge(a.getId(), reason));
        }
        // 残留任务：附件行已删/从未成功落库，但任务表还挂着（否则"解析历史"永远清不掉）
        try {
            aiTaskMapper.delete(new LambdaQueryWrapper<AttachmentAiTask>()
                    .in(AttachmentAiTask::getProjectId, projectIds));
            uploadTaskMapper.delete(new LambdaQueryWrapper<AttachmentUploadTask>()
                    .in(AttachmentUploadTask::getProjectId, projectIds));
        } catch (Exception e) {
            log.warn("[attach-purge] 项目 {} 的残留任务清理失败：{}", projectIds, e.getMessage());
        }
        return results;
    }

    /** 附件所属项目（CONTRACT 走合同→项目关联；解析不出时返回 null，只影响日志归属）。 */
    public Long projectIdOf(Attachment att) {
        if (att == null) {
            return null;
        }
        return switch (att.getBizType() == null ? "" : att.getBizType()) {
            case "PROJECT" -> att.getBizId();
            case "PROJECT_PHASE" -> {
                ProjectPhase ph = att.getBizId() == null ? null : phaseMapper.selectById(att.getBizId());
                yield ph == null ? null : ph.getProjectId();
            }
            case "PAYMENT" -> {
                Payment pay = att.getBizId() == null ? null : paymentMapper.selectById(att.getBizId());
                yield pay == null ? null : pay.getProjectId();
            }
            // 合同附件的项目归属本来就冗余在 project_id 列上（V18/V19），直接用它更可靠
            default -> att.getProjectId();
        };
    }

    /** 汇总成一行，供调用方打印（删除项目时一次性报告）。 */
    public String summarize(List<PurgeResult> results) {
        if (results == null || results.isEmpty()) {
            return "无附件需要清理";
        }
        Map<String, Integer> stat = new LinkedHashMap<>();
        int warn = 0;
        for (PurgeResult r : results) {
            if (!r.clean()) {
                warn++;
            }
        }
        stat.put("附件", results.size());
        stat.put("有警告", warn);
        return stat.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue())
                .reduce((a, b) -> a + "，" + b).orElse("");
    }
}
