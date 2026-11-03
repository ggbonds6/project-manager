import { api } from './http';
import {
  AdminUser,
  DictRow,
  DictTypeInfo,
  LogRow,
  PhaseTemplateRow,
  PhaseTplRow,
  ProjectOption,
} from '@/types/system';
import { PageResult } from '@/types';

export const systemApi = {
  // ---------- 用户 ----------
  users(params: { page?: number; size?: number; keyword?: string; role?: string; status?: number }): Promise<PageResult<AdminUser>> {
    return api.get<PageResult<AdminUser>>('/admin/users', params);
  },
  createUser(data: { account: string; name: string; role: string; password: string }): Promise<number> {
    return api.post<number>('/admin/users', data);
  },
  updateUser(id: number, data: { name: string; role: string; status?: number }): Promise<void> {
    return api.put<void>(`/admin/users/${id}`, data);
  },
  resetPassword(id: number, password: string): Promise<void> {
    return api.put<void>(`/admin/users/${id}/password`, { password });
  },
  deleteUser(id: number): Promise<void> {
    return api.del<void>(`/admin/users/${id}`);
  },
  /** 用户被分配的项目 id 集合（分配弹窗回显） */
  userProjects(id: number): Promise<number[]> {
    return api.get<number[]>(`/admin/users/${id}/projects`);
  },
  /** 全量覆盖式保存用户的项目分配（空数组 = 清空） */
  assignUserProjects(id: number, projectIds: number[]): Promise<void> {
    return api.put<void>(`/admin/users/${id}/projects`, { projectIds });
  },
  /** 「分配项目」弹窗的项目树数据（全量、轻量三字段） */
  projectOptions(): Promise<ProjectOption[]> {
    return api.get<ProjectOption[]>('/admin/users/project-options');
  },

  // ---------- 字典 ----------
  dictTypes(): Promise<DictTypeInfo[]> {
    return api.get<DictTypeInfo[]>('/admin/dicts/types');
  },
  dictList(type: string): Promise<DictRow[]> {
    return api.get<DictRow[]>('/admin/dicts', { type });
  },
  createDict(data: Partial<DictRow>): Promise<number> {
    return api.post<number>('/admin/dicts', data);
  },
  updateDict(id: number, data: Partial<DictRow>): Promise<void> {
    return api.put<void>(`/admin/dicts/${id}`, data);
  },
  deleteDict(id: number): Promise<void> {
    return api.del<void>(`/admin/dicts/${id}`);
  },

  // ---------- 阶段模板 ----------
  createTemplate(data: Partial<PhaseTemplateRow>): Promise<number> {
    return api.post<number>('/phase-templates', data);
  },
  updateTemplate(id: number, data: Partial<PhaseTemplateRow>): Promise<void> {
    return api.put<void>(`/phase-templates/${id}`, data);
  },
  deleteTemplate(id: number): Promise<void> {
    return api.del<void>(`/phase-templates/${id}`);
  },

  // ---------- 流程模板（多套：Tab + 画布/列表） ----------
  listTpls(): Promise<PhaseTplRow[]> {
    return api.get<PhaseTplRow[]>('/phase-tpls');
  },
  createTpl(data: { projectType: string; name: string; copyTplId?: number; remark?: string }): Promise<number> {
    return api.post<number>('/phase-tpls', data);
  },
  updateTpl(id: number, data: Partial<PhaseTplRow>): Promise<void> {
    return api.put<void>(`/phase-tpls/${id}`, data);
  },
  deleteTpl(id: number): Promise<void> {
    return api.del<void>(`/phase-tpls/${id}`);
  },
  tplPhases(tplId: number): Promise<PhaseTemplateRow[]> {
    return api.get<PhaseTemplateRow[]>(`/phase-tpls/${tplId}/phases`);
  },
  saveTplPhases(tplId: number, items: Partial<PhaseTemplateRow>[]): Promise<void> {
    return api.put<void>(`/phase-tpls/${tplId}/phases`, items);
  },

  // ---------- 操作日志 ----------
  logs(params: { page?: number; size?: number; userName?: string; bizType?: string; action?: string; keyword?: string }): Promise<PageResult<LogRow>> {
    return api.get<PageResult<LogRow>>('/admin/logs', params);
  },
};

