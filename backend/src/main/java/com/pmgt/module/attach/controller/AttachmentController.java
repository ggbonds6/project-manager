package com.pmgt.module.attach.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pmgt.common.api.R;
import com.pmgt.common.exception.BizException;
import com.pmgt.common.security.AuthContext;
import com.pmgt.common.security.RequireRole;
import com.pmgt.common.security.Role;
import com.pmgt.common.storage.AttachmentCacheSupport;
import com.pmgt.common.storage.AttachmentStorage;
import com.pmgt.common.storage.ObjectStat;
import com.pmgt.module.attach.dto.AttachmentAvailabilityVO;
import com.pmgt.module.attach.dto.AttachmentUploadTaskVO;
import com.pmgt.module.attach.dto.AttachmentVO;
import com.pmgt.module.attach.entity.Attachment;
import com.pmgt.module.attach.entity.AttachmentUploadTask;
import com.pmgt.module.attach.mapper.AttachmentMapper;
import com.pmgt.module.attach.mapper.AttachmentUploadTaskMapper;
import com.pmgt.module.attach.service.AttachmentAvailabilityService;
import com.pmgt.module.attach.service.AttachmentPurgeService;
import com.pmgt.module.attach.service.AttachmentDedupeService;
import com.pmgt.module.attach.service.AttachmentUploadService;
import com.pmgt.module.log.service.OperationLogService;
import com.pmgt.module.project.entity.Contract;
import com.pmgt.module.project.entity.Payment;
import com.pmgt.module.project.entity.Project;
import com.pmgt.module.project.entity.ProjectPhase;
import com.pmgt.module.project.mapper.ContractMapper;
import com.pmgt.module.project.mapper.PaymentMapper;
import com.pmgt.module.project.mapper.ProjectMapper;
import com.pmgt.module.project.mapper.ProjectPhaseMapper;
import com.pmgt.module.project.service.ContractLinkService;
import com.pmgt.module.project.service.ProjectScopeService;
import com.pmgt.module.system.entity.SysUser;
import com.pmgt.module.system.mapper.SysUserMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import org.springframework.util.StringUtils;

import jakarta.servlet.http.HttpServletRequest;

import java.io.FileNotFoundException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@RestController
@RequestMapping("/api")
public class AttachmentController {

    private static final Set<String> BIZ_TYPES = Set.of("PROJECT_PHASE", "PAYMENT", "PROJECT", "CONTRACT");

    /** 允许上传的文件扩展名（小写）。在线预览支持矩阵见 docs/附件与预览方案.md；
     *  暂不支持在线预览的类型（Word/Excel/PPT/OFD 等）仍允许上传，仅提供下载。 */
    private static final Set<String> UPLOADABLE_EXTS = Set.of(
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
            "txt", "csv", "md", "log", "json", "xml", "html",
            "png", "jpg", "jpeg", "gif", "webp", "bmp",
            "ofd", "zip", "rar", "7z");
    private static final String ALLOWED_EXT_TEXT =
            UPLOADABLE_EXTS.stream().sorted().reduce((a, b) -> a + ", " + b).orElse("");

    private final AttachmentMapper attachmentMapper;
    private final ProjectMapper projectMapper;
    private final ProjectPhaseMapper phaseMapper;
    private final PaymentMapper paymentMapper;
    private final ContractMapper contractMapper;
    private final ContractLinkService contractLinkService;
    private final SysUserMapper userMapper;
    private final AttachmentStorage attachmentStorage;
    private final AttachmentUploadService uploadService;

    /** 上传前预检 + 受理时复核（V25）：同项目内是否已有同一份文件 */
    private final AttachmentDedupeService dedupeService;
    private final AttachmentUploadTaskMapper taskMapper;
    private final AttachmentAvailabilityService availabilityService;
    private final ProjectScopeService attachmentScope;
    private final AttachmentPurgeService attachmentPurgeService;

