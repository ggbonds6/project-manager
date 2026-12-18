import { api } from './http';
import {
  AttachmentAvailabilityResult,
  AttachmentItem,
  ContractItem,
  ContractSuggestion,
  DictItem,
  LogItem,
  OverviewModule,
  PageResult,
  PaymentItem,
  PhaseItem,
  ProjectDetail,
  ProjectDivisionItem,
  ProjectForm,
  ProjectListItem,
  DuplicateAttachmentHit,
  UploadTaskItem,
  UserOption,
} from '@/types';

export interface ProjectQuery {
  page?: number;
  size?: number;
  keyword?: string;
  /** 支持多选（后端逗号分隔，如 "HW,SW"） */
  type?: string;
  /** 支持多选（后端逗号分隔） */
  status?: string;
  managerUserId?: number;
  /** 支持多选（后端逗号分隔，如 "2024,2025"） */
  year?: number | string;
  /** 查某父项目的子项目 */
  parentId?: number;
}

export const projectApi = {
  page(params: ProjectQuery): Promise<PageResult<ProjectListItem>> {
    return api.get<PageResult<ProjectListItem>>('/projects', params);
  },
  detail(id: number | string): Promise<ProjectDetail> {
    return api.get<ProjectDetail>(`/projects/${id}`);
  },
  create(data: ProjectForm): Promise<number> {
    return api.post<number>('/projects', data);
  },
  update(id: number | string, data: ProjectForm): Promise<void> {
    return api.put<void>(`/projects/${id}`, data);
  },
  remove(id: number | string): Promise<void> {
    return api.del<void>(`/projects/${id}`);
  },
  updateOverview(
    projectId: number | string,
    data: { introMd?: string | null; modules?: OverviewModule[] | null },
  ): Promise<void> {
    return api.put<void>(`/projects/${projectId}/overview`, data);
  },
  updatePhase(projectId: number | string, phaseId: number, data: Partial<PhaseItem>): Promise<void> {
    return api.put<void>(`/projects/${projectId}/phases/${phaseId}`, data);
  },
  logs(id: number | string): Promise<LogItem[]> {
    return api.get<LogItem[]>(`/projects/${id}/logs`);
  },
};

export const dictApi = {
  list(type: string): Promise<DictItem[]> {
    return api.get<DictItem[]>('/dicts', { type });
  },
};

export const userApi = {
  list(keyword?: string, role?: string): Promise<UserOption[]> {
    return api.get<UserOption[]>('/users', { keyword, role });
  },
};

export const paymentApi = {
  listByProject(projectId: number | string): Promise<PaymentItem[]> {
    return api.get<PaymentItem[]>(`/projects/${projectId}/payments`);
  },
  create(data: PaymentItem): Promise<number> {
    return api.post<number>('/payments', data);
  },
  update(id: number, data: PaymentItem): Promise<void> {
    return api.put<void>(`/payments/${id}`, data);
  },
  remove(id: number): Promise<void> {
    return api.del<void>(`/payments/${id}`);
  },
};

export const contractApi = {
  listByProject(projectId: number | string): Promise<ContractItem[]> {
    return api.get<ContractItem[]>(`/projects/${projectId}/contracts`);
  },
  get(id: number): Promise<ContractItem> {
    return api.get<ContractItem>(`/contracts/${id}`);
  },
  /** 合同覆盖的(子)项目 */
  covered(id: number): Promise<{ id: number; name: string; code: string }[]> {
    return api.get<{ id: number; name: string; code: string }[]>(`/contracts/${id}/projects`);
  },
  /** data.projectIds 为该合同覆盖的(子)项目 */
  create(data: Partial<ContractItem> & { projectIds?: number[] }): Promise<number> {
    return api.post<number>('/contracts', data);
  },
  update(id: number, data: Partial<ContractItem> & { projectIds?: number[] }): Promise<void> {
    return api.put<void>(`/contracts/${id}`, data);
  },
  remove(id: number): Promise<void> {
    return api.del<void>(`/contracts/${id}`);
  },
  /** 待确认的合同信息（V22）：解析完成后自动生成，需人工勾选才写入合同 */
  suggestions(id: number, status = 'PENDING'): Promise<ContractSuggestion[]> {
    return api.get<ContractSuggestion[]>(`/contracts/${id}/suggestions`, { status });
  },
  /** 采纳：只写 keys 里勾选的字段 */
  applySuggestion(id: number, suggestionId: number, keys: string[]): Promise<{ applied: number }> {
    return api.post<{ applied: number }>(`/contracts/${id}/suggestions/${suggestionId}/apply`, { keys });
  },
  rejectSuggestion(id: number, suggestionId: number): Promise<void> {
    return api.post<void>(`/contracts/${id}/suggestions/${suggestionId}/reject`);
  },
  /**
   * 「从 AI 解析加载」：同步拉取该合同已解析附件的合同要素（不落库）。
   * 与自动建议共用同一套字段白名单；这里只负责填表单，保存仍走普通的 contractApi.update。
   */
  /**
   * 「从 AI 解析加载」的**项目维度**版本：新建合同时还没有合同 id，用项目已解析的合同类附件。
   */
  projectExtractPreview(projectId: number | string, attachmentId?: number): Promise<{
    attachmentId: number;
    filename: string;
    docId: string;
    fields: { key: string; label: string; oldValue: string; newValue: string }[];
  }> {
    return api.get(`/projects/${projectId}/extract-preview`, attachmentId ? { attachmentId } : undefined);
  },
  /** 本项目下"尚未归属合同"的抽取建议（项目已有合同时才可能出现） */
  projectSuggestions(projectId: number | string): Promise<ContractSuggestion[]> {
    return api.get<ContractSuggestion[]>(`/projects/${projectId}/contract-suggestions`);
  },
  /** 认领：把项目级建议归到指定合同并按勾选字段写入 */
  applyProjectSuggestion(
    projectId: number | string,
    suggestionId: number,
    contractId: number,
    keys: string[],
  ): Promise<{ applied: number }> {
    return api.post<{ applied: number }>(
      `/projects/${projectId}/contract-suggestions/${suggestionId}/apply`,
      { contractId, keys },
    );
  },
  extractPreview(id: number, attachmentId?: number): Promise<{
    attachmentId: number;
    filename: string;
    docId: string;
    fields: { key: string; label: string; oldValue: string; newValue: string }[];
  }> {
    return api.get(`/contracts/${id}/extract-preview`, attachmentId ? { attachmentId } : undefined);
  },
};

