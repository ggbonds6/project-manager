package com.pmgt.module.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pmgt.common.exception.BizException;
import com.pmgt.common.storage.AttachmentStorage;
import com.pmgt.module.ai.client.AiJson;
import com.pmgt.module.ai.client.AiServiceClient;
import com.pmgt.module.ai.config.AiProperties;
import com.pmgt.module.ai.dto.AiAttachmentStatusVO;
import com.pmgt.module.ai.dto.AiPageVO;
import com.pmgt.module.ai.dto.AiTaskVO;
import com.pmgt.module.ai.entity.AttachmentAiTask;
import com.pmgt.module.ai.mapper.AttachmentAiTaskMapper;
import com.pmgt.module.ai.pipeline.AiPipelineKeys;
import com.pmgt.module.ai.pipeline.service.AiPipelineClaimService;
import com.pmgt.module.attach.entity.Attachment;
import com.pmgt.module.log.service.OperationLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.io.InputStream;
import java.security.DigestInputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * AI 解析任务服务：触发解析 / 重试 / 列表 / 详情 / 附件状态（§9 #4~#8）。
 *
 * <h2>为什么状态要「回源对账」</h2>
 * 解析是 AI 服务在后台跑的，主系统这一行只是<b>影子记录</b>：不主动去问一次，
 * 任务会永远停在 RUNNING。所以列表/详情在读之前先对「未结束」的任务做一次批量对账
 * （拉 AI 服务 {@code GET /upload-tasks} 一次，按 ai_task_id 匹配），
 * 对账成功后回写状态与 attachment.ai_index_status。
 *
 * <h2>AI 服务不可用时怎么办</h2>
 * 读接口（列表/详情/状态）<b>不抛错</b>，用本地缓存的状态作答：这是刻意的取舍——
 * 「解析任务的历史」是主系统自己的记录，AI 服务挂了不该让用户连历史都看不到。
 * 而<b>写动作</b>（触发解析/重试）没有 AI 服务就毫无意义，一律明确报错，
 * 不做「假装排队成功」的降级。
 */
@Service
public class AiTaskService {

    private static final Logger log = LoggerFactory.getLogger(AiTaskService.class);

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AiProperties props;
    private final AiServiceClient ai;
    private final AttachmentAiTaskMapper taskMapper;
    private final AttachmentStorage attachmentStorage;
    private final AiScopeResolver scopeResolver;
    private final OperationLogService operationLogService;
    private final AiAttachmentIndexWriter indexWriter;
    private final AiPipelineClaimService pipeline;

    public AiTaskService(AiProperties props,
                         AiServiceClient ai,
                         AttachmentAiTaskMapper taskMapper,
                         AttachmentStorage attachmentStorage,
                         AiScopeResolver scopeResolver,
                         OperationLogService operationLogService,
                         AiAttachmentIndexWriter indexWriter,
                         AiPipelineClaimService pipeline) {
        this.props = props;
        this.ai = ai;
        this.taskMapper = taskMapper;
        this.attachmentStorage = attachmentStorage;
        this.scopeResolver = scopeResolver;
        this.operationLogService = operationLogService;
        this.indexWriter = indexWriter;
        this.pipeline = pipeline;
    }

    // ══════════════════════════════════════════════════════════════════
    // 触发解析 / 重试（写）
    // ══════════════════════════════════════════════════════════════════

    /**
     * §9 #7 触发解析：把附件送去 AI 服务解析入库，返回本系统的任务 id。
     *
     * <p>不做「附件已 READY 就直接返回旧的」这种"省事"逻辑：
     * 用户点解析的语义就是"重新解析一遍"（比如改了 OCR DPI、或上次解析结果不对），
     * 悄悄跳过会让用户以为解析发生了。
     */
    @Transactional
    public AttachmentAiTask parse(Long attachmentId) {
        return submit(attachmentId, "PARSE", false, null);
    }

    /** §9 #6 重试：失败/取消的任务重新跑一遍（新任务行，保留历史）。 */
    @Transactional
    public AttachmentAiTask retry(Long taskId) {
        AttachmentAiTask old = taskMapper.selectById(taskId);
        if (old == null) {
            throw new BizException(404, "解析任务不存在");
        }
        if (old.pending()) {
            throw new BizException(400, "任务仍在进行中（" + old.getStatus() + "），无需重试");
        }
        return submit(old.getAttachmentId(), "RETRY", false, null);
    }

