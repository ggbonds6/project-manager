package com.pmgt.common.security;

/**
 * 角色（政府项目管理 + 开放厂商/监理多方协同，2026-11-03 扩展为五角色）：
 *
 * <ul>
 *   <li><b>ADMIN</b> 系统管理员（甲方信息中心）：全量数据 + 全部功能（含用户/角色分配、字典、模板）；</li>
 *   <li><b>MANAGER</b> 项目经办人（甲方业务科室）：数据范围 = 被分配项目 + 子孙（user_project，无分配则不可见），
 *       项目/阶段/分工/合同/付款/附件/AI 全部可写；</li>
 *   <li><b>VIEWER</b> 领导（只读）：<b>未分配项目时可见全量</b>（只读无风险，领导通常要看全局）；
 *       分配了项目则只看分配范围；任何写操作无权限；</li>
 *   <li><b>VENDOR</b> 厂商（乙方开发/管理人员）：数据范围 = 被分配项目 + 子孙（无分配则不可见）；
 *       只能推进阶段、上传交付物附件、触发附件解析——不能建/删项目、不能碰合同/付款/分工/概览；</li>
 *   <li><b>SUPERVISOR</b> 监理：数据范围与写权限同 VENDOR（阶段确认/上传监理报告附件）。</li>
 * </ul>
 *
 * <p>接口级权限由 {@code @RequireRole} 声明、{@code RoleInterceptor} 执行；
 * 数据范围由 {@code ProjectScopeService} 统一收口。权限矩阵见 ITERATION.md code-1.21。
 */
public enum Role {
    ADMIN,
    MANAGER,
    VIEWER,
    VENDOR,
    SUPERVISOR
}