/** 项目分工（V10）：模块/子模块的负责方、负责人、计划时间与进度 */
export const divisionApi = {
  listByProject(projectId: number | string): Promise<ProjectDivisionItem[]> {
    return api.get<ProjectDivisionItem[]>(`/projects/${projectId}/divisions`);
  },
  /** 新增，返回新记录 id */
  create(data: ProjectDivisionItem): Promise<number> {
    return api.post<number>('/divisions', data);
  },
  update(id: number, data: ProjectDivisionItem): Promise<void> {
    return api.put<void>(`/divisions/${id}`, data);
  },
  /** 删除（后端会级联删除其子模块） */
  remove(id: number): Promise<void> {
    return api.del<void>(`/divisions/${id}`);
  },
};

export const attachmentApi = {
  listByBiz(bizType: string, bizId: number): Promise<AttachmentItem[]> {
    return api.get<AttachmentItem[]>('/attachments', { bizType, bizId });
  },
  listByProject(projectId: number | string): Promise<AttachmentItem[]> {
    return api.get<AttachmentItem[]>(`/projects/${projectId}/attachments`);
  },
  /**
   * 批量探测附件在**当前存储**里读不读得到（单次 ≤50 个 id，后端上限）。
   *
   * 用途：库是共享的，而 `local` 存储的字节只在本机 ⇒ 本地用 local 传的附件到服务器上
   * "文件缺失"。列表拿到这个结果后只给不可读的附件打标签，并降级预览/下载交互。
   *
   * 两个刻意的参数：
   *  - `timeoutMs: 8000`：OBS 慢时不能把附件列表一起拖住（这是探测，不是主数据）；
   *  - `silent: true`：失败**静默**（不弹 toast）——探测失败的正确表现是"不显示标签"，
   *    而不是每次进附件列表都弹一句"请求失败"。
   */
  availability(ids: number[]): Promise<AttachmentAvailabilityResult> {
    return api.get<AttachmentAvailabilityResult>(
      '/attachments/availability',
      { ids: ids.join(',') },
      { timeoutMs: AVAILABILITY_TIMEOUT_MS, silent: true },
    );
  },
  /**
   * 上传附件（后台上传）：返回上传任务，服务端受理后立即返回，
   * 存储写入在后台进行——用 getUploadTask 轮询进度，完成后 attachmentId 即正式附件 id。
   */
  upload(
    params: {
      projectId: number | string;
      bizType: string;
      bizId: number;
      attachType?: string;
      file: File;
      /** reuse（默认）= 同项目已有同内容文件时复用；new = 仍然上传一份 */
      dedupe?: 'reuse' | 'new';
    },
    onProgress?: (percent: number) => void,
  ): Promise<UploadTaskItem> {
    const form = new FormData();
    form.append('file', params.file);
    form.append('projectId', String(params.projectId));
    form.append('bizType', params.bizType);
    form.append('bizId', String(params.bizId));
    if (params.attachType) {
      form.append('attachType', params.attachType);
    }
    if (params.dedupe) {
      form.append('dedupe', params.dedupe);
    }
    return api.upload<UploadTaskItem>('/attachments/upload', form, { onProgress });
  },
  /**
   * 上传前查重（V25）：浏览器先算 SHA-1，命中就不必把整个文件传上来。
   *
   * <p>返回 null = 没命中（正常上传）；有值 = 项目里已有同一份文件，可复用。
   */
  checkDuplicate(projectId: number | string, sha1: string): Promise<DuplicateAttachmentHit | null> {
    return api.get<DuplicateAttachmentHit | null>('/attachments/check-duplicate', { projectId, sha1 });
  },
  /** 上传任务状态（轮询） */
  getUploadTask(id: number): Promise<UploadTaskItem> {
    return api.get<UploadTaskItem>(`/attachments/upload-tasks/${id}`);
  },
  /** 上传记录（按项目，倒序） */
  listUploadTasks(projectId: number | string, limit = 30): Promise<UploadTaskItem[]> {
    return api.get<UploadTaskItem[]>('/attachments/upload-tasks', { projectId, limit });
  },
  remove(id: number): Promise<void> {
    return api.del<void>(`/attachments/${id}`);
  },
};

/** 附件可用性探测的短超时（毫秒）：OBS 慢/不可达时宁可没有标签，也不拖住附件列表 */
const AVAILABILITY_TIMEOUT_MS = 8000;

/** 附件访问 URL（带 token 的 query 形式，支持 <a>/<img>） */
export function attachmentUrl(id: number, disposition: 'download' | 'inline' = 'download'): string {
  const token = localStorage.getItem('pm_token') || '';
  return `/api/attachments/${id}/download?disposition=${disposition}&token=${encodeURIComponent(token)}`;
}