    /**
     * 上传成功后的<b>自动</b>触发（方案 §3.3）。
     *
     * <p>与手动 {@link #parse} 的两点差异，都是为了让"自动"这件事保持安静：
     * <ol>
     *   <li><b>已有未结束任务时静默跳过</b>（不抛 400）：自动触发是后台行为，没有用户在等这个异常；
     *       抛出只会变成日志噪音，跳过才是正确语义；</li>
     *   <li><b>显式带触发人</b>：后台线程拿不到 AuthContext，不带就会写出一条「操作人为空」的留痕。</li>
     * </ol>
     *
     * <p>异常<b>不在这里吞</b>：由调用方（{@code AiUploadAutoParseTrigger}）负责吞掉并记日志。
     * 这样单测可以直接断言「AI 不可达时确实抛了、且任务行被标成 FAILED」，
     * 而不是只能断言"什么都没发生"。
     */
    @Transactional
    public AttachmentAiTask autoParse(Long attachmentId, Long operatorUserId) {
        return submit(attachmentId, "AUTO_PARSE", true, operatorUserId);
    }

    private AttachmentAiTask submit(Long attachmentId, String action, boolean skipIfPending, Long operatorUserId) {
        requireEnabled();
        Attachment att = scopeResolver.requireAccessible(attachmentId);

        // 已有未结束的任务时不重复提交：两份后台解析同时写同一个 doc_id 会互相覆盖
        List<AttachmentAiTask> pending = taskMapper.selectList(new LambdaQueryWrapper<AttachmentAiTask>()
                .eq(AttachmentAiTask::getAttachmentId, attachmentId)
                .in(AttachmentAiTask::getStatus, AttachmentAiTask.QUEUED, AttachmentAiTask.RUNNING)
                .orderByDesc(AttachmentAiTask::getId));
        if (!pending.isEmpty()) {
            if (skipIfPending) {
                log.info("[ai] 附件 {} 已有解析任务 {} 在进行中，自动触发跳过",
                        attachmentId, pending.get(0).getId());
                return pending.get(0);
            }
            throw new BizException(400, "该附件已有解析任务在进行中（任务 " + pending.get(0).getId() + "）");
        }

        AttachmentAiTask task = new AttachmentAiTask();
        task.setProjectId(scopeResolver.projectIdOf(att));
        task.setAttachmentId(att.getId());
        task.setFilename(att.getFileName());
        task.setStatus(AttachmentAiTask.QUEUED);
        task.setProgress(0);
        // V15 的流水线列：分类 / 优先级 / 版本串（幂等键 task_key 由 content_hash + pipeline_rev 派生）。
        // 由 claim 服务统一填：领取时要用它们排序与派生 task_key，"填"与"用"必须同一处口径。
        pipeline.decorateNewTask(task, action);
        taskMapper.insert(task);

        // ★ 重新解析 = 替换（2026-11-05）：AI 侧每次解析都生成<b>新的</b> docId（UUID），
        //   而下面这行 updateAttachmentIndex 会把 attachment.ai_doc_id 置空——旧 docId 从此
        //   再也没有任何指向它的引用，它在 OS 里的产物与切片会永久留存（还带着项目/附件元数据，
        //   照样能被召回，于是引用映射不到主系统附件，用户看到"出处已查不到对应附件"）。
        //   所以必须在清空之前把旧文档删掉；删失败只 WARN（留 docId 便于运维 delete_by_query）。
        String staleDocId = att.getAiDocId();
        if (StringUtils.hasText(staleDocId)) {
            try {
                ai.deleteDocument(staleDocId);
                log.info("[ai] 附件 {} 重新解析，已清理上一版 AI 文档 {}", attachmentId, staleDocId);
            } catch (RuntimeException e) {
                log.warn("[ai] 附件 {} 的上一版 AI 文档 {} 清理失败（它会成为孤儿切片，"
                        + "可手工 delete_by_query doc_id）：{}", attachmentId, staleDocId, e.getMessage());
            }
        }

        // 先把附件标记为「解析中」：前端附件列表立刻能看到标签变化，
        // 不必等第一次对账（对账最短也要等用户下次轮询）
        updateAttachmentIndex(att.getId(), AiScopeResolver.STATUS_PARSING, null, null);

        try (InputStream raw = attachmentStorage.open(att.getFilePath())) {
            // 边推边算 sha1：不为了拿指纹把 500MB 的文件读两遍，也不整份读进内存
            DigestInputStream in = AiPipelineKeys.sha1Stream(raw);
            Map<String, Object> submitted = ai.submitParse(
                    att.getFileName(), AiServiceClient.contentTypeOf(att.getFileName()), in,
                    // run_id 必须在这里给：AI 侧的五阶段/产物/终态上报只认 run-<taskId>，
                    // 自建 id 会被主系统 400 拒收（随后被 best-effort 吞掉 ⇒ 任务流一片空白）。
                    // attachment_id 是 AI 侧 doc_id 的归属维度：不传就会退化成"纯内容哈希"，
                    // 同一份文件挂两个附件时会共用文档，删一条连带清掉另一条的索引。
                    AiPipelineKeys.runIdOf(task.getId()), task.getProjectId(), att.getId());
            task.setContentHash(AiPipelineKeys.digestHex(in));
            task.setAiTaskId(AiJson.nullableText(submitted, "task_id"));
            task.setStatus(translateStatus(AiJson.text(submitted, "status")));
            task.setProgress((int) Math.round(AiJson.doubleValue(submitted, "percent", 0.0)));
            // doc_id 一般要等解析完成才有；有的实现会先给占位，有就存下来
            task.setDocId(AiJson.nullableText(submitted, "doc_id"));
            taskMapper.updateById(task);
            logTrigger(task.getProjectId(), action,
                    "触发 AI 解析附件「" + att.getFileName() + "」(taskId=" + task.getId() + ")", operatorUserId);
        } catch (RuntimeException e) {
            // 提交失败必须落状态：否则任务永远停在 QUEUED，用户看不到失败原因也没法重试
            markSubmitFailed(task, att, e);
            throw e;
        } catch (Exception e) {
            // 打不开附件文件（被删/存储不可达）也走同一条失败路径
            markSubmitFailed(task, att, e);
            throw new BizException(500, "读取附件内容失败：" + e.getMessage());
        }

        // 文件已经交到 AI 手里了：登记"这次任务归属谁"（§4.4.1 的 T1 事件 + T2 领取）。
        // 用的是与 AI 侧 claim 完全同一把锁（status=QUEUED + 租约未被占用，受影响行数=1 才算领到），
        // 所以 AI 侧来 claim 时领不到这一行 —— 这就是"推送模式与拉取模式互斥"的落点。
        // 失败不吞：同一事务内回滚（任务行一起回滚），宁可让用户看到 500 重试一次，
        // 也不要留下"AI 在跑、主系统没有任务记录"的静默错位。
        pipeline.recordSubmit(task, action);
        pipeline.registerPushedClaim(task);
        return task;
    }

