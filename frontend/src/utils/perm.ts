/**
 * 角色权限 helper（与后端 Role / @RequireRole 矩阵保持一致，见 ITERATION.md code-1.21）。
 *
 * 五角色：ADMIN 管理员 / MANAGER 甲方经办 / VIEWER 领导只读 / VENDOR 厂商 / SUPERVISOR 监理。
 */

/** 全部角色（登录即可）：查询、AI 问答等 */
export const isAdmin = (role?: string | null): boolean => role === 'ADMIN';

/** 内容管理：项目/合同/付款/分工/概览/字典/模板的编辑 —— 仅甲方（管理员+经办人） */
export const canManageContent = (role?: string | null): boolean =>
  !!role && (role === 'ADMIN' || role === 'MANAGER');

/** 协同贡献：推进阶段、上传附件、触发/重试 AI 解析 —— 甲方 + 厂商 + 监理 */
export const canContribute = (role?: string | null): boolean =>
  !!role && ['ADMIN', 'MANAGER', 'VENDOR', 'SUPERVISOR'].includes(role);
