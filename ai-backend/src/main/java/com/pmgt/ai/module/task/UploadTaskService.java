package com.pmgt.ai.module.task;

import com.pmgt.ai.common.config.AiSettings;
import com.pmgt.ai.common.gate.GateChannel;
import com.pmgt.ai.common.gate.GateResult;
import com.pmgt.ai.common.gate.PipelineGate;
import com.pmgt.ai.common.util.ProgressFn;
import com.pmgt.ai.common.web.ApiException;
import com.pmgt.ai.module.clean.CleanContext;
import com.pmgt.ai.module.clean.CleanResult;
import com.pmgt.ai.module.clean.RuleBasedTextCleaner;
import com.pmgt.ai.module.clean.TextCleaner;
import com.pmgt.ai.module.doc.DocumentText;
import com.pmgt.ai.module.doc.DocumentReader;
import com.pmgt.ai.module.ocr.PdfInfo;
import com.pmgt.ai.module.ocr.PdfReader;
import com.pmgt.ai.module.pipeline.ArtifactType;
import com.pmgt.ai.module.pipeline.PipelineReporter;
import com.pmgt.ai.module.pipeline.PipelineRev;
import com.pmgt.ai.module.pipeline.RunContext;
import com.pmgt.ai.module.pipeline.StageKey;
import com.pmgt.ai.module.retrieval.DocIndexer;
import com.pmgt.ai.module.store.DocRepository;
import com.pmgt.ai.module.store.DocStore;
import com.pmgt.ai.module.store.StoredDoc;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 上传解析任务：登记 → 后台解析 → 前端轮询。
 *
 * <p>两条与 Python 版一致的行为（都是踩过坑才定的）：
 * <ol>
 *   <li><b>先返回、后解析</b>：同步解析必超时（axios 30s + nginx 60s + 存储客户端 60s 三层叠加）；</li>
 *   <li><b>进度按阶段加权</b>：识别阶段占 0.20~0.97，避免长任务"看起来卡死"。</li>
 * </ol>
 *
 * <p><b>任务状态只存内存</b>（无状态化 C 项）：本 Map 是"本进程正在跑什么"的实时视图，
 * 事实源是主系统的 {@code attachment_ai_task}（按 run_id 对账）。重启后列表为空是预期行为，
 * 由主系统判定并允许重试——详见下面字段区的注释。内存里只保留最近
 * {@value #MAX_TASKS_KEPT} 条（先淘汰已结束的），避免长跑进程无限增长。
 *
 * <h2>本批新增：L1 准入 + 五阶段上报（设计 §4/§5）</h2>
 * <ul>
 *   <li><b>准入</b>：{@link #submit} 先向 L1 {@link PipelineGate} 要一个 {@code BATCH.PARSE} permit
 *       （<b>只试一次，不等</b>——HTTP 接口必须马上给结论，不能把 Tomcat 线程挂在队列上）。
 *       拿不到就<b>诚实失败</b>：429 + 深度/上限/原因，任务标 FAILED、临时文件清掉
 *       （"0 条永久 QUEUED、0 个 work/tmp 残留"的既有纪律不变）。
 *       permit <b>由任务线程在整个任务期间持有</b>（硬规则 H1），任务结束/取消/失败时在
 *       {@code finally} 里归还；取消是协作式的（阶段边界生效），但 permit 的归还<b>立即发生</b>。</li>
 *   <li><b>上报</b>：{@code PARSE / CLEAN(SKIPPED) / CHUNK / EMBED / INDEX} 五个阶段边界回调主系统
 *       （{@link PipelineReporter}）。上报<b>best-effort</b>：失败只 WARN + 计数，绝不影响解析结果；
 *       <b>只有终态</b>会重试。</li>
 * </ul>
 */
@Slf4j
@Service
public class UploadTaskService {

    public static final int MAX_TASKS_KEPT = 100;

    private final AiSettings settings;
    private final DocumentReader documentReader;
    private final PdfReader pdfReader;
    private final DocStore docStore;
    private final DocIndexer docIndexer;
    private final ThreadPoolTaskExecutor uploadTaskExecutor;
    /** L1 业务闸门（可为 null = 测试里的"只有 L2"装配；生产恒为非空）。 */
    private final PipelineGate gate;
    /** 阶段上报（可为 null = 测试里不接上报）。 */
    private final PipelineReporter reporter;
    /**
     * 清洗器（设计 §3.3）。
     *
     * <p>为什么在构造期建、而不是 Spring 注入一个 Bean：清洗器是 {@code AiSettings} 的<b>纯函数投影</b>
     * （规则/阈值抄成不可变快照），谁拿同一份配置建出来的都等价；
     * 这样既不用改 {@code DocIndexer}/{@code RetrievalService}/{@code ReindexService} 的构造签名
     * （它们各自也按同一份配置建一个），又保证全进程只有一个口径。
     */
    private final TextCleaner cleaner;

    /**
     * 文档库统一入口（无状态化 A 项，2026-11-04）：<b>setter 注入</b>而不用改构造签名——
     * 单测的既有装配（手工 new、不接 OS）不该被迫感知 OS 回源层；生产路径由 Spring 注入，
     * 测试里不设置时 {@code persistToOs} 为空操作（与"未配置集群"行为一致）。
     */
    private DocRepository docRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setDocRepository(DocRepository docRepository) {
        this.docRepository = docRepository;
    }

    /**
     * 过滤元数据的写入通道（无状态化补漏，2026-11-05）。
     *
     * <p>同样用 <b>setter 注入 + 可空</b>：单测里不接它时行为退回"没有元数据"，
     * 与改造前一致；生产路径由 Spring 注入，解析完成时在保存点自证元数据。
     * 不写它的后果见 {@link #recordDocMeta}。
     */
    private com.pmgt.ai.module.retrieval.DocMetaStore docMetaStore;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setDocMetaStore(com.pmgt.ai.module.retrieval.DocMetaStore docMetaStore) {
        this.docMetaStore = docMetaStore;
    }

    // ── 任务状态：**只存内存**（无状态化 C 项，2026-11-05）────────────────
    //
    // 这里以前把任务列表落盘到 work/tasks.json，并带一个 @PostConstruct 把上次残留的
    // QUEUED/PARSING 标成 FAILED。单副本时代它很合理，双副本之后变成三个真问题
    // （注意：work/ 是**每台机器各自的 bind mount**（AI_WORK_DIR=./work），并不是共享卷，
    //   两台副本各有一份"只含本机任务"的文件——所以问题不是互相覆盖，而是**局部冒充全局**）：
    //   1. **跨副本必然缺一半**：B 机查任务只读自己那份文件，A 机跑的任务永远不出现。
    //      真正的全局视图只能由主系统扇出（AiServiceClient#listTasksAcross + 三态 unreachable）。
    //   2. **重启后拿陈旧快照当现状**：进程重启读回的是崩溃前的快照，
    //      里面可能有早已被主系统判 FAILED / 已重试过的任务 ⇒ 前端冒出"幽灵任务"，
    //      且与主系统 attachment_ai_task 的口径打架（同一任务两个状态）。
    //   3. **热路径磁盘写**：persist() 在每一次进度回调里都会序列化整份任务列表，
    //      3000 个切片的向量化阶段能触发上百次全量写，纯属自伤。
    //
    // 现在的口径：**主系统的 attachment_ai_task 是任务的事实源**（它按 run_id 对账、
    // 已经有 syncPendingTasks 兜底），AI 侧这份 Map 只是"本进程正在跑什么"的实时视图。
    // 因此：重启后任务列表为空是**正确**的——主系统查不到会判失败并允许重试，
    // 而不是被一份过期的本地快照误导。

    private final Map<String, UploadTask> tasks = new ConcurrentHashMap<>();

    /**
     * 任务的 L1 permit（任务开始时放入、结束/取消/失败时在 {@code finally} 归还）。
     *
     * <p>为什么不在提交后立刻 release：permit 必须覆盖<b>整个任务期间</b>（H1）——
     * 若提交完就还，L1 就退化成"一个瞬时开关"，批量并发会重新变成无界。
     */
    private final Map<String, GateResult> permits = new ConcurrentHashMap<>();

    /** 每个任务的上报上下文（取消时需要它补一条 CANCELLED 并交还 MDC）。 */
    private final Map<String, RunContext> runContexts = new ConcurrentHashMap<>();

    /** 队列满被拒的次数（P0-4：拒绝要可见，不能只体现在日志里）。 */
    private final Counter rejected;

    public UploadTaskService(AiSettings settings, DocumentReader documentReader,
                             PdfReader pdfReader, DocStore docStore, DocIndexer docIndexer,
                             ThreadPoolTaskExecutor uploadTaskExecutor, MeterRegistry registry) {
        this(settings, documentReader, pdfReader, docStore, docIndexer, uploadTaskExecutor, registry,
                null, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public UploadTaskService(AiSettings settings, DocumentReader documentReader,
                             PdfReader pdfReader, DocStore docStore, DocIndexer docIndexer,
                             ThreadPoolTaskExecutor uploadTaskExecutor, MeterRegistry registry,
                             PipelineGate gate, PipelineReporter reporter) {
        this.settings = settings;
        this.documentReader = documentReader;
        this.pdfReader = pdfReader;
        this.docStore = docStore;
        this.docIndexer = docIndexer;
        this.uploadTaskExecutor = uploadTaskExecutor;
        this.gate = gate;
        this.reporter = reporter;
        this.cleaner = new RuleBasedTextCleaner(settings);
        MeterRegistry meters = registry == null ? new SimpleMeterRegistry() : registry;
        this.rejected = Counter.builder("ai.upload.rejected")
                .description("因解析队列已满被拒绝的上传任务数（诚实失败：任务标 FAILED 并清临时文件）")
                .register(meters);
        // 队列深度 / 在途数（P0-6）：运维不用看日志就能回答"解析为什么排队"
        Gauge.builder("ai.upload.queue.depth", uploadTaskExecutor,
                        executor -> executor.getThreadPoolExecutor().getQueue().size())
                .description("解析任务排队数").register(meters);
        Gauge.builder("ai.upload.inflight", uploadTaskExecutor,
                        executor -> executor.getThreadPoolExecutor().getActiveCount())
                .description("解析任务在途数").register(meters);
    }

    // ── 对外 ───────────────────────────────────────────────────────

    public UploadTask submit(Path tmpPath, String filename, long sizeBytes, Integer dpi) {
        return submit(tmpPath, filename, sizeBytes, dpi, null, null);
    }

    /**
     * 登记任务并立即返回；解析在后台线程里跑（由 AsyncConfig 的线程池承载）。
     *
     * <h2>两层准入，缺一不可</h2>
     * <ol>
     *   <li><b>L1 业务闸门</b>（本方法内）：{@code BATCH.PARSE} 通道的 permit。
     *       <b>只试一次（waitMs=0）</b>：上传是 HTTP 接口，必须立刻给结论，
     *       不能像批量内部那样挂在队列上等 60s（那会把 Tomcat 线程一起挂住）。
     *       拿不到 ⇒ 429 + 深度/上限/原因 + 任务标 FAILED + 清临时文件
     *       （<b>诚实失败</b>：绝不出现"接受了但永远不跑"）。</li>
     *   <li><b>线程池队列</b>（{@code uploadTaskExecutor}，现状 4 线程 + 队列 100）：
     *       保底。L1 的队列上限与它对齐（默认 100），所以正常路径上不会再被它拒；
     *       真被拒（例如配置不一致）也走同一套诚实失败。</li>
     * </ol>
     *
     * <p>拿到的 L1 permit <b>不在这里归还</b>：它由任务线程在整个任务期间持有（H1），
     * 在 {@link #run} 的 {@code finally} 里归还。
     *
     * @param projectId 项目 id（按项目公平调度的维度；可空）
     * @param taskKey   主系统给的幂等键（可空；本批由 AI 侧按 {@code sha1(内容)+pipeline_rev} 自算）
     */
    public UploadTask submit(Path tmpPath, String filename, long sizeBytes, Integer dpi, String projectId,
                             String taskKey) {
        return submit(tmpPath, filename, sizeBytes, dpi, projectId, taskKey, null);
    }

    /**
     * 带主系统 {@code run_id} 的提交（<b>生产路径</b>）。
     *
     * <p>为什么 run_id 必须由主系统给：阶段/产物/终态接口只认 {@code run-<taskId>}
     * （{@code AiPipelineRunLookup}），AI 侧自建 {@code upload-<uuid>} 会被 400 拒收；
     * 而 400 是 best-effort 吞掉的，结果就是"任务跑完了、任务流一片空白"——静默且难查。
     * 所以宁可在这里明确跳过上报并 WARN，也不发注定被拒的请求。
     */
    public UploadTask submit(Path tmpPath, String filename, long sizeBytes, Integer dpi, String projectId,
                             String taskKey, String runId) {
        return submit(tmpPath, filename, sizeBytes, dpi, projectId, taskKey, runId, null);
    }

    /**
     * 生产路径的完整提交（多了 {@code attachmentId}）。
     *
     * <p>为什么要把附件 id 一路带进来而不是在 AI 侧"想办法推断"：它是 doc_id 的归属维度。
     * doc_id 若只由内容哈希决定，同一份文件挂到两个附件上会共用同一个文档，
     * 删其中一条会把另一条的切片一起删掉（详见 {@link PipelineRev#docIdOf(String, String)}）。
     * AI 侧看不到主系统的附件表，所以这个事实必须由调用方显式传下来。
     */
    public UploadTask submit(Path tmpPath, String filename, long sizeBytes, Integer dpi, String projectId,
                             String taskKey, String runId, String attachmentId) {
        UploadTask task = new UploadTask();
        task.setTaskId(UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        task.setRunId(runId == null ? "" : runId.strip());
        task.setAttachmentId(attachmentId == null ? "" : attachmentId.strip());
        task.setFilename(filename);
        task.setSizeBytes(sizeBytes);
        task.setDpi(dpi);
        task.setTmpPath(tmpPath.toString());
        tasks.put(task.getTaskId(), task);
        trim();

        // ── L1 预检（提交线程只判断，不占许可；真正的 permit 由任务线程持有）──
        // 为什么不在提交线程拿 permit：L1 permit 必须由**持牌干活的那个线程**持有，
        // 否则 H1 守卫（ModelRegistry）在任务线程里看不到 L1 permit、会误报违规；
        // 且"提交线程拿牌、任务线程干活"等于 permit 与执行者分离，取消/超时都说不清谁归还。
        GateResult admission = null;
        if (gate != null) {
            admission = gate.probe(GateChannel.BATCH_PARSE, projectId);
            if (!admission.admitted()) {
                return rejectTask(task, tmpPath, filename, admission.describe(), admission);
            }
        }

        try {
            // 显式提交到线程池（不用 @Async：类内自调用走不到代理，会变成同步执行）
            uploadTaskExecutor.execute(() -> run(task.getTaskId(), dpi, projectId, taskKey));
        } catch (TaskRejectedException e) {
            String reason = "解析队列已满（当前排队 " + queueDepth() + "/" + queueCapacity()
                    + "），任务未被执行，请稍后重试（或等待在途解析完成）。文件已清理，不会留下半成品。";
            return rejectTask(task, tmpPath, filename, reason, null);
        }
        return task;
    }

    /** 诚实失败：429 + 任务标 FAILED + 清临时文件 + 归还 permit（绝不能留永久 QUEUED）。 */
    private UploadTask rejectTask(UploadTask task, Path tmpPath, String filename, String reason,
                                 GateResult admission) {
        rejected.increment();
        if (admission == null) {
            log.warn("解析队列已满，任务 {}（{}）被拒绝：{}", task.getTaskId(), filename, reason);
        } else {
            log.warn("L1 拒绝解析任务 {}（{}）：{}", task.getTaskId(), filename, reason);
        }
        task.setStatus("FAILED");
        task.setFinishedAt(UploadTask.timestamp());
        task.setStageKey("receive");
        task.setStage("已拒绝");
        task.setError(reason);
        task.setTmpPath("");
        deleteQuietly(tmpPath);
        throw ApiException.queueFull(reason);
    }

    /** 当前排队数（{@code ai.upload.queue.depth} 的同一个口径）。 */
    public int queueDepth() {
        try {
            return uploadTaskExecutor.getThreadPoolExecutor().getQueue().size();
        } catch (Exception e) {
            return -1;
        }
    }

    /** 队列容量（{@code AsyncConfig} 里配的 100）。 */
    public int queueCapacity() {
        try {
            return uploadTaskExecutor.getThreadPoolExecutor().getQueue().remainingCapacity() + queueDepth();
        } catch (Exception e) {
            return -1;
        }
    }

    public List<Map<String, Object>> list() {
        return tasks.values().stream()
                .sorted(Comparator.comparing(UploadTask::getCreatedAt).reversed())
                .map(UploadTask::toBrief)
                .toList();
    }

    /**
     * 内存上限：超过 {@value #MAX_TASKS_KEPT} 条时淘汰<b>最旧的已结束任务</b>。
     *
     * <p>以前这件事由"落盘时只写最近 100 条"顺带完成；改成内存后必须显式做，
     * 否则长跑进程的任务表只增不减（每条还带着 pages/checks 明细，是真实的内存增长）。
     * 唯一不能碰的是 QUEUED/PARSING：它还在被任务线程写入，删掉会让前端"任务消失"。
     */
    private void trim() {
        if (tasks.size() <= MAX_TASKS_KEPT) {
            return;
        }
        List<UploadTask> evictable = tasks.values().stream()
                .filter(t -> !"QUEUED".equals(t.getStatus()) && !"PARSING".equals(t.getStatus()))
                .sorted(Comparator.comparing(UploadTask::getCreatedAt))
                .toList();
        for (UploadTask task : evictable) {
            if (tasks.size() <= MAX_TASKS_KEPT) {
                break;
            }
            tasks.remove(task.getTaskId());
        }
    }

    public UploadTask get(String taskId) {
        return tasks.get(taskId);
    }

    /**
     * 取消：只有未结束的任务可取消；标记后由进度回调抛异常中断解析。
     *
     * <p><b>协作式</b>（设计 §5.2 抢占表最后一行）：取消位在<b>阶段/页边界</b>生效；
     * 但 permit 与指标<b>立即回落</b>——取消时立刻把 L1 permit 还给闸门，
     * 并按已完成的阶段补一条 {@code CANCELLED} 阶段行与终态 {@code CANCELLED}。
     * 正在跑的模型调用（L2）会自然结束（平台侧不支持我们的取消协议），
     * 它的 permit 由该调用的 {@code finally} 归还。
     */
    public boolean cancel(String taskId) {
        UploadTask task = tasks.get(taskId);
        if (task == null || isFinished(task)) {
            return false;
        }
        task.setCancelRequested(true);
        releasePermit(taskId);
        RunContext run = runContexts.get(taskId);
        if (run != null) {
            run.stageCancelled(StageKey.PARSE, "用户取消：permit 已立即归还，解析在下一个阶段/页边界停止");
            run.finish("CANCELLED", "已被用户取消");
        }
        return true;
    }

    /** 移除记录：未结束的拒绝（先取消，避免"任务还在跑但记录没了"）。 */
    public boolean remove(String taskId) {
        UploadTask task = tasks.get(taskId);
        if (task == null || !isFinished(task)) {
            return false;
        }
        tasks.remove(taskId);
        releasePermit(taskId);
        RunContext run = runContexts.remove(taskId);
        if (run != null) {
            run.close();
        }
        return true;
    }

    private boolean isFinished(UploadTask task) {
        return switch (task.getStatus()) {
            case "DONE", "FAILED", "CANCELLED" -> true;
            default -> false;
        };
    }

    /** 归还 L1 permit（幂等：{@link GateResult#close()} 自己保证只生效一次）。 */
    private void releasePermit(String taskId) {
        GateResult admission = permits.remove(taskId);
        if (admission != null) {
            admission.close();
        }
    }

    // ── 后台执行 ────────────────────────────────────────────────────

    /** 后台执行（由线程池调用，见 AsyncConfig 里"为什么不用 @Async"的说明）。 */
    void run(String taskId, Integer dpi) {
        run(taskId, dpi, null, null);
    }

    /**
     * 后台执行（带 L1 项目维度与幂等键）。
     *
     * <p>阶段边界（与设计 §3.2 逐条对应）：
     * <pre>
     *   PARSE  RUNNING → DONE/PARTIAL/FAILED     （识别：detect + read）
     *   CLEAN  SKIPPED                            （本批尚无清洗阶段，原因写进 error_msg）
     *   CHUNK  RUNNING → DONE                     （DocIndexer.prepare）
     *   EMBED  RUNNING → DONE/PARTIAL             （DocIndexer.indexPrepared）
     *   INDEX  RUNNING → DONE/PARTIAL/FAILED      （同上）
     *   finish DONE|PARTIAL|FAILED|CANCELLED      （终态以主系统为准）
     * </pre>
     */
    void run(String taskId, Integer dpi, String projectId, String taskKey) {
        UploadTask task = tasks.get(taskId);
        if (task == null || "CANCELLED".equals(task.getStatus())) {
            releasePermit(taskId);
            return;
        }

        // ── L1 准入：**任务线程**在整个任务期间持有 permit（H1；排队发生在任务开始之前 = H2）──
        // 提交线程只做过一次预检（probe）以给出即时结论；这里才是真正的"占牌"，
        // 因此 ModelRegistry 的 H1 守卫在任务线程里能看到 L1 permit（顺序正确）。
        if (gate != null) {
            GateResult admission = gate.admit(GateChannel.BATCH_PARSE, projectId, 0,
                    settings.getLimits().getBatchAcquireMs());
            if (!admission.admitted()) {
                String reason = admission.describe();
                Path tmpFile = Path.of(task.getTmpPath());
                log.warn("任务 {} 未能取得 L1 准入（诚实失败：标 FAILED + 清临时文件，无永久 QUEUED）：{}",
                        taskId, reason);
                task.setStatus("FAILED");
                task.setFinishedAt(UploadTask.timestamp());
                task.setStageKey("receive");
                task.setStage("已拒绝");
                task.setError(reason);
                task.setTmpPath("");
                deleteQuietly(tmpFile);
                releasePermit(taskId);
                return;
            }
            permits.put(taskId, admission);
        }

        task.setStatus("PARSING");
        task.setStartedAt(UploadTask.timestamp());
        Path tmp = Path.of(task.getTmpPath());
        long started = System.nanoTime();
        long nestedStarted = started;

        // ── 上报上下文：run_id / pipeline_token 全程贯穿；构造时写日志 MDC ──
        String contentSha1 = PipelineRev.sha1OfFile(tmp);
        String runId = task.getRunId() == null ? "" : task.getRunId().strip();
        if (reporter != null && reporter.enabled() && runId.isBlank()) {
            // 不静默 400：宁可明确"这次没有阶段数据"，也不要发一串注定被主系统拒收的请求
            log.warn("任务 {}（{}）未收到主系统 run_id：本次跳过阶段/产物/终态上报，"
                            + "任务流将只有任务级状态。请确认主系统版本已透传 run_id（POST /upload-tasks 的 run_id 字段）",
                    taskId, task.getFilename());
        }
        RunContext run = reporter == null || !reporter.enabled() || runId.isBlank()
                ? null
                : reporter.open(runId, null, contentSha1, projectId);
        if (run != null) {
            runContexts.put(taskId, run);
            if (taskKey != null) {
                log.debug("任务 {} 由主系统给出幂等键 {}（AI 侧自算为 {}）", taskId, taskKey, run.taskKey());
            }
            run.stageStarted(StageKey.PARSE, "file=" + task.getFilename() + " dpi=" + dpi
                    + " sha1=" + (contentSha1 == null ? "" : contentSha1)
                    + " pipeline_rev=" + PipelineRev.pipelineRev());
        }
        String terminalStatus = "FAILED";
        String terminalError = null;

        ProgressFn onProgress = (stage, done, total) -> {
            if (task.isCancelRequested()) {
                throw new TaskCancelledException("用户取消");
            }
            task.setStageKey(stage);
            task.setStage(UploadTask.STAGE_LABEL.getOrDefault(stage, stage));
            task.setStageDone(done);
            task.setStageTotal(total);
        };

        try {
            // ── PARSE：判定文件类型 + 解析（识别）──
            onProgress.on("detect", 0, 1);
            PdfInfo info = pdfReader.read(tmp);
            if (info.error() != null && tmp.getFileName().toString().toLowerCase().endsWith(".pdf")) {
                throw new IllegalStateException(info.error());
            }
            onProgress.on("detect", 1, 1);

            DocumentText doc = documentReader.read(tmp, dpi, false, onProgress);
            if (doc.getError() != null && !doc.getError().isBlank()) {
                throw new IllegalStateException(doc.getError());
            }
            if (doc.text().isBlank()) {
                // 本地兜底已移除：没有内容就是没有内容，如实失败并给出可操作的下一步
                throw new IllegalStateException(
                        "未从文件中提取到任何文本。若为扫描件，可能是清晰度过低；"
                                + "可提高平台 OCR 渲染 DPI（OCR_PLATFORM_DPI）后重试，或确认该页本身是空白页。");
            }

            long parseElapsed = (System.nanoTime() - nestedStarted) / 1_000_000;
            int failedPages = countFailedPages(doc);            if (run != null) {
                run.stageDone(StageKey.PARSE, doc.pageCount(), failedPages,
                        parseCounters(doc, task, failedPages), "pages=" + doc.pageCount()
                                + "; text_chars=" + doc.text().length()
                                + "; provider=" + (doc.getProvider() == null ? "" : doc.getProvider()));
                run.artifact(ArtifactType.PAGE_DIGEST, pageDigestJson(doc, task, failedPages), null,
                        doc.text().length(), PipelineRev.sha1Hex(doc.text()),
                        doc.pageCount(), "页级摘要（页数/空页/逐页字符数与来源）；全文留在 work/docs/<docId>.json");
            }

            task.setStageKey("store");
            task.setStage(UploadTask.STAGE_LABEL.get("store"));
            task.setProvider(doc.getProvider() != null ? doc.getProvider() : doc.getEngine());
            // ── 无状态化 D 项（方案 §3.D）：doc_id 确定性 ──
            // 同「归属 + 内容 + pipeline_rev」⇒ 同 doc_id ⇒ 同切片键 ⇒ _bulk 幂等覆盖。
            // 不再"每解析一次多一份切片"：同一附件在两个副本各解析一次也只产生一个 doc。
            // 归属维度必须带 attachmentId：只用内容哈希会让"同一份文件挂两个附件"共用文档，
            // 删一条就级联清掉另一条的检索能力（见 PipelineRev#docIdOf 的说明）。
            // 拿不到内容哈希（临时文件已被清理/不可读）时退回随机 id，避免所有无哈希文档抢同一个 _id。
            String previousDocId = task.getDocId() == null ? "" : task.getDocId();
            String deterministicDocId = PipelineRev.docIdOf(task.getAttachmentId(), contentSha1);
            long savedSize = task.getSizeBytes() > 0 ? task.getSizeBytes() : fileSize(tmp);
            StoredDoc saved = deterministicDocId == null
                    ? docStore.save(task.getFilename(), doc, savedSize)
                    : docStore.saveWithId(deterministicDocId, task.getFilename(), doc, savedSize);
            if (deterministicDocId != null && !previousDocId.isBlank()
                    && !deterministicDocId.equals(previousDocId)) {
                log.info("任务 {} 的 doc_id 由 {} 改为确定性 {}（att={}，sha1={}，pipeline_rev={}）",
                        taskId, previousDocId, deterministicDocId, task.getAttachmentId(),
                        contentSha1, PipelineRev.pipelineRev());
            }
            task.setDocId(saved.getDocId());
            // ── 无状态化补漏（2026-11-05）：解析入库时**自证**过滤元数据 ──
            // 必须在 persistToOs / indexPrepared **之前**：这两处都要读 doc-meta 才有 project_id 可写。
            recordDocMeta(saved, task.getAttachmentId(), projectId, "upload-task");
            // ── 无状态化 A 项（2026-11-04）：解析产物同步写 OS（pm-ai-docs）──
            // best-effort（失败只 WARN）：解析花了几分钟 OCR，不能因为最后一步写 OS 失败就作废；
            // 本地副本仍在，/admin/reindex 可补写。
            if (docRepository != null) {
                docRepository.persistToOs(saved);
            }

            // ── CLEAN：独立清洗阶段（设计 §3.3，启用时 DONE/PARTIAL + counters + clean_diff）──
            // 注意顺序：CLEAN 在 store 之后（需要 docId 才能把前后对照全文落到 work/clean/<docId>.json），
            // 在 CHUNK 之前（切分吃清洗后的文本）。关闭时如实 SKIPPED 且 counters 不变。
            CleanResult cleaned = runCleanStage(saved, run);
            if (run != null) {
                run.event("RUNNING", "RUNNING", "doc_id=" + saved.getDocId() + " staged=PARSE", "ai-backend");
            }

            // ── P0-3：向量化前移进解析任务（CHUNK → EMBED → INDEX 三个阶段，边界都上报）──
            // 切片完就在入库阶段算完向量并写进后端（local=向量缓存 / opensearch=_bulk），
            // 不留到"第一次检索时"在问答线程里惰性补算——那正是"第一次提问超时"的根因。
            // ⚠️ opensearch 后端写索引失败会在这里抛错 → 任务 FAILED（**不静默降级**）。
            task.setStageKey("embed");
            task.setStage(UploadTask.STAGE_LABEL.get("embed"));
            nestedStarted = System.nanoTime();
            DocIndexer.Prepared prepared = docIndexer.prepare(saved, cleaned, run);
            DocIndexer.IndexOutcome indexed = docIndexer.indexPrepared(saved, prepared, false, onProgress, run);
            List<String> notes = new ArrayList<>(doc.getNotes() == null ? List.of() : doc.getNotes());
            notes.add("向量化/入库：" + indexed.describe());
            task.setNotes(notes);
            log.info("任务 {} 向量化入库完成：{}", taskId, indexed.describe());

            task.setSummary(doc.summary());
            task.setStages(doc.getStages());
            task.setChecks(doc.getChecks());
            task.setPages(doc.getPages().stream().map(p -> (Map<String, Object>) p.quality()).toList());
            task.setStatus("DONE");
            task.setStageKey("done");
            task.setStage(UploadTask.STAGE_LABEL.get("done"));
            task.setStageDone(doc.pageCount());
            task.setStageTotal(doc.pageCount());
            terminalStatus = failedPages > 0 || indexed.failed() > 0 ? "PARTIAL" : "DONE";
            terminalError = failedPages > 0 ? (failedPages + " 页识别失败，已按占位页入库（需人工复核）") : null;
        } catch (TaskCancelledException e) {
            task.setStatus("CANCELLED");
            task.setStage("已取消");
            task.setError("已被用户取消");
            terminalStatus = "CANCELLED";
            terminalError = "已被用户取消（协作式取消：在阶段/页边界生效；L1 permit 已立即归还）";
            if (run != null) {
                run.stageCancelled(StageKey.PARSE, terminalError);
            }
        } catch (Exception e) {
            // 任何异常都要落到任务状态上，别让前端一直转圈
            task.setStatus("FAILED");
            task.setError(e.getClass().getSimpleName() + ": " + e.getMessage());
            log.warn("任务 {} 解析失败：{}", taskId, e.getMessage());
            terminalStatus = "FAILED";
            terminalError = task.getError();
            if (run != null) {
                // 阶段级失败由 DocIndexer 负责（它知道是 EMBED 还是 INDEX）；这里兜底 PARSE
                run.stageFailed(StageKey.PARSE, terminalError);
            }
        } finally {
            task.setFinishedAt(UploadTask.timestamp());
            task.setTmpPath("");
            deleteQuietly(tmp);
            task.setElapsedSeconds((System.nanoTime() - started) / 1_000_000_000.0);
            if (run != null) {
                run.event("RUNNING", terminalStatus, "task=" + taskId + " elapsed_ms="
                        + (System.nanoTime() - started) / 1_000_000, "ai-backend");
                // ★ 带上 doc_id：主系统「DONE = doc_id 有值」，缺了它附件永远停在"解析中"（2026-11-03 修）
                run.finish(terminalStatus, terminalError, task.getDocId());
                runContexts.remove(taskId);
                run.close();
            }
            // ⚠️ permit 必须在**所有路径**上归还（成功/失败/取消/异常），否则就是 permit 泄漏
            releasePermit(taskId);
        }
    }

    /**
     * 解析入库时<b>自证</b>一份文档的过滤元数据（无状态化补漏，2026-11-05）。
     *
     * <h2>为什么必须由解析方写</h2>
     * {@code attachment_id}/{@code project_id} 是检索侧 {@code SearchScope} 的<b>硬约束维度</b>，
     * 而它的语义是"给了值，元数据缺失即越界"（缺失 ≠ 通配，否则权限过滤形同虚设）。
     * 事实源虽然在主系统附件表，但主系统在入库时<b>并不回推</b>——全仓只有
     * {@code PUT /documents/{id}/meta} 一个写入入口，且没有任何生产调用点。
     * 结果：元数据恒空 ⇒ 一旦下发 {@code project_ids}/{@code attachment_ids} 作用域，
     * 文档明明在库里却永远查不到（本地/远端都查不到，因为两边都是空）。
     *
     * <p>而这些字段解析侧本来就有（{@code upload-tasks} 带着 {@code project_id}、
     * 本次新加的 {@code attachment_id}），属于"谁手里有事实谁写"，不必为此新增一次跨系统调用。
     *
     * <p>失败只 WARN：元数据只影响"带作用域的检索"，不能让它把已经跑完的 OCR 作废。
     */
    private void recordDocMeta(StoredDoc saved, String attachmentId, String projectId, String source) {
        if (docMetaStore == null || saved == null || saved.getDocId() == null) {
            return;
        }
        String docId = saved.getDocId();
        try {
            com.pmgt.ai.module.retrieval.DocMeta known = new com.pmgt.ai.module.retrieval.DocMeta(
                    attachmentId, projectId, "", "", "", source,
                    java.time.Instant.now().toString());
            // 只补空字段：phase_code/doc_type/security_level 可能已被主系统补录，不能被重解析抹掉
            docMetaStore.put(docId, docMetaStore.get(docId).fillMissing(known));
        } catch (RuntimeException e) {
            log.warn("文档 {} 的过滤元数据写入失败（不影响本次解析结果，仅带作用域的检索会少召回）：{}",
                    docId, e.getMessage());
        }
    }

    // ── 上报用的计数与摘要（都由既有事实派生，不新增状态）────────────────

    /**
     * CLEAN 阶段（设计 §3.3）：<b>启用时</b>跑清洗、上报 {@code DONE}/{@code PARTIAL}（带 counters）、
     * 写 {@code clean_diff} 产物（摘要进 DB，全文落 {@code work/clean/<docId>.json}）；
     * <b>关闭时</b>如实上报 {@code SKIPPED} + 原因，且 <b>counters 一个都不给</b>（没做的事不编数字）。
     *
     * <p>返回的 {@link CleanResult} 一路传给 CHUNK 阶段——切分必须吃清洗后的文本，
     * 否则"清洗了但切的是原文"，而清洗阶段看起来还是 {@code DONE}（最坏的一种不一致）。
     */
    private CleanResult runCleanStage(StoredDoc saved, RunContext run) {
        CleanResult cleaned = cleaner.cleanDocument(CleanContext.of(saved, PipelineRev.current().cleanRev()));
        if (!cleaned.enabled()) {
            if (run != null) {
                run.stageSkipped(StageKey.CLEAN, PipelineReporter.cleanSkippedReason());
                run.artifact(ArtifactType.CLEAN_DIFF, null, null, null, null, 0,
                        "清洗关闭（ai.clean.enabled=false，clean_rev=" + cleaned.cleanRev()
                                + "）：无前后对照可写，如实留空而不是伪造数据");
            }
            return cleaned;
        }
        if (run != null) {
            run.stageStarted(StageKey.CLEAN, "doc=" + saved.getDocId() + " clean_rev=" + cleaned.cleanRev()
                    + " pages=" + cleaned.stats().pages());
        }
        Map<String, Object> counters = cleanCounters(cleaned);
        // PARTIAL 语义：有页被整页删空（>0 即异常，见设计 §3.3.4）⇒ 清洗"做了但不完整"，
        // 交给人工复核；不因为清洗把任务判失败（正文还在产物与原文里）。
        int failedPages = cleaned.stats().pagesAllRemoved();
        if (run != null) {
            run.stageDone(StageKey.CLEAN, cleaned.stats().pagesCleaned(), failedPages, counters,
                    cleanOutputDigest(cleaned));
            run.artifact(ArtifactType.CLEAN_DIFF, RuleBasedTextCleaner.summaryJson(cleaned),
                    cleanTracePath(cleaned.docId()), RuleBasedTextCleaner.fullTraceJson(cleaned).length(),
                    PipelineRev.sha1Hex(cleanOutputDigest(cleaned)), cleaned.removed().size(),
                    "清洗前后对照（摘要 ≤4000 字符；全文在 " + cleanTracePath(cleaned.docId())
                            + "；removed_lines 供人工复核误删）");
        }
        writeCleanTrace(cleaned);
        return cleaned;
    }

    /** CLEAN 阶段的 counters（设计 §3.3.4 的质量口径逐项给出）。 */
    private Map<String, Object> cleanCounters(CleanResult cleaned) {
        CleanResult.Stats stats = cleaned.stats();
        Map<String, Object> counters = new LinkedHashMap<>();
        counters.put("clean_rev", cleaned.cleanRev());
        counters.put("rules_enabled", new ArrayList<>(cleaner.options().enabledRules()));
        counters.put("rules_hit", cleaned.firedByRule());
        counters.put("rules_fired", cleaned.rulesFired().size());
        counters.put("pages", stats.pages());
        counters.put("pages_cleaned", stats.pagesCleaned());
        counters.put("pages_skipped", stats.pagesSkipped());
        counters.put("before_chars", stats.beforeChars());
        counters.put("after_chars", stats.afterChars());
        counters.put("removed_chars", stats.removedChars());
        counters.put("removed_chars_ratio", stats.removedCharsRatio());
        counters.put("removed_lines", stats.removedLines());
        counters.put("pages_all_removed", stats.pagesAllRemoved());
        counters.put("duplicate_paragraphs", stats.duplicateParagraphs());
        counters.put("table_blocks", stats.tableBlocks());
        counters.put("table_chars", stats.tableChars());
        counters.put("replacement_chars", stats.replacementChars());
        if (stats.totalPages() != null) {
            counters.put("total_pages", stats.totalPages());
        }
        return counters;
    }

    private String cleanOutputDigest(CleanResult cleaned) {
        // ⚠️ 这个字符串要写进 attachment_ai_task 侧的 ai_pipeline_stage.output_digest（VARCHAR2(500)）。
        // 以前是"逐页拼 sha1(pageNo=hash)"，30 页就有 ~600 字符 —— 主系统 INSERT 直接被
        // YAS-02359（exceeds maxsize 500 CHARS）打回 500，整条阶段上报回滚，
        // 于是任务已完成、CLEAN/CHUNK 两段却**永远停在「进行中」**（2026-11-06 现场）。
        // 摘要的用途只是"这次产出和上次是否一样"，所以按页哈希再整体哈希一次即可，长度恒定。
        StringBuilder perPage = new StringBuilder();
        for (CleanResult.CleanPage page : cleaned.pages()) {
            perPage.append(page.pageNo()).append('=')
                    .append(PipelineRev.sha1Hex(page.safeAfter())).append(';');
        }
        return "pages=" + cleaned.pages().size()
                + "; after_chars=" + cleaned.stats().afterChars()
                + "; removed_lines=" + cleaned.stats().removedLines()
                + "; rules=" + cleaned.firedByRule().keySet()
                + "; digest=" + PipelineRev.sha1Hex(perPage.toString()).substring(0, 16);
    }

    /** 清洗前后对照全文的路径（作为 {@code clean_diff} 产物的 {@code object_key}）。 */
    private String cleanTracePath(String docId) {
        return settings.getWorkDir().resolve("clean").resolve(docId + ".json").toString();
    }

    /** 落盘清洗前后对照全文（失败只 WARN：它是可重建物，不该影响解析结果）。 */
    private void writeCleanTrace(CleanResult cleaned) {
        Path path = Path.of(cleanTracePath(cleaned.docId()));
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, RuleBasedTextCleaner.fullTraceJson(cleaned),
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.warn("清洗前后对照落盘失败（不影响解析）：{}：{}", path, e.getMessage());
        }
    }

    private int countFailedPages(DocumentText doc) {
        int failed = 0;
        for (var page : doc.getPages()) {
            String error = page.getError();
            if (error != null && !error.isBlank()) {
                failed++;
            }
        }
        return failed;
    }

    private Map<String, Object> parseCounters(DocumentText doc, UploadTask task, int failedPages) {
        int emptyPages = 0;
        for (var page : doc.getPages()) {
            if (page.getText() == null || page.getText().isBlank()) {
                emptyPages++;
            }
        }
        Map<String, Object> counters = new LinkedHashMap<>();
        counters.put("pages", doc.pageCount());
        counters.put("text_chars", doc.text().length());
        counters.put("empty_pages", emptyPages);
        counters.put("failed_pages", failedPages);
        counters.put("provider", doc.getProvider() == null ? "" : doc.getProvider());
        counters.put("engine", doc.getEngine() == null ? "" : doc.getEngine());
        counters.put("dpi", task.getDpi() == null ? 0 : task.getDpi());
        counters.put("pipeline_rev", PipelineRev.pipelineRev());
        counters.put("parse_rev", PipelineRev.current().parseRev());
        return counters;
    }

    private String pageDigestJson(DocumentText doc, UploadTask task, int failedPages) {
        StringBuilder sb = new StringBuilder("{\"pages\":").append(doc.pageCount())
                .append(",\"failed_pages\":").append(failedPages)
                .append(",\"text_chars\":").append(doc.text().length())
                .append(",\"per_page\":[");
        int limit = Math.min(30, doc.getPages().size());
        for (int i = 0; i < limit; i++) {
            var page = doc.getPages().get(i);
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"page_no\":").append(page.getPageNo())
                    .append(",\"chars\":").append(page.getText() == null ? 0 : page.getText().length())
                    .append(",\"source\":\"").append(page.getSource() == null ? "" : page.getSource())
                    .append("\"}");
        }
        sb.append("]}");
        return sb.length() <= 4000 ? sb.toString() : sb.substring(0, 4000);
    }

    private long fileSize(Path path) {
        try {
            return Files.isRegularFile(path) ? Files.size(path) : 0L;
        } catch (IOException e) {
            return 0L;
        }
    }

    private void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            // 临时文件删不掉不影响业务（下次会覆盖）；但不能因此把任务判成失败
            log.debug("临时文件删除失败：{}", path);
        }
    }

    /** 用户取消时在进度回调里抛出，用来中断解析（与 Python 的 TaskCancelled 同义）。 */
    public static class TaskCancelledException extends RuntimeException {
        public TaskCancelledException(String message) {
            super(message);
        }
    }

    /** 供 controller 组装响应时复用（保持与 Python 的字段名一致）。 */
    public Map<String, Object> detailOf(UploadTask task) {
        return new LinkedHashMap<>(task.toDetail());
    }

    /** L1 当前是否持有该任务的 permit（自检用；正常应恒为 false）。 */
    public boolean holdsPermit(String taskId) {
        return permits.containsKey(taskId);
    }
}