    /**
     * 写解析触发的操作留痕。
     *
     * <p>手动触发走 {@code AuthContext}（原行为不变）；自动触发发生在后台线程，
     * 必须把上传者 id 显式带进来，否则日志的操作人为空、审计查不到"谁传的这份附件"。
     */
    private void logTrigger(Long projectId, String action, String detail, Long operatorUserId) {
        if (operatorUserId == null) {
            operationLogService.log("PROJECT", projectId, "AI_" + action, detail);
            return;
        }
        operationLogService.log("PROJECT", projectId, "AI_" + action, detail,
                operatorUserId, "系统（上传后自动解析）");
    }

    private void markSubmitFailed(AttachmentAiTask task, Attachment att, Exception e) {
        String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        task.setStatus(AttachmentAiTask.FAILED);
        task.setProgress(0);
        task.setErrorMsg(AiJson.truncate(msg, 500));
        taskMapper.updateById(task);
        updateAttachmentIndex(att.getId(), AiScopeResolver.STATUS_FAILED, null, null);
        log.warn("[ai] 提交解析失败 attachmentId={} reason={}", att.getId(), msg);
    }

    // ══════════════════════════════════════════════════════════════════
    // 查询（读）
    // ══════════════════════════════════════════════════════════════════

    /** §9 #4 任务列表（按项目 / 状态过滤 + 分页 + 回源对账）。 */
    public AiPageVO<AiTaskVO> list(String status, Long projectId, int page, int size) {
        syncPendingTasks();

        LambdaQueryWrapper<AttachmentAiTask> qw = new LambdaQueryWrapper<AttachmentAiTask>()
                .orderByDesc(AttachmentAiTask::getId);
        if (StringUtils.hasText(status)) {
            qw.eq(AttachmentAiTask::getStatus, status.trim().toUpperCase());
        }
        if (projectId != null) {
            qw.eq(AttachmentAiTask::getProjectId, projectId);
        }
        List<AttachmentAiTask> all = taskMapper.selectList(qw);
        // 一次批量补齐项目名：任务表冗余了 project_id 但没有项目名，
        // 前端任务队列要显示「所属项目」，逐条查库就是 N+1
        Map<Long, String> projectNames = scopeResolver.projectNames(
                all.stream().map(AttachmentAiTask::getProjectId).filter(Objects::nonNull).collect(java.util.stream.Collectors.toSet()));
        return AiPageVO.of(all.size(),
                slice(all, page, size).stream().map(t -> toVO(t, projectNames)).toList());
    }

