package com.pmgt.module.ai.controller;

import com.pmgt.common.api.R;
import com.pmgt.common.security.RequireRole;
import com.pmgt.common.security.Role;
import com.pmgt.module.ai.client.AiServiceClient;
import com.pmgt.module.log.service.OperationLogService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 重建索引的主系统出口（MS2）。
 *
 * <p><b>为什么需要它</b>：改造前主系统里 {@code grep reindex} 是 <b>0 命中</b>——
 * 全量重建只能 ssh 到 AI 机器上 {@code curl :8100/admin/reindex}。这带来三个问题：
 * <ul>
 *   <li>运维动作绕过主系统的权限与留痕（谁在什么时候重建过，查不到）；</li>
 *   <li>双副本后不知道该 curl 哪一台（job 只存在于启动它的进程里）；</li>
 *   <li>{@code /admin/**} 长期裸奔，一旦有人把 AI 端口暴露出去就是重建/取消任人发。</li>
 * </ul>
 *
 * <p>本控制器把四个动作代理出去，并<b>固定转发到同一台实例</b>
 * （{@code PM_AI_REINDEX_INSTANCE}，空则取配置里第一台）：重建的 {@code jobId} 与进度
 * 只在那一台的进程内，换台就查不到。
 *
 * <p>权限：{@code ADMIN}。<b>不留 MANAGER</b>——重建会清空索引、期间检索返回空，
 * 属于运维动作，不是业务操作。
 */
@RestController
@RequestMapping("/api/ai/admin")
public class AiAdminController {

    private final AiServiceClient ai;
    private final OperationLogService operationLogService;

    public AiAdminController(AiServiceClient ai, OperationLogService operationLogService) {
        this.ai = ai;
        this.operationLogService = operationLogService;
    }

    /**
     * 触发全量重建。
     *
     * @param force {@code true} = 忽略已有向量缓存全部重算（切了清洗/切分版本后用）；
     *              {@code false} = 只补缺失的
     */
    @PostMapping("/reindex")
    @RequireRole({Role.ADMIN})
    public R<Map<String, Object>> reindex(@RequestParam(defaultValue = "false") boolean force) {
        Map<String, Object> job = ai.reindex(force);
        // 留痕：重建是"会把线上检索打空"的运维动作，必须能倒查是谁发的、什么时候
        operationLogService.log("SYSTEM", null, "AI_REINDEX",
                "触发 AI 索引重建（force=" + force + "，job=" + job.get("job_id") + "）");
        return R.ok(job);
    }

    @GetMapping("/reindex")
    @RequireRole({Role.ADMIN})
    public R<List<Map<String, Object>>> list() {
        return R.ok(ai.listReindexJobs());
    }

    @GetMapping("/reindex/{jobId}")
    @RequireRole({Role.ADMIN})
    public R<Map<String, Object>> get(@PathVariable String jobId) {
        return R.ok(ai.getReindexJob(jobId));
    }

    @PostMapping("/reindex/{jobId}/cancel")
    @RequireRole({Role.ADMIN})
    public R<Map<String, Object>> cancel(@PathVariable String jobId) {
        Map<String, Object> result = ai.cancelReindex(jobId);
        operationLogService.log("SYSTEM", null, "AI_REINDEX_CANCEL", "取消 AI 索引重建（job=" + jobId + "）");
        return R.ok(result);
    }
}
