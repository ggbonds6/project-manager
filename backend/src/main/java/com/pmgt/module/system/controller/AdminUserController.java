package com.pmgt.module.system.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pmgt.common.api.R;
import com.pmgt.common.exception.BizException;
import com.pmgt.common.security.AuthContext;
import com.pmgt.common.security.RequireRole;
import com.pmgt.common.security.Role;
import com.pmgt.module.log.service.OperationLogService;
import com.pmgt.module.project.entity.Project;
import com.pmgt.module.project.mapper.ProjectMapper;
import com.pmgt.module.system.dto.AdminUserVO;
import com.pmgt.module.system.dto.UserCreateRequest;
import com.pmgt.module.system.dto.UserPasswordRequest;
import com.pmgt.module.system.dto.UserProjectAssignRequest;
import com.pmgt.module.system.dto.UserUpdateRequest;
import com.pmgt.module.system.entity.SysUser;
import com.pmgt.module.system.entity.UserProject;
import com.pmgt.module.system.mapper.SysUserMapper;
import com.pmgt.module.system.mapper.UserProjectMapper;
import jakarta.validation.Valid;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@RequireRole({Role.ADMIN})
@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {

    private final SysUserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final OperationLogService operationLogService;
    private final UserProjectMapper userProjectMapper;
    private final ProjectMapper projectMapper;

    public AdminUserController(SysUserMapper userMapper,
                               PasswordEncoder passwordEncoder,
                               OperationLogService operationLogService,
                               UserProjectMapper userProjectMapper,
                               ProjectMapper projectMapper) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.operationLogService = operationLogService;
        this.userProjectMapper = userProjectMapper;
        this.projectMapper = projectMapper;
    }

    @GetMapping
    public R<Page<AdminUserVO>> page(@RequestParam(defaultValue = "1") int page,
                                     @RequestParam(defaultValue = "20") int size,
                                     @RequestParam(required = false) String keyword,
                                     @RequestParam(required = false) String role,
                                     @RequestParam(required = false) Integer status) {
        LambdaQueryWrapper<SysUser> qw = new LambdaQueryWrapper<SysUser>()
                .orderByAsc(SysUser::getId);
        if (StringUtils.hasText(keyword)) {
            qw.and(w -> w.like(SysUser::getName, keyword).or().like(SysUser::getAccount, keyword));
        }
        if (StringUtils.hasText(role)) {
            try {
                qw.eq(SysUser::getRole, Role.valueOf(role));
            } catch (IllegalArgumentException ignored) {
                // noop
            }
        }
        if (status != null) {
            qw.eq(SysUser::getStatus, status);
        }
        Page<SysUser> p = userMapper.selectPage(new Page<>(page, Math.min(size, 100)), qw);
        Page<AdminUserVO> vo = new Page<>(p.getCurrent(), p.getSize(), p.getTotal());
        vo.setRecords(p.getRecords().stream().map(AdminUserVO::from).toList());
        return R.ok(vo);
    }

    @PostMapping
    public R<Long> create(@Valid @RequestBody UserCreateRequest req) {
        if (req.getRole() == null) {
            throw new BizException(400, "请选择角色");
        }
        if (userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getAccount, req.getAccount())) > 0) {
            throw new BizException(400, "账号已存在: " + req.getAccount());
        }
        SysUser u = new SysUser();
        u.setAccount(req.getAccount());
        u.setName(req.getName());
        u.setRole(req.getRole());
        u.setPassword(passwordEncoder.encode(req.getPassword()));
        u.setStatus(1);
        userMapper.insert(u);
        operationLogService.log("USER", u.getId(), "USER_CREATE", "创建用户 " + req.getAccount() + "/" + req.getName());
        return R.ok(u.getId());
    }

    @PutMapping("/{id}")
    public R<Void> update(@PathVariable Long id, @Valid @RequestBody UserUpdateRequest req) {
        SysUser exist = userMapper.selectById(id);
        if (exist == null) {
            throw new BizException(404, "用户不存在");
        }
        if (req.getRole() == null) {
            throw new BizException(400, "请选择角色");
        }
        exist.setName(req.getName());
        exist.setRole(req.getRole());
        if (req.getStatus() != null) {
            if (req.getStatus() == 0 && AuthContext.userId().map(id::equals).orElse(false)) {
                throw new BizException(400, "不能停用当前登录账号");
            }
            exist.setStatus(req.getStatus());
        }
        userMapper.updateById(exist);
        operationLogService.log("USER", id, "USER_UPDATE", "更新用户 " + exist.getAccount() + " 资料");
        return R.ok();
    }

    @PutMapping("/{id}/password")
    public R<Void> resetPassword(@PathVariable Long id, @Valid @RequestBody UserPasswordRequest req) {
        SysUser exist = userMapper.selectById(id);
        if (exist == null) {
            throw new BizException(404, "用户不存在");
        }
        exist.setPassword(passwordEncoder.encode(req.getPassword()));
        userMapper.updateById(exist);
        operationLogService.log("USER", id, "USER_PWD", "重置用户 " + exist.getAccount() + " 密码");
        return R.ok();
    }

    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        Long selfId = AuthContext.userId().orElse(null);
        if (selfId != null && selfId.equals(id)) {
            throw new BizException(400, "不能删除当前登录账号");
        }
        SysUser exist = userMapper.selectById(id);
        if (exist == null) {
            throw new BizException(404, "用户不存在");
        }
        if (exist.getRole() == Role.ADMIN
                && userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getRole, Role.ADMIN)) <= 1) {
            throw new BizException(400, "系统至少保留一名管理员");
        }
        userMapper.deleteById(id);
        operationLogService.log("USER", id, "USER_DELETE", "删除用户 " + exist.getAccount());
        return R.ok();
    }

    // ==================== 项目数据权限分配（V16 user_project） ====================

    /** 查询用户被分配的项目 id 集合（前端「分配项目」弹窗回显用）。 */
    @GetMapping("/{id}/projects")
    public R<List<Long>> projects(@PathVariable Long id) {
        requireUser(id);
        return R.ok(userProjectMapper.selectList(new LambdaQueryWrapper<UserProject>()
                        .eq(UserProject::getUserId, id))
                .stream().map(UserProject::getProjectId).sorted().toList());
    }

    /**
     * 「分配项目」弹窗的项目树数据（全量、含子项目；轻量只取三个字段）。
     * 路径与 /{id}/projects 不冲突：Spring 精确字面量优先于路径变量。
     */
    @GetMapping("/project-options")
    public R<List<Map<String, Object>>> projectOptions() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Project p : projectMapper.selectList(new LambdaQueryWrapper<Project>()
                .select(Project::getId, Project::getName, Project::getParentId, Project::getType)
                .orderByAsc(Project::getId))) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", p.getId());
            row.put("name", p.getName());
            row.put("parentId", p.getParentId());
            row.put("type", p.getType());
            rows.add(row);
        }
        return R.ok(rows);
    }

    /**
     * 全量覆盖式保存用户的项目分配（传空数组 = 清空，该用户将看不到任何项目）。
     * 只接受真实存在的项目 id；去重后写入。
     */
    @PutMapping("/{id}/projects")
    public R<Void> assignProjects(@PathVariable Long id, @Valid @RequestBody UserProjectAssignRequest req) {
        requireUser(id);
        List<Long> ids = req.getProjectIds() == null ? List.of()
                : req.getProjectIds().stream().filter(Objects::nonNull).distinct().toList();
        if (!ids.isEmpty()) {
            // 校验项目存在性：注意 in() 空集合会生成 IN ()，上面已经用 isEmpty 短路
            Set<Long> existing = projectMapper.selectList(new LambdaQueryWrapper<Project>()
                            .select(Project::getId).in(Project::getId, ids))
                    .stream().map(Project::getId).collect(Collectors.toSet());
            Set<Long> unknown = ids.stream().filter(i -> !existing.contains(i)).collect(Collectors.toCollection(LinkedHashSet::new));
            if (!unknown.isEmpty()) {
                throw new BizException(400, "项目不存在: " + unknown);
            }
        }
        userProjectMapper.deleteByUserId(id);
        for (Long projectId : ids) {
            UserProject up = new UserProject();
            up.setUserId(id);
            up.setProjectId(projectId);
            userProjectMapper.insert(up);
        }
        operationLogService.log("USER", id, "USER_PROJECT",
                "分配项目权限：" + ids.size() + " 个（user=" + id + "）");
        return R.ok();
    }

    private SysUser requireUser(Long id) {
        SysUser u = userMapper.selectById(id);
        if (u == null) {
            throw new BizException(404, "用户不存在");
        }
        return u;
    }
}
