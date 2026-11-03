package com.pmgt.module.project.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pmgt.common.exception.BizException;
import com.pmgt.common.security.AuthContext;
import com.pmgt.common.security.Role;
import com.pmgt.module.project.entity.Project;
import com.pmgt.module.project.mapper.ProjectMapper;
import com.pmgt.module.system.entity.UserProject;
import com.pmgt.module.system.mapper.UserProjectMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 项目级数据权限（V16 user_project）：
 * 管理员把项目分配给用户，MANAGER / VIEWER 只能在「被分配项目 + 其全部子孙」范围内
 * 看到与操作数据；ADMIN 不受限（系统管理需要全局视野）。
 *
 * <p>收口约定（新增查询入口时必读）：
 * <ol>
 *   <li><b>列表</b>：wrapper 上加 {@code in(Project::getId, scopeIdsForWrapper())}——
 *       返回值永不为空集合（空分配给 {@code [-1L]} 哨兵），避免生成 {@code IN ()}；</li>
 *   <li><b>按 id 取详情/子资源</b>：先 {@link #assertCanRead(Long)}，不可见直接 403；</li>
 *   <li><b>内存过滤</b>：已加载的全量列表用 {@link #visibleProjectIds()} 交集（返回 null = 不过滤）。</li>
 * </ol>
 *
 * <p>AI 问答暂不接入（受控查询已有独立的 scope_token 机制，见 AiScopeResolver）。
 */
@Service
public class ProjectScopeService {

    /** 空分配时给 wrapper 的哨兵值：永远匹配不到任何项目，且不会生成空 IN ()。 */
    private static final List<Long> NO_PROJECT = List.of(-1L);

    private final UserProjectMapper userProjectMapper;
    private final ProjectMapper projectMapper;

    public ProjectScopeService(UserProjectMapper userProjectMapper, ProjectMapper projectMapper) {
        this.userProjectMapper = userProjectMapper;
        this.projectMapper = projectMapper;
    }

    /**
     * 当前用户是否不受数据范围限制：
     * <ul>
     *   <li>ADMIN：全量（系统管理需要全局视野）；</li>
     *   <li>VIEWER 且<b>没有任何分配</b>：全量（领导只读，未分配时默认看全局；
     *       一旦被分配过项目就只看分配范围）；</li>
     *   <li>无登录态（服务间/内部调用）：放行。</li>
     * </ul>
     * MANAGER / VENDOR / SUPERVISOR 永远受限——无分配 = 什么都看不到。
     */
    public boolean unrestricted() {
        AuthContext.Current current = AuthContext.get();
        if (current == null) {
            return true;
        }
        if (current.role() == Role.ADMIN) {
            return true;
        }
        if (current.role() == Role.VIEWER) {
            Long userId = current.userId();
            return userId != null && userProjectMapper.selectCount(
                    new LambdaQueryWrapper<UserProject>().eq(UserProject::getUserId, userId)) == 0;
        }
        return false;
    }

    /**
     * 当前用户可见的项目 id 集合（分配项目 + 全部子孙）。
     * 返回 <b>null 表示不过滤</b>（ADMIN）；非 ADMIN 返回的集合可能为空（没有任何分配 = 什么都看不到）。
     */
    public Set<Long> visibleProjectIds() {
        if (unrestricted()) {
            return null;
        }
        Long userId = AuthContext.get().userId();
        List<UserProject> assigned = userProjectMapper.selectList(
                new LambdaQueryWrapper<UserProject>().eq(UserProject::getUserId, userId));
        if (assigned.isEmpty()) {
            return Set.of();
        }
        // 分配集合 + 子孙展开：一次全量拉项目建 parent→children 索引，从分配点 BFS。
        // 项目表量级（几百）足够小，不值得为树展开写递归 SQL。
        Set<Long> roots = assigned.stream().map(UserProject::getProjectId).collect(java.util.stream.Collectors.toSet());
        List<Project> all = projectMapper.selectList(new LambdaQueryWrapper<Project>().select(Project::getId, Project::getParentId));
        Map<Long, List<Long>> children = new HashMap<>();
        for (Project p : all) {
            if (p.getParentId() != null) {
                children.computeIfAbsent(p.getParentId(), k -> new ArrayList<>()).add(p.getId());
            }
        }
        Set<Long> visible = new HashSet<>(roots);
        Deque<Long> queue = new ArrayDeque<>(roots);
        while (!queue.isEmpty()) {
            Long pid = queue.poll();
            for (Long child : children.getOrDefault(pid, List.of())) {
                if (visible.add(child)) {
                    queue.add(child);
                }
            }
        }
        return visible;
    }

    /**
     * 给 QueryWrapper 用的可见 id 列表：ADMIN 返回 null（调用方不追加条件）；
     * 空分配返回 {@code [-1L]} 哨兵（而不是空集合），杜绝 {@code IN ()}。
     */
    public List<Long> scopeIdsForWrapper() {
        Set<Long> visible = visibleProjectIds();
        if (visible == null) {
            return null;
        }
        return visible.isEmpty() ? NO_PROJECT : new ArrayList<>(visible);
    }

    /** 校验当前用户可以访问该项目；不可见抛 403（对非 ADMIN 生效）。 */
    public void assertCanRead(Long projectId) {
        if (unrestricted()) {
            return;
        }
        Set<Long> visible = visibleProjectIds();
        if (!visible.contains(projectId)) {
            throw new BizException(403, "无权访问该项目（未分配到你）");
        }
    }

    /** 给「先查出实体再校验归属」的场景用：candidateIds 里保留当前用户可见的部分。 */
    public boolean anyVisible(Collection<Long> candidateIds) {
        if (unrestricted()) {
            return true;
        }
        Set<Long> visible = visibleProjectIds();
        return candidateIds != null && candidateIds.stream().anyMatch(visible::contains);
    }
}