    /** §9 #5 任务详情（回源对账该任务）。 */
    public AiTaskVO get(Long taskId) {
        AttachmentAiTask task = taskMapper.selectById(taskId);
        if (task == null) {
            throw new BizException(404, "解析任务不存在");
        }
        syncOne(task);
        Map<Long, String> projectNames = scopeResolver.projectNames(
                task.getProjectId() == null ? List.of() : List.of(task.getProjectId()));
        return toVO(task, projectNames);
    }

    /**
     * §9 #8 附件解析状态（批量，上限 200，逗号分隔由 controller 解析）。
     *
     * <p>进度只在「解析中」时给出：结束的任务给 progress=100/null 都会让人误以为还在跑，
     * 所以非解析中一律 null（前端按状态渲染标签，不需要进度）。
     */
    public List<AiAttachmentStatusVO> attachmentStatus(List<Long> attachmentIds) {
        List<Attachment> attachments = scopeResolver.requireAccessibleAll(attachmentIds);
        Map<Long, AttachmentAiTask> latest = scopeResolver.latestTaskByAttachment(
                attachments.stream().map(Attachment::getId).toList());

        List<AiAttachmentStatusVO> out = new ArrayList<>();
        for (Attachment a : attachments) {
            AiAttachmentStatusVO vo = new AiAttachmentStatusVO();
            vo.setAttachmentId(a.getId());
            vo.setIndexStatus(a.getAiIndexStatus());
            vo.setDocId(a.getAiDocId());
            AttachmentAiTask task = latest.get(a.getId());
            if (task != null) {
                if (task.pending()) {
                    vo.setProgress(task.getProgress());
                }
                if (AiScopeResolver.STATUS_FAILED.equals(a.getAiIndexStatus())) {
                    vo.setError(task.getErrorMsg());
                }
            }
            out.add(vo);
        }
        return out;
    }

    /** 附件 id → 最新一条解析任务（文档列表补失败原因用）。 */
    public Map<Long, AttachmentAiTask> latestTaskByAttachment(List<Long> attachmentIds) {
        return scopeResolver.latestTaskByAttachment(attachmentIds);
    }

