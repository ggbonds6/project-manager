package com.pmgt.module.project.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pmgt.common.api.R;
import com.pmgt.common.security.RequireRole;
import com.pmgt.common.security.Role;
import com.pmgt.module.project.dto.PhaseUpdateRequest;
import com.pmgt.module.project.dto.OverviewSaveRequest;
import com.pmgt.module.project.dto.ProjectDetailVO;
import com.pmgt.module.project.dto.ProjectQuery;
import com.pmgt.module.project.dto.ProjectSaveRequest;
import com.pmgt.module.project.dto.ProjectVO;
import com.pmgt.module.project.service.ProjectScopeService;
import com.pmgt.module.project.service.ProjectService;
import com.pmgt.module.log.entity.OperateLog;
import com.pmgt.module.log.service.OperationLogService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/projects")
public class ProjectController {

    private final ProjectService projectService;
    private final OperationLogService operationLogService;
    private final ProjectScopeService projectScopeService;

    public ProjectController(ProjectService projectService, OperationLogService operationLogService,
                             ProjectScopeService projectScopeService) {
        this.projectService = projectService;
        this.operationLogService = operationLogService;
        this.projectScopeService = projectScopeService;
    }

    @GetMapping
    public R<Page<ProjectVO>> page(ProjectQuery query) {
        return R.ok(projectService.page(query));
    }

    @GetMapping("/{id}")
    public R<ProjectDetailVO> detail(@PathVariable Long id) {
        return R.ok(projectService.detail(id));
    }

    /** 项目操作日志（审计留痕） */
    @GetMapping("/{id}/logs")
    public R<List<OperateLog>> logs(@PathVariable Long id) {
        return R.ok(operationLogService.listByProject(id));
    }

    @RequireRole({Role.ADMIN, Role.MANAGER})
    @PostMapping
    public R<Long> create(@Valid @RequestBody ProjectSaveRequest req) {
        return R.ok(projectService.create(req));
    }

    @RequireRole({Role.ADMIN, Role.MANAGER})
    @PutMapping("/{id}")
    public R<Void> update(@PathVariable Long id, @Valid @RequestBody ProjectSaveRequest req) {
        projectService.update(id, req);
        return R.ok();
    }

    @RequireRole({Role.ADMIN})
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        projectService.delete(id);
        return R.ok();
    }

    /**
     * 推进/更新单个阶段：甲方经办人 + 厂商 + 监理都可操作（多方协同推进项目）；
     * 数据范围由 ProjectScopeService 校验（未分配项目 403）。
     */
    @RequireRole({Role.ADMIN, Role.MANAGER, Role.VENDOR, Role.SUPERVISOR})
    @PutMapping("/{id}/phases/{phaseId}")
    public R<Void> updatePhase(@PathVariable Long id,
                               @PathVariable Long phaseId,
                               @RequestBody PhaseUpdateRequest req) {
        projectScopeService.assertCanRead(id);
        projectService.updatePhase(id, phaseId, req);
        return R.ok();
    }

    /** 保存项目概览：项目介绍(Markdown) + 功能模块清单 */
    @RequireRole({Role.ADMIN, Role.MANAGER})
    @PutMapping("/{id}/overview")
    public R<Void> saveOverview(@PathVariable Long id, @RequestBody OverviewSaveRequest req) {
        projectService.saveOverview(id, req);
        return R.ok();
    }
}