    public AttachmentController(AttachmentMapper attachmentMapper,
                                ProjectMapper projectMapper,
                                ProjectPhaseMapper phaseMapper,
                                PaymentMapper paymentMapper,
                                ContractMapper contractMapper,
                                ContractLinkService contractLinkService,
                                SysUserMapper userMapper,
                                AttachmentStorage attachmentStorage,
                                AttachmentUploadService uploadService,
                                AttachmentDedupeService dedupeService,
                                AttachmentUploadTaskMapper taskMapper,
                                AttachmentAvailabilityService availabilityService,
                                AttachmentPurgeService attachmentPurgeService,
                                ProjectScopeService attachmentScope) {
        this.attachmentMapper = attachmentMapper;
        this.projectMapper = projectMapper;
        this.phaseMapper = phaseMapper;
        this.paymentMapper = paymentMapper;
        this.contractMapper = contractMapper;
        this.contractLinkService = contractLinkService;
        this.userMapper = userMapper;
        this.attachmentStorage = attachmentStorage;
        this.uploadService = uploadService;
        this.dedupeService = dedupeService;
        this.taskMapper = taskMapper;
        this.availabilityService = availabilityService;
        this.attachmentScope = attachmentScope;
        this.attachmentPurgeService = attachmentPurgeService;
    }

    /**
     * 批量探测「附件在当前存储里读不读得到」（用户 JWT 即可）。
     *
     * <p>为什么需要它：库是共享的，而 {@code app.storage.type=local} 时附件字节只在本机磁盘上
     * ——用 local 模式在本地传的附件，到服务器上点预览/下载必然 404「附件文件缺失」。
     * 前端据此在附件列表上打标识，并把点预览/下载降级为一句说明（不再每次都发注定 404 的请求）。
     *
     * <p>参数：{@code ids=1,2,3}（别名 {@code attachmentIds}，两者都传时以 {@code ids} 为准）；
     * 单次最多 {@link AttachmentAvailabilityService#MAX_IDS} 个，空/非法/超上限 → <b>真实 HTTP 400</b>
     * （理由见 {@code AttachmentAvailabilityException}）。
     *
     * <p>逐条探测、单条失败不影响其它条；这是"探测"不是"校验"，结论最多复用 60 秒
     * （见 {@code AttachmentAvailabilityService} 的类注释）。
     */
    @GetMapping("/attachments/availability")
    public R<AttachmentAvailabilityVO> availability(@RequestParam(required = false) String ids,
                                                    @RequestParam(required = false) String attachmentIds) {
        String raw = ids == null || ids.isBlank() ? attachmentIds : ids;
        return R.ok(availabilityService.check(availabilityService.parseIds(raw)));
    }

    /**
     * 上传附件（后台上传）。
     *
     * <p>不再同步等待对象存储写完：文件先暂存到服务端本地，登记上传任务后<b>立即返回</b>任务信息，
     * 真正的存储写入由后台线程完成。前端用返回的 {@code id} 轮询
     * {@code GET /api/attachments/upload-tasks/{id}} 获取进度与结果，
     * 因此大文件不会再因 Write 超时（nginx / 对象存储客户端 60s）而失败。
     */
    @RequireRole({Role.ADMIN, Role.MANAGER, Role.VENDOR, Role.SUPERVISOR})
    @PostMapping("/attachments/upload")
    public R<AttachmentUploadTaskVO> upload(@RequestParam("file") MultipartFile file,
                                  @RequestParam Long projectId,
                                  @RequestParam String bizType,
                                  @RequestParam Long bizId,
                                  @RequestParam(required = false) String attachType,
                                  @RequestParam(required = false, defaultValue = "reuse") String dedupe) {
        // 收到即记一行：**排障需要**。以前上传被拒（参数/权限/扩展名）走的是 BizException，
        // 既不留 ERROR 也不建任务行，用户在界面上只看到"上传失败"，
        // 服务端查不到任何痕迹（2026-11-06 现场：100MB 文件失败，日志与任务表双双为空）。
        log.info("[upload] 收到上传：file={} size={} projectId={} bizType={} bizId={} attachType={} user={}",
                file.getOriginalFilename(), file.getSize(), projectId, bizType, bizId, attachType,
                AuthContext.get() == null ? null : AuthContext.get().userId());
        // 项目级数据权限：厂商/监理只能往被分配的项目传交付物/报告（先于业务校验）
        try {
            attachmentScope.assertCanRead(projectId);
        } catch (RuntimeException e) {
            log.warn("[upload] 拒绝（无项目权限）：projectId={} user={} 原因={}", projectId,
                    AuthContext.get() == null ? null : AuthContext.get().userId(), e.getMessage());
            throw e;
        }
        if (file.isEmpty()) {
            log.warn("[upload] 拒绝（文件为空）：file={}", file.getOriginalFilename());
            throw new BizException(400, "上传文件为空");
        }
        if (!BIZ_TYPES.contains(bizType)) {
            log.warn("[upload] 拒绝（归属类型非法）：bizType={}", bizType);
            throw new BizException(400, "非法归属类型");
        }
        Project pj = projectMapper.selectById(projectId);
        if (pj == null) {
            log.warn("[upload] 拒绝（项目不存在）：projectId={}", projectId);
            throw new BizException(404, "项目不存在");
        }

        String original = file.getOriginalFilename() == null ? "file" : file.getOriginalFilename();
        String ext = extOf(original);
        if (!UPLOADABLE_EXTS.contains(ext.toLowerCase(Locale.ROOT))) {
            log.warn("[upload] 拒绝（扩展名不支持）：file={} ext={}", original, ext);
            throw new BizException(400, "不支持的文件类型: ." + ext + "（允许上传：" + ALLOWED_EXT_TEXT + "）");
        }
        // dedupe=reuse（默认）：同项目已有同内容文件 → 复用，不新建、不解析；
        // dedupe=new：用户明确选择"仍然上传一份"（同名不同用途的场景）。
        boolean allowDuplicate = "new".equalsIgnoreCase(dedupe);
        AttachmentUploadService.SubmitResult result = uploadService.submit(file, projectId, bizType, bizId,
                attachType, ext, AuthContext.userId().orElse(null), allowDuplicate);
        if (result.reused()) {
            AttachmentUploadService.SubmitResult r = result;
            AttachmentUploadTaskVO vo = new AttachmentUploadTaskVO();
            vo.setProjectId(projectId);
            vo.setBizType(bizType);
            vo.setBizId(bizId);
            vo.setFileName(original);
            vo.setFileSize(file.getSize());
            vo.setStatus(AttachmentUploadTask.SUCCESS);
            vo.setProgress(100);
            vo.setReused(true);
            vo.setReusedAttachmentId(r.duplicate().attachmentId());
            vo.setReusedUploadTime(r.duplicate().uploadTime() == null ? null
                    : r.duplicate().uploadTime().toString());
            log.info("[upload] 命中重复已复用：project={} attachmentId={} file={}",
                    projectId, r.duplicate().attachmentId(), original);
            return R.ok(vo);
        }
        AttachmentUploadTask task = result.task();
        log.info("[upload] 已受理：taskId={} file={} sha1={}", task.getId(), original, result.contentSha1());
        return R.ok(toTaskVO(task));
    }