    /**
     * 未结束任务的回源对账（**扇出所有实例** + 一次批量回写）。
     *
     * <p>失败只记日志不抛错：读接口要的是「尽量新的状态」，拿不到就用旧的。
     *
     * <p>两处 MS2 加固：
     * <ul>
     *   <li><b>扇出</b>：AI 服务的任务列表只保留本进程最近 100 条，双副本时另一台的任务
     *       在主调实例的列表里根本不存在——只问一台会把正常任务判死（缺陷 A）；</li>
     *   <li><b>顺带回收过期租约</b>：这个方法在"用户打开任务列表/详情"时被调用，是天然巡检点。
     *       不给回收加定时任务（既有注释已明确：定时回收会把仍在解析的行提前放回 → 二次解析）。</li>
     * </ul>
     */
    public void syncPendingTasks() {
        if (!props.isEnabled()) {
            return;
        }
        // 缺陷 C：租约到期回收（幂等、内部有并发保护；失败只记日志）
        try {
            pipeline.reclaimStaleClaims();
        } catch (RuntimeException e) {
            log.warn("[ai] 过期租约回收跳过：{}", e.getMessage());
        }

        List<AttachmentAiTask> pending = taskMapper.selectList(new LambdaQueryWrapper<AttachmentAiTask>()
                .in(AttachmentAiTask::getStatus, AttachmentAiTask.QUEUED, AttachmentAiTask.RUNNING)
                .isNotNull(AttachmentAiTask::getAiTaskId));
        if (pending.isEmpty()) {
            return;
        }
        AiServiceClient.TaskFanout fanout;
        try {
            fanout = ai.listTasksAcross();
        } catch (RuntimeException e) {
            log.warn("[ai] 任务对账跳过（AI 服务不可用）：{}", e.getMessage());
            return;
        }
        if (!fanout.allResponded()) {
            // 有实例没答复 ≠ 任务不存在。这一轮只更新"确实查到了"的，查不到的保持原状。
            log.debug("[ai] 任务对账部分完成：{} 台中有 {} 台未答复，缺任务的保持原状",
                    fanout.instances().size(), fanout.unreachable().size());
        }
        for (AttachmentAiTask task : pending) {
            applyRemote(task, fanout.tasks().get(task.getAiTaskId()), fanout.allResponded());
        }
    }

    /** 单任务对账（详情接口用；只查一个任务，失败同样不抛错）。 */
    private void syncOne(AttachmentAiTask task) {
        if (!props.isEnabled() || !task.pending() || !StringUtils.hasText(task.getAiTaskId())) {
            return;
        }
        try {
            AiServiceClient.TaskLookup lookup = ai.getTaskAcross(task.getAiTaskId());
            applyRemote(task, lookup.task(), lookup.allResponded());
        } catch (RuntimeException e) {
            log.warn("[ai] 任务 {} 对账跳过：{}", task.getId(), e.getMessage());
        }
    }

    /**
     * 把 AI 服务的一条任务状态写回本地（并同步附件索引状态）。
     *
     * @param confirmedAbsent 是否**已确认**所有实例都没有这条记录。只有在 true 时
     *                        "查不到"才等于"任务不存在"；false 时必须保持原状——
     *                        双副本下"有一台没答复"被当成"不存在"，就是把正常任务判死。
     */
    private void applyRemote(AttachmentAiTask task, Map<String, Object> remote, boolean confirmedAbsent) {
        if (remote == null || remote.isEmpty()) {
            if (!confirmedAbsent) {
                // 有实例不可达/被摘除：本轮不判定，等下一轮对账
                return;
            }
            // 所有实例都应答且都没有这条任务（AI 侧只保留最近 100 条）：不能永远挂在 RUNNING
            if (task.pending()) {
                task.setStatus(AttachmentAiTask.FAILED);
                task.setErrorMsg("AI 服务（全部实例）已无该任务记录（可能已重启或记录被清理），请重试解析");
                taskMapper.updateById(task);
                updateAttachmentIndex(task.getAttachmentId(), AiScopeResolver.STATUS_FAILED, null, null);
            }
            return;
        }
        String status = translateStatus(AiJson.text(remote, "status"));
        int progress = (int) Math.round(AiJson.doubleValue(remote, "percent", task.getProgress() == null ? 0 : task.getProgress()));
        // 走到终态就别再沿用上一次对账到的中间值：AI 侧 DONE 的 percent 恒为 100，
        // 但它没带 percent 时上面会回落成"上一次的值"（88），终态却已经变了 ⇒ 落库变成假数据。
        if (AttachmentAiTask.DONE.equals(status) || AttachmentAiTask.PARTIAL.equals(status)) {
            progress = 100;
        }
        String docId = AiJson.nullableText(remote, "doc_id");
        String error = AiJson.nullableText(remote, "error");

        boolean changed = !Objects.equals(status, task.getStatus())
                || !Objects.equals(progress, task.getProgress())
                || !Objects.equals(docId, task.getDocId())
                || !Objects.equals(error, task.getErrorMsg());
        if (!changed) {
            return;
        }
        task.setStatus(status);
        task.setProgress(progress);
        task.setDocId(docId);
        task.setErrorMsg(AiJson.truncate(error, 500));
        taskMapper.updateById(task);

        // 状态 → 附件索引状态：DONE/READY 才把 doc_id 落下来（前端据此判断"能不能问答"）
        switch (status) {
            case AttachmentAiTask.DONE -> updateAttachmentIndex(task.getAttachmentId(),
                    docId == null ? AiScopeResolver.STATUS_FAILED : AiScopeResolver.STATUS_READY,
                    docId, LocalDateTime.now());
            case AttachmentAiTask.FAILED -> updateAttachmentIndex(task.getAttachmentId(),
                    AiScopeResolver.STATUS_FAILED, null, null);
            case AttachmentAiTask.RUNNING -> updateAttachmentIndex(task.getAttachmentId(),
                    AiScopeResolver.STATUS_PARSING, null, null);
            default -> {
                // QUEUED 不动附件状态：此刻前端应显示"未解析"，等真正开始跑再变
            }
        }
    }

    /**
     * 回写 attachment 的 AI 索引列。
     *
     * <p>实现搬到了 {@link AiAttachmentIndexWriter}：流水线终态回调（{@code AiPipelineReportService.finish}）
     * 也要写同一组列，两处各写一份 SQL 迟早漂移（例如一边忘了把 doc_id 置回 NULL）。
     * 这里保留同名私有方法，只是为了不改动本类里既有的 5 处调用点。
     */
    private void updateAttachmentIndex(Long attachmentId, String status, String docId, LocalDateTime indexedAt) {
        indexWriter.write(attachmentId, status, docId, indexedAt);
    }

    private AiTaskVO toVO(AttachmentAiTask t) {
        return toVO(t, Map.of());
    }

    /** @param projectNames 预取的项目名（批量查一次，避免列表里 N+1 查库） */
    private AiTaskVO toVO(AttachmentAiTask t, Map<Long, String> projectNames) {
        AiTaskVO vo = new AiTaskVO();
        vo.setTaskId(t.getId());
        vo.setAttachmentId(t.getAttachmentId());
        vo.setFilename(t.getFilename());
        vo.setProjectId(t.getProjectId());
        vo.setProjectName(t.getProjectId() == null ? null : projectNames.get(t.getProjectId()));
        vo.setStatus(t.getStatus());
        vo.setProgress(visibleProgress(t));
        vo.setDocId(t.getDocId());
        vo.setError(t.getErrorMsg());
        vo.setCreatedAt(t.getCreateTime() == null ? null : TS.format(t.getCreateTime()));
        vo.setUpdatedAt(t.getUpdateTime() == null ? null : TS.format(t.getUpdateTime()));
        // V15 的任务流字段（只增）：任务队列那一行直接显示"卡在哪一步、多久"
        vo.setTaskType(t.getTaskType());
        vo.setStageKey(t.getStageKey());
        vo.setStage(t.getStage());
        vo.setStageDone(t.getStageDone());
        vo.setStageTotal(t.getStageTotal());
        vo.setElapsedMs(t.getElapsedMs());
        vo.setAttempts(t.getAttempts());
        return vo;
    }

    /**
     * 对外暴露的进度：只有"还在跑"的任务才给百分比。
     *
     * <p>为什么不直接透出 {@code progress} 列：库里存在一批"已完成但留着中间值"的存量行
     * （历史缺陷见 {@code AiPipelineReportService#finish}：终态 UPDATE 没写 progress），
     * 原样透出会让任务队列在「已完成」那一行显示 88%，看着像卡住。
     * 这里做一次读取侧归一，历史脏数据不需要写脚本刷库。
     *
     * <p>失败/取消/重试耗尽一律 null：诊断要看 {@code stage} + {@code stage_done} + {@code error}，
     * 一个停在 37% 的数字既不准确也没有意义。
     */
    private static Integer visibleProgress(AttachmentAiTask t) {
        if (t.pending()) {
            return t.getProgress();
        }
        return AttachmentAiTask.DONE.equals(t.getStatus()) || AttachmentAiTask.PARTIAL.equals(t.getStatus())
                ? Integer.valueOf(100) : null;
    }