    /**
     * 上传前预检（V25）：前端算好 SHA-1 后先问一句，命中就不必把整个文件传上来。
     *
     * <p>为什么值得单独一个接口：100MB 的文件传一次要几十秒，而哈希在浏览器里 1 秒内就能算完；
     * 命中时直接告诉用户"已存在、可复用"，比传完再拒绝便宜一个数量级。
     */
    @GetMapping("/attachments/check-duplicate")
    public R<Map<String, Object>> checkDuplicate(@RequestParam Long projectId,
                                                 @RequestParam String sha1) {
        attachmentScope.assertCanRead(projectId);
        return R.ok(dedupeService.findInProject(projectId, sha1)
                .<Map<String, Object>>map(h -> {
                    Map<String, Object> m = new java.util.LinkedHashMap<>();
                    m.put("attachmentId", h.attachmentId());
                    m.put("fileName", h.fileName());
                    m.put("bizType", h.bizType());
                    m.put("bizId", h.bizId());
                    m.put("uploadTime", h.uploadTime() == null ? null : h.uploadTime().toString());
                    return m;
                })
                .orElse(null));
    }

    /** 上传记录：按项目查后台上传任务（前端展示进度与历史） */
    @GetMapping("/attachments/upload-tasks")
    public R<List<AttachmentUploadTaskVO>> listUploadTasks(@RequestParam Long projectId,
                                                           @RequestParam(defaultValue = "30") Integer limit) {
        int size = limit == null || limit <= 0 ? 30 : Math.min(limit, 200);
        List<AttachmentUploadTask> tasks = taskMapper.selectList(
                new LambdaQueryWrapper<AttachmentUploadTask>()
                        .eq(AttachmentUploadTask::getProjectId, projectId)
                        .orderByDesc(AttachmentUploadTask::getCreateTime)
                        .last("LIMIT " + size));
        // 批量补齐阶段名（一次查库），供前端展示「所属阶段」标签
        Map<Long, String> phaseNames = new java.util.HashMap<>();
        List<Long> phaseIds = tasks.stream()
                .filter(t -> "PROJECT_PHASE".equals(t.getBizType()))
                .map(AttachmentUploadTask::getBizId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (!phaseIds.isEmpty()) {
            for (ProjectPhase p : phaseMapper.selectBatchIds(phaseIds)) {
                phaseNames.put(p.getId(), p.getPhaseName());
            }
        }
        // 同理补齐合同名（bizType=CONTRACT 时展示「所属合同」）
        Map<Long, String> contractNames = new java.util.HashMap<>();
        List<Long> contractIds = tasks.stream()
                .filter(t -> "CONTRACT".equals(t.getBizType()))
                .map(AttachmentUploadTask::getBizId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (!contractIds.isEmpty()) {
            for (Contract c : contractMapper.selectBatchIds(contractIds)) {
                contractNames.put(c.getId(), c.getName());
            }
        }
        return R.ok(tasks.stream().map(t -> toTaskVO(t, phaseNames, contractNames)).toList());
    }

    /** 上传任务状态（轮询用）：前端据此更新进度条与最终成败 */
    @GetMapping("/attachments/upload-tasks/{id}")
    public R<AttachmentUploadTaskVO> getUploadTask(@PathVariable Long id) {
        AttachmentUploadTask task = taskMapper.selectById(id);
        if (task == null) {
            throw new BizException(404, "上传任务不存在");
        }
        return R.ok(toTaskVO(task, phaseNameOf(task), contractNameOf(task)));
    }

    /** 单条上传任务的阶段名（bizType=PROJECT_PHASE 时） */
    private Map<Long, String> phaseNameOf(AttachmentUploadTask t) {
        if (!"PROJECT_PHASE".equals(t.getBizType()) || t.getBizId() == null) {
            return Map.of();
        }
        ProjectPhase p = phaseMapper.selectById(t.getBizId());
        return p == null ? Map.of() : Map.of(p.getId(), p.getPhaseName());
    }

    /** 单条上传任务的合同名（bizType=CONTRACT 时） */
    private Map<Long, String> contractNameOf(AttachmentUploadTask t) {
        if (!"CONTRACT".equals(t.getBizType()) || t.getBizId() == null) {
            return Map.of();
        }
        Contract c = contractMapper.selectById(t.getBizId());
        return c == null ? Map.of() : Map.of(c.getId(), c.getName());
    }

    /** 按归属查询附件（阶段卡片附件列表） */
    @GetMapping("/attachments")
    public R<List<AttachmentVO>> listByBiz(@RequestParam String bizType, @RequestParam Long bizId) {
        List<Attachment> list = attachmentMapper.selectList(new LambdaQueryWrapper<Attachment>()
                .eq(Attachment::getBizType, bizType)
                .eq(Attachment::getBizId, bizId)
                .orderByDesc(Attachment::getUploadTime));
        return R.ok(list.stream().map(this::toVO).toList());
    }

    /** 项目附件中心：汇总项目级 + 各阶段 + 付款凭证 */
    @GetMapping("/projects/{projectId}/attachments")
    public R<List<AttachmentVO>> listByProject(@PathVariable Long projectId) {
        Project pj = projectMapper.selectById(projectId);
        if (pj == null) {
            throw new BizException(404, "项目不存在");
        }
        List<ProjectPhase> phases = phaseMapper.selectList(new LambdaQueryWrapper<ProjectPhase>()
                .eq(ProjectPhase::getProjectId, projectId));
        List<Payment> payments = paymentMapper.selectList(new LambdaQueryWrapper<Payment>()
                .eq(Payment::getProjectId, projectId));
        Map<Long, String> phaseNames = phases.stream()
                .collect(Collectors.toMap(ProjectPhase::getId, ProjectPhase::getPhaseName));

        // 合同链（本项目 + 各级父项目共享的合同）：合同附件按合同 id 归属，
        // 与 AttachmentUploadService 的校验一致，便于「合同管理」按合同分组展示。
        Set<Long> contractIds = collectContractIds(pj);
        Map<Long, String> contractNames = new HashMap<>();
        if (!contractIds.isEmpty()) {
            for (Contract c : contractMapper.selectBatchIds(contractIds)) {
                contractNames.put(c.getId(), c.getName());
            }
        }

        // 2026-11-04：归属判定只认 attachment.project_id 冗余列（V18/V19）。
        // 阶段/合同重建不会影响附件归属。
        //
        // 2026-11-06 修重复：这里原先取 `project_id IN (自己 + 全部祖先)`，随后下面又单独追加
        // 一遍祖先的 PROJECT 型附件（打「总项目公用附件」标记）——同一份文件因此出现两次：
        // 一次落在「项目附件」、一次落在「总项目公用附件」。子项目页实测 3 个文件变 7 行。
        // 现在主查询只取**自己**，父级共用只走下面那一个分支（且仅 PROJECT 型），各出现一次。
        LambdaQueryWrapper<Attachment> qw = new LambdaQueryWrapper<>();
        qw.eq(Attachment::getProjectId, projectId);
        qw.orderByDesc(Attachment::getUploadTime);

        List<Attachment> list = attachmentMapper.selectList(qw);
        List<AttachmentVO> vos = new ArrayList<>();
        for (Attachment a : list) {
            AttachmentVO vo = toVO(a);
            if ("PROJECT_PHASE".equals(a.getBizType())) {
                vo.setPhaseId(a.getBizId());
                vo.setPhaseName(phaseNames.get(a.getBizId()));
            } else if ("CONTRACT".equals(a.getBizType())) {
                vo.setBizName(contractNames.get(a.getBizId()));
            }
            vos.add(vo);
        }
        // 汇总父级总项目公用附件（供子项目共用查看）
        List<Long> ancestors = new ArrayList<>();
        Project cur = pj.getParentId() == null ? null : projectMapper.selectById(pj.getParentId());
        while (cur != null) {
            ancestors.add(cur.getId());
            cur = cur.getParentId() == null ? null : projectMapper.selectById(cur.getParentId());
        }
        if (!ancestors.isEmpty()) {
            List<Attachment> shared = attachmentMapper.selectList(new LambdaQueryWrapper<Attachment>()
                    .eq(Attachment::getBizType, "PROJECT")
                    .in(Attachment::getBizId, ancestors)
                    .orderByDesc(Attachment::getUploadTime));
            for (Attachment a : shared) {
                AttachmentVO vo = toVO(a);
                vo.setPhaseName("总项目公用附件");
                vos.add(vo);
            }
        }
        return R.ok(vos);
    }

    /** 下载/预览：disposition=attachment 下载，inline 内联预览（本地盘 / OBS 统一走存储抽象） */
    @GetMapping("/attachments/{id}/download")
    public ResponseEntity<StreamingResponseBody> download(@PathVariable Long id,
                                             @RequestParam(defaultValue = "attachment") String disposition,
                                             HttpServletRequest request) {
        Attachment att = attachmentMapper.selectById(id);
        if (att == null) {
            throw new BizException(404, "附件不存在");
        }

        // ── 缓存（体验修复：以前一个缓存头都不发，前端每次打开预览、每次切全屏都整包重下）──
        // ETag = file_path + (size + OBS对象etag | 本地mtime)；元信息取不到就退回 file_path+size。
        // 必须 private：下载 URL 上带 token 查询参数（见 AuthFilter），进共享缓存等于把
        // 某人的下载凭据与私有附件缓存给其他人；private 只进浏览器自己的缓存。
        ObjectStat stat = AttachmentCacheSupport.statOf(att.getFilePath(), attachmentStorage);
        String etag = AttachmentCacheSupport.etagOf(att.getFilePath(), att.getFileSize(), stat);
        if (AttachmentCacheSupport.isNotModified(request.getHeader(HttpHeaders.IF_NONE_MATCH), etag)) {
            // 304：不打开文件、不读盘，直接让浏览器用本地副本
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .eTag(etag)
                    .cacheControl(AttachmentCacheSupport.cacheControl())
                    .build();
        }

        final InputStream in;
        try {
            in = attachmentStorage.open(att.getFilePath());
        } catch (FileNotFoundException e) {
            throw new BizException(404, "附件文件缺失");
        }
        MediaType mediaType = MediaType.APPLICATION_OCTET_STREAM;
        String ext = att.getFileExt() == null ? "" : att.getFileExt().toLowerCase(Locale.ROOT);
        if (Set.of("png", "jpg", "jpeg", "gif", "webp").contains(ext)) {
            mediaType = MediaType.parseMediaType("image/" + ("jpg".equals(ext) ? "jpeg" : ext));
        } else if ("pdf".equals(ext)) {
            mediaType = MediaType.APPLICATION_PDF;
        }
        String filename = URLEncoder.encode(att.getFileName(), StandardCharsets.UTF_8).replace("+", "%20");
        String cd = ("inline".equals(disposition) ? "inline" : "attachment")
                + "; filename*=UTF-8''" + filename;
        StreamingResponseBody body = out -> {
            try (InputStream opened = in) {
                opened.transferTo(out);
            } catch (Exception e) {
                throw new RuntimeException("读取附件失败", e);
            }
        };
        // 长度优先用存储侧的真实大小（OBS 元信息/本地文件），取不到才用附件登记的 file_size；
        // 仍取不到就不发 Content-Length（原来会发出字面量 "null"，会直接让浏览器报错）
        Long contentLength = stat != null && stat.size() != null ? stat.size() : att.getFileSize();
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, cd)
                .eTag(etag)
                .cacheControl(AttachmentCacheSupport.cacheControl());
        if (contentLength != null) {
            builder.header(HttpHeaders.CONTENT_LENGTH, String.valueOf(contentLength));
        }
        return builder.body(body);
    }

    /**
     * 删除附件 —— 走统一的**全链路清理**（{@link AttachmentPurgeService}）。
     *
     * <p>2026-11-06 收口：DB 行、对象存储（OBS/本地）、AI 索引与向量、解析历史、上传记录
     * 一次性清干净；分层顺序与失败策略写在 {@code AttachmentPurgeService} 的类注释里。
     * 这里只做权限与存在性校验，不再自己拼"删哪几层"——否则删项目那条路径一定会漏。
     */
    @RequireRole({Role.ADMIN, Role.MANAGER})
    @DeleteMapping("/attachments/{id}")
    public R<Void> delete(@PathVariable Long id) {
        if (attachmentMapper.selectById(id) == null) {
            throw new BizException(404, "附件不存在");
        }
        attachmentPurgeService.purge(id, "手动删除");
        return R.ok();
    }

    private AttachmentUploadTaskVO toTaskVO(AttachmentUploadTask t) {
        return toTaskVO(t, Map.of(), Map.of());
    }

    private AttachmentUploadTaskVO toTaskVO(AttachmentUploadTask t, Map<Long, String> phaseNames,
                                            Map<Long, String> contractNames) {
        AttachmentUploadTaskVO vo = new AttachmentUploadTaskVO();
        vo.setId(t.getId());
        vo.setProjectId(t.getProjectId());
        vo.setBizType(t.getBizType());
        vo.setBizId(t.getBizId());
        vo.setAttachType(t.getAttachType());
        if ("PROJECT_PHASE".equals(t.getBizType())) {
            // biz_id 可能为 null（阶段还没挂上就建了上传任务），而 phaseNameOf 在拿不到阶段时
            // 返回的是 Map.of()——不可变 Map 的 get(null) 抛 NPE，所以 null 键先短路。
            vo.setPhaseName(t.getBizId() == null ? null : phaseNames.get(t.getBizId()));
        } else if ("CONTRACT".equals(t.getBizType())) {
            vo.setBizName(t.getBizId() == null ? null : contractNames.get(t.getBizId()));
        }
        vo.setFileName(t.getFileName());
        vo.setFileSize(t.getFileSize());
        vo.setFileExt(t.getFileExt());
        vo.setStatus(t.getStatus());
        vo.setProgress(t.getProgress());
        vo.setErrorMsg(t.getErrorMsg());
        vo.setAttachmentId(t.getAttachmentId());
        vo.setUploadUserId(t.getUploadUserId());
        vo.setCreateTime(t.getCreateTime());
        vo.setFinishTime(t.getFinishTime());
        return vo;
    }

    private AttachmentVO toVO(Attachment a) {
        AttachmentVO vo = new AttachmentVO();
        vo.setId(a.getId());
        vo.setBizType(a.getBizType());
        vo.setBizId(a.getBizId());
        vo.setAttachType(a.getAttachType());
        vo.setFileName(a.getFileName());
        vo.setFileSize(a.getFileSize());
        vo.setFileExt(a.getFileExt());
        vo.setUploadUserId(a.getUploadUserId());
        if (a.getUploadUserId() != null) {
            SysUser u = userMapper.selectById(a.getUploadUserId());
            vo.setUploadUserName(u == null ? null : u.getName());
        }
        vo.setUploadTime(a.getUploadTime());
        return vo;
    }

    private String extOf(String name) {
        int i = name.lastIndexOf('.');
        if (i < 0 || i == name.length() - 1) {
            return "";
        }
        return name.substring(i + 1);
    }

    /** 沿项目向上收集合同链（本项目 + 各级父项目共享的合同）。
     *  V12 起由 {@link ContractLinkService} 统一维护（项目可挂多份合同）。 */
    private Set<Long> collectContractIds(Project pj) {
        return contractLinkService.visibleContractIds(pj.getId());
    }
}