    private void requireEnabled() {
        if (!props.isEnabled()) {
            throw new BizException(503, props.disabledReason() + "，无法触发解析");
        }
    }

    /**
     * AI 服务任务状态 → §9 枚举。
     *
     * <p>{@code PARSING → RUNNING}（前端枚举里没有 PARSING）、
     * {@code CANCELLED → FAILED}（P0 前端只有四个状态，取消不是独立标签）；
     * 未知值一律当 QUEUED（宁可显示"排队中"也不要显示一个前端不认识的状态导致标签空白）。
     */
    public static String translateStatus(String aiStatus) {
        if (aiStatus == null) {
            return AttachmentAiTask.QUEUED;
        }
        return switch (aiStatus.trim().toUpperCase()) {
            case "PARSING", "RUNNING" -> AttachmentAiTask.RUNNING;
            case "DONE" -> AttachmentAiTask.DONE;
            case "FAILED", "CANCELLED" -> AttachmentAiTask.FAILED;
            default -> AttachmentAiTask.QUEUED;
        };
    }

    /** 取第 page 页（1 起）；越界返回空列表而不是报错（列表页刷新时常见）。 */
    private static <T> List<T> slice(List<T> all, int page, int size) {
        int p = Math.max(1, page);
        int s = Math.min(Math.max(1, size), 200);
        int from = (p - 1) * s;
        if (from >= all.size()) {
            return List.of();
        }
        return all.subList(from, Math.min(from + s, all.size()));
    }

    /**
     * 服务启动时清理「残留」任务（缺陷 B 加固后的版本）。
     *
     * <p><b>改造前的写法是错的</b>：它无条件把全部 {@code QUEUED/RUNNING} 标失败，
     * 文案"主系统重启，解析任务状态无法确认"。但主系统重启 ≠ AI 重启——
     * AI 在另一台机器上，任务还在跑。滚动发版时先重启的那台会把另一台正在跑的任务全部判死，
     * 随后 AI 的 finish 上报又把它改回来，状态在 {@code FAILED ↔ DONE} 之间反复横跳。
     *
     * <p>现在的范围只有两类（别的节点持有的一律不动）：
     * <ol>
     *   <li>{@code claimed_by = 本节点}：同一进程内的残留（正常不会出现，属兜底）；</li>
     *   <li>{@code claimed_by IS NULL}：V15 之前的历史行，或登记租约时失败的行——没有任何
     *       "谁在跑"的信息，只能保守标失败并提示重试。</li>
     * </ol>
     *
     * <p>⚠️ 本节点标识含 <b>PID</b>，重启后必然变 ⇒ 重启前登记的行匹配不上新 id。
     * 这是刻意的：它们由<b>租约过期回收</b>（{@code reclaimStaleClaims}）与
     * <b>扇出对账</b>兜底，而不是靠"重启就全杀"——那条路正是缺陷 B 的成因。
     *
     * <p>由 {@code AiTaskRecoveryRunner} 调用，不在这里用 {@code @PostConstruct}：
     * 构造期写库会在测试/上下文初始化阶段触发不必要的 SQL。
     */
    public void markInterruptedAsFailed() {
        String self = pipeline.nodeId();
        List<AttachmentAiTask> stale = taskMapper.selectList(new LambdaQueryWrapper<AttachmentAiTask>()
                .in(AttachmentAiTask::getStatus, AttachmentAiTask.QUEUED, AttachmentAiTask.RUNNING)
                .and(w -> w.eq(AttachmentAiTask::getClaimedBy, self).or().isNull(AttachmentAiTask::getClaimedBy)));
        for (AttachmentAiTask t : stale) {
            t.setStatus(AttachmentAiTask.FAILED);
            t.setErrorMsg("解析任务在服务重启时未完成（无节点持有），请重试");
            taskMapper.updateById(t);
            updateAttachmentIndex(t.getAttachmentId(), AiScopeResolver.STATUS_FAILED, null, null);
        }
        if (!stale.isEmpty()) {
            log.info("[ai] 已将 {} 条无主的残留解析任务标记为失败（节点 {}；有别节点租约的任务保持不动）",
                    stale.size(), self);
        }
    }
}
