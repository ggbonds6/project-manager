import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { MouseEvent } from 'react';
import {
  Alert,
  Button,
  Card,
  Col,
  Collapse,
  DatePicker,
  Descriptions,
  Empty,
  Form,
  Input,
  InputNumber,
  List,
  Modal,
  Pagination,
  Popconfirm,
  Progress,
  Row,
  Select,
  Space,
  Table,
  Tabs,
  Tag,
  Tooltip,
  Typography,
  Avatar,
  message,
} from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  ArrowLeftOutlined,
  CheckCircleOutlined,
  CloseCircleOutlined,
  DownloadOutlined,
  EditOutlined,
  EyeOutlined,
  FileTextOutlined,
  PaperClipOutlined,
  PlusOutlined,
  ReloadOutlined,
  RobotOutlined,
  UploadOutlined,
} from '@ant-design/icons';
import dayjs, { Dayjs } from 'dayjs';
import { useNavigate, useLocation, useParams } from 'react-router-dom';
import './flow.css';
import { clearDocAttachmentCache } from '@/api/ai';
import type { ContractSuggestion, ContractSuggestionField } from '@/types';
import { attachmentApi, attachmentUrl, contractApi, divisionApi, paymentApi, projectApi } from '@/api/project';
import AttachmentAiStatusTag from '@/components/ai/AttachmentAiStatusTag';
import {
  AI_PREVIEW_ATTACHMENT_PARAM,
  AI_PREVIEW_FILENAME_PARAM,
  useAttachmentPreview,
} from '@/components/ai/useAttachmentPreview';
import { useAiAttachmentStatus } from '@/hooks/useAiAttachmentStatus';
import { useAttachmentAvailability } from '@/hooks/useAttachmentAvailability';
import ProjectFormModal, { ParentOption } from '@/components/ProjectFormModal';
import PhaseEditModal from '@/components/PhaseEditModal';
import AttachmentUploadModal from '@/components/AttachmentUploadModal';
import AttachmentPreviewModal from '@/components/AttachmentPreviewModal';
import AttachmentAvailabilityTag, {
  LOCAL_ATTACHMENT_UNREADABLE_TIP,
} from '@/components/AttachmentAvailabilityTag';
import ProjectOverviewPanel from '@/components/ProjectOverviewPanel';
import UploadTaskCenter from '@/components/UploadTaskCenter';
import { useFormModal } from '@/components/useFormModal';
import { useAuth } from '@/store/auth';
import { useUploadTasks } from '@/store/uploadTask';
import { useDict } from '@/hooks/useOptions';
import { fmtDate, fmtDateTime, fmtFileSize, fmtMoney } from '@/utils/format';
import { canManageContent, canContribute } from '@/utils/perm';
import {
  contractAttachGroupOf,
  contractAttachGroupTitle,
  CONTRACT_ATTACH_GROUPS,
  contractStatusTag,
  contractTypeTag,
  divisionStatusTag,
  fileExtTag,
  ownerSideTag,
  payMethodTag,
  payNodeTag,
  payStatusTag,
  phaseNameTag,
  projectStatusTag,
  projectTypeTag,
} from '@/config/tagDict';
import {
  AttachmentItem,
  ContractItem,
  LogItem,
  PAYMENT_STATUS,
  PaymentItem,
  PHASE_STATUS,
  PhaseItem,
  PROJECT_STATUS,
  PROJECT_TYPES,
  ProjectDetail,
  ProjectDivisionItem,
  ProjectForm,
  ProjectListItem,
} from '@/types';

const statusMeta = (s?: string) => (s ? PROJECT_STATUS[s] : undefined);

export default function ProjectDetailPage() {
  const { id } = useParams();
  const navigate = useNavigate();
  // 用路由的 location（而不是 window.location）：URL 查询参数变化要能带动依赖它的 effect 重跑
  // （`?tab=attach&aiPreviewAttachmentId=N` 这条 AI 引用跳转链路就靠它），
  // 同时也避免只 import 不使用的死引用（维护约定要求 `--noUnusedLocals` 清零）。
  const location = useLocation();
  const { user } = useAuth();
  const [detail, setDetail] = useState<ProjectDetail | null>(null);
  const [payments, setPayments] = useState<PaymentItem[]>([]);
  const [contracts, setContracts] = useState<ContractItem[]>([]);
  /**
   * 合同要素抽取的「待确认建议」（V22）。
   *
   * 为什么不在上传后弹窗：解析是异步的（上传→排队→OCR→模型，可能几分钟），
   * 用户早离开了。这里改为"进合同页看到待确认角标"，时间差不再是问题。
   */
  const [suggests, setSuggests] = useState<Record<number, ContractSuggestion[]>>({});
  const [suggestModal, setSuggestModal] = useState<{
    contractId: number;
    suggestion: ContractSuggestion;
    fields: ContractSuggestionField[];
  } | null>(null);
  const [pickedKeys, setPickedKeys] = useState<string[]>([]);
  /** 「从 AI 解析加载」的加载态（一次大模型调用，5~15s，必须给反馈） */
  const [extracting, setExtracting] = useState(false);
  /** 项目级"待归属"建议（V23）：项目已有合同时，新传的合同文件不会自动建第二份，而是等认领 */
  const [unassigned, setUnassigned] = useState<ContractSuggestion[]>([]);
  /** 认领弹窗里选择的归属合同 */
  const [assignContractId, setAssignContractId] = useState<number | null>(null);
  const [divisions, setDivisions] = useState<ProjectDivisionItem[]>([]);
  const [attachments, setAttachments] = useState<AttachmentItem[]>([]);
  const [logs, setLogs] = useState<LogItem[]>([]);
  const [loading, setLoading] = useState(true);

  // 弹窗状态
  const [editOpen, setEditOpen] = useState(false);
  const [phaseModal, setPhaseModal] = useState<{ open: boolean; phase: PhaseItem | null }>({ open: false, phase: null });
  const [upload, setUpload] = useState<{
    open: boolean;
    bizType: string;
    bizId: number;
    label: string;
    fixedAttachType?: string;
  } | null>(null);
  const [payModal, setPayModal] = useState<{
    open: boolean;
    item: PaymentItem | null;
    nodeCode?: string;
    contractId?: number | null;
  }>({ open: false, item: null });
  const [submitting, setSubmitting] = useState(false);

  // 合同登记/编辑弹窗（资金区折叠面板 = 合同（父）→ 付款（子））
  const { open: openContractModal, el: contractModalEl, form: contractForm } = useFormModal();
  const openContractForm = (editing: ContractItem | null) => {
    openContractModal(
      editing ? `编辑合同：${editing.name}` : '登记本项目合同（每个项目独立签订）',
      [
        // ── ① 基本信息（谁、什么、哪份）────────────────────────────
        // 分组依据是政府采购/IT 合同的惯例要素：主体、标的、金额、工期、质保、收款、验收。
        // 20+ 字段平铺会让人抓不到重点，所以按"合同要素"分段（只改版式，不改数据）。
        { section: '基本信息', name: 'name', label: '合同名称', el: <Input placeholder="如：数据库一体机采购合同" />, rules: [{ required: true }] },
        {
          name: 'contractType',
          label: '合同类型',
          el: (
            <Select
              allowClear
              placeholder="施工合同 / 第三方测评 / 方案评估 / 监理服务…"
              options={contractTypes.map((d) => ({ value: d.code, label: d.name }))}
            />
          ),
        },
        { name: 'contractNo', label: '合同编号', el: <Input /> },
        {
          name: 'contractStatus',
          label: '合同状态',
          el: (
            <Select
              allowClear
              placeholder="待签订 / 履行中 / 已完成…"
              options={contractStatuses.map((d) => ({ value: d.code, label: d.name }))}
            />
          ),
        },
        { name: 'partyA', label: '甲方（建设单位）', el: <Input placeholder="如：XX市卫生健康委员会" /> },
        { name: 'vendorName', label: '乙方（承接单位）', el: <Input placeholder="供应商 / 承接单位" /> },
        { name: 'vendorContact', label: '乙方联系人 / 电话', el: <Input /> },

        // ── ② 金额（最有审计价值的一组，集中放，便于互相校验）──────
        { section: '金额', name: 'contractAmount', label: '合同金额(元)', el: <InputNumber min={0} precision={2} style={{ width: '100%' }} />, rules: [{ required: true, message: '请录入合同金额' }] },
        { name: 'bidAmount', label: '中标金额(元)', el: <InputNumber min={0} precision={2} style={{ width: '100%' }} /> },
        { name: 'changeAmount', label: '变更金额(元)', el: <InputNumber precision={2} style={{ width: '100%' }} /> },
        { name: 'settleAmount', label: '结算金额(元)', el: <InputNumber precision={2} style={{ width: '100%' }} /> },
        { name: 'warrantyAmount', label: '质保金(元)', el: <InputNumber precision={2} style={{ width: '100%' }} /> },

        // ── ③ 工期（签订/生效/起止，判断履约是否逾期靠这组）────────
        { section: '工期', name: 'signDate', label: '签订日期', el: <DatePicker style={{ width: '100%' }} /> },
        { name: 'effectiveDate', label: '生效日期', el: <DatePicker style={{ width: '100%' }} /> },
        { name: 'startDate', label: '工期开始', el: <DatePicker style={{ width: '100%' }} /> },
        { name: 'endDate', label: '工期结束', el: <DatePicker style={{ width: '100%' }} /> },

        // ── ④ 质保与验收（政府项目重点核查项）──────────────────────
        { section: '质保与验收', name: 'warrantyMonths', label: '质保期(月)', el: <InputNumber min={0} style={{ width: '100%' }} /> },
        { name: 'acceptanceStandard', label: '验收标准', el: <Input.TextArea rows={2} placeholder="如：按招标文件及国家现行标准，由采购人组织专家验收" /> },

        // ── ⑤ 收款与备注（付款凭证核对靠这组；合同账户可能中途变更）──
        { section: '收款与备注', name: 'payeeName', label: '收款户名', el: <Input /> },
        { name: 'payeeBank', label: '收款开户行', el: <Input /> },
        { name: 'payeeAccount', label: '收款账号', el: <Input /> },
        { name: 'scopeRemark', label: '范围说明', el: <Input.TextArea rows={2} /> },
        { name: 'remark', label: '备注', el: <Input.TextArea rows={2} /> },
      ],
      {
        name: editing?.name,
        contractType: editing?.contractType ?? undefined,
        contractNo: editing?.contractNo,
        contractStatus: editing?.contractStatus ?? undefined,
        partyA: editing?.partyA,
        vendorName: editing?.vendorName,
        vendorContact: editing?.vendorContact,
        contractAmount: editing?.contractAmount ?? undefined,
        bidAmount: editing?.bidAmount ?? undefined,
        changeAmount: editing?.changeAmount ?? 0,
        settleAmount: editing?.settleAmount ?? undefined,
        warrantyAmount: editing?.warrantyAmount ?? undefined,
        // DatePicker 的值必须是 dayjs 对象
        signDate: editing?.signDate ? dayjs(editing.signDate) : undefined,
        effectiveDate: editing?.effectiveDate ? dayjs(editing.effectiveDate) : undefined,
        startDate: editing?.startDate ? dayjs(editing.startDate) : undefined,
        endDate: editing?.endDate ? dayjs(editing.endDate) : undefined,
        payeeName: editing?.payeeName,
        payeeBank: editing?.payeeBank,
        payeeAccount: editing?.payeeAccount,
        acceptanceStandard: editing?.acceptanceStandard,
        warrantyMonths: editing?.warrantyMonths ?? undefined,
        scopeRemark: editing?.scopeRemark,
        remark: editing?.remark,
      },
      async (values) => {
        // DatePicker 交出 Dayjs，后端要 ISO 日期字符串
        const d = (v: unknown): string | undefined =>
          v && dayjs.isDayjs(v) ? (v as Dayjs).format('YYYY-MM-DD') : undefined;
        const str = (v: unknown): string | undefined => (v ? String(v) : undefined);
        const num = (v: unknown): number | undefined =>
          v === undefined || v === null || v === '' ? undefined : Number(v);

        const data = {
          name: String(values.name),
          contractType: str(values.contractType),
          contractNo: str(values.contractNo),
          contractStatus: str(values.contractStatus),
          partyA: str(values.partyA),
          vendorName: str(values.vendorName),
          vendorContact: str(values.vendorContact),
          contractAmount: Number(values.contractAmount),
          bidAmount: num(values.bidAmount),
          changeAmount: Number(values.changeAmount ?? 0),
          settleAmount: num(values.settleAmount),
          warrantyAmount: num(values.warrantyAmount),
          signDate: d(values.signDate),
          effectiveDate: d(values.effectiveDate),
          startDate: d(values.startDate),
          endDate: d(values.endDate),
          payeeName: str(values.payeeName),
          payeeBank: str(values.payeeBank),
          payeeAccount: str(values.payeeAccount),
          acceptanceStandard: str(values.acceptanceStandard),
          warrantyMonths: num(values.warrantyMonths),
          scopeRemark: str(values.scopeRemark),
          remark: str(values.remark),
        };
        if (editing?.id) {
          await contractApi.update(editing.id, data);
        } else {
          await contractApi.create({ ...data, projectIds: [detail!.id] });
        }
        message.success('合同已保存');
        reload();
      },
      800,
      (
        <Alert
          type="info"
          showIcon
          message={editing?.id ? '可以从已解析的合同附件自动填充' : '可以从本项目已解析的附件自动生成合同信息'}
          description={editing?.id
            ? '用 AI 抽取该合同下已解析完成的附件（合同正本 / 补充协议 / 中标通知书等），结果只填进表单，保存前你仍可修改。'
            : '用 AI 抽取本项目下已解析完成的合同类附件（合同正本 / 中标通知书 / 补充协议等），填好后保存即建立合同。'}
          action={
            <Button
              size="small"
              type="primary"
              ghost
              loading={extracting}
              onClick={async () => {
                try {
                  setExtracting(true);
                  // 新建时还没有合同 id → 走项目维度（取本项目已解析的合同类附件）
                  const r = editing?.id
                    ? await contractApi.extractPreview(editing.id)
                    : await contractApi.projectExtractPreview(id as string);
                  const money = new Set(['contractAmount', 'bidAmount', 'changeAmount', 'settleAmount', 'warrantyAmount']);
                  const dates = new Set(['signDate', 'effectiveDate', 'startDate', 'endDate']);
                  const patch: Record<string, unknown> = {};
                  for (const f of r.fields) {
                    if (money.has(f.key) || f.key === 'warrantyMonths') {
                      const n = Number(f.newValue);
                      if (Number.isFinite(n)) patch[f.key] = n;
                    } else if (dates.has(f.key)) {
                      const d2 = dayjs(f.newValue);
                      if (d2.isValid()) patch[f.key] = d2;
                    } else {
                      patch[f.key] = f.newValue;
                    }
                  }
                  if (!Object.keys(patch).length) {
                    message.info('没有可填充的新字段（抽取值与现值一致）');
                    return;
                  }
                  contractForm.setFieldsValue(patch);
                  message.success(`已从「${r.filename}」填充 ${Object.keys(patch).length} 个字段，请核对后保存`);
                } catch (e) {
                  // 错误提示由请求层统一弹（含"还没有解析完成的附件"这类可操作原因）
                } finally {
                  setExtracting(false);
                }
              }}
            >
              从 AI 解析加载
            </Button>
          }
        />
      ),
    );
  };

  // 项目分工登记/编辑（V10）
  const { open: openDivisionModal, el: divisionModalEl } = useFormModal();
  const openDivisionForm = (editing: ProjectDivisionItem | null, presetParentId?: number | null) => {
    // 上级候选：排除自身及其所有后代，避免形成环（后端也会再校验一次）
    const excluded = new Set<number>();
    const collect = (pid?: number | null) => {
      divisions
        .filter((x) => (x.parentId ?? null) === (pid ?? null))
        .forEach((c) => {
          if (c.id) {
            excluded.add(c.id);
            collect(c.id);
          }
        });
    };
    if (editing?.id) {
      excluded.add(editing.id);
      collect(editing.id);
    }
    const parentOptions = divisions
      .filter((d) => d.id && !excluded.has(d.id))
      .map((d) => ({ value: d.id as number, label: (d.parentId ? '　└ ' : '') + d.name }));

    openDivisionModal(
      editing ? `编辑分工：${editing.name}` : '新增项目分工',
      [
        {
          name: 'name',
          label: '模块 / 子模块名称',
          el: <Input placeholder="如：数据采集模块 / 数据校验子模块" />,
          rules: [{ required: true }],
        },
        {
          name: 'parentId',
          label: '上级模块',
          el: <Select allowClear placeholder="不选则为顶层模块" options={parentOptions} />,
        },
        {
          name: 'ownerSide',
          label: '负责方',
          el: (
            <Select
              allowClear
              placeholder="甲方 / 乙方 / 双方"
              options={[
                { value: 'OWNER', label: '甲方' },
                { value: 'VENDOR', label: '乙方' },
                { value: 'BOTH', label: '双方' },
              ]}
            />
          ),
        },
        { name: 'ownerName', label: '甲方负责人', el: <Input /> },
        { name: 'vendorOwner', label: '乙方负责人', el: <Input /> },
        { name: 'planDevDate', label: '计划开发完成', el: <DatePicker style={{ width: '100%' }} /> },
        { name: 'planTestDate', label: '计划调试完成', el: <DatePicker style={{ width: '100%' }} /> },
        { name: 'planOnlineDate', label: '计划上线', el: <DatePicker style={{ width: '100%' }} /> },
        {
          name: 'progress',
          label: '当前进度(%)',
          el: <InputNumber min={0} max={100} style={{ width: '100%' }} />,
        },
        {
          name: 'status',
          label: '状态',
          el: (
            <Select
              allowClear
              options={divisionStatuses.map((d) => ({ value: d.code, label: d.name }))}
            />
          ),
        },
        { name: 'sortNo', label: '排序号', el: <InputNumber style={{ width: '100%' }} /> },
        { name: 'remark', label: '备注', el: <Input.TextArea rows={2} /> },
      ],
      {
        name: editing?.name,
        parentId: editing?.parentId ?? presetParentId ?? undefined,
        ownerSide: editing?.ownerSide ?? undefined,
        ownerName: editing?.ownerName,
        vendorOwner: editing?.vendorOwner,
        planDevDate: editing?.planDevDate ? dayjs(editing.planDevDate) : undefined,
        planTestDate: editing?.planTestDate ? dayjs(editing.planTestDate) : undefined,
        planOnlineDate: editing?.planOnlineDate ? dayjs(editing.planOnlineDate) : undefined,
        progress: editing?.progress ?? 0,
        status: editing?.status ?? undefined,
        sortNo: editing?.sortNo ?? 0,
        remark: editing?.remark,
      },
      async (values) => {
        const d = (v: unknown): string | undefined =>
          v && dayjs.isDayjs(v) ? (v as Dayjs).format('YYYY-MM-DD') : undefined;
        const data: ProjectDivisionItem = {
          projectId: Number(id),
          name: String(values.name),
          parentId: values.parentId ? Number(values.parentId) : null,
          ownerSide: values.ownerSide ? String(values.ownerSide) : undefined,
          ownerName: values.ownerName ? String(values.ownerName) : undefined,
          vendorOwner: values.vendorOwner ? String(values.vendorOwner) : undefined,
          planDevDate: d(values.planDevDate),
          planTestDate: d(values.planTestDate),
          planOnlineDate: d(values.planOnlineDate),
          progress: values.progress === undefined || values.progress === null ? 0 : Number(values.progress),
          status: values.status ? String(values.status) : undefined,
          sortNo: values.sortNo === undefined || values.sortNo === null ? 0 : Number(values.sortNo),
          remark: values.remark ? String(values.remark) : undefined,
        };
        if (editing?.id) {
          await divisionApi.update(editing.id, data);
        } else {
          await divisionApi.create(data);
        }
        message.success('分工已保存');
        reload();
      },
      680,
    );
  };

  const { options: fundSources } = useDict('FUND_SOURCE');
  const { options: bidTypes } = useDict('BID_TYPE');
  const { options: sources } = useDict('PROJECT_SOURCE');
  const { options: attachTypes } = useDict('ATTACH_TYPE');
  const { options: payNodes } = useDict('PAY_NODE');
  // V10：合同类型 / 合同状态 / 分工状态（配色见 config/tagDict.ts 对应 *_TAGS）
  const { options: contractTypes } = useDict('CONTRACT_TYPE');
  const { options: contractStatuses } = useDict('CONTRACT_STATUS');
  const { options: divisionStatuses } = useDict('DIVISION_STATUS');
  const { options: payMethods } = useDict('PAY_METHOD');
  /** 报销/付款所需附件清单（字典可配置，界面据此做缺件提醒） */
  const { options: payRequiredAtts } = useDict('PAY_REQUIRED_ATTACH');

  // 甲方管理动作：编辑项目信息/概览、付款凭证、合同附件、删除等（厂商/监理不可见）
  const canEdit = canManageContent(user?.role);
  // 协同动作：推进阶段、上传附件（附件中心/分组）、触发 AI 解析 —— 厂商/监理也可用
  const canUpload = canContribute(user?.role);
  // 付款金额按合同由管理员录入
  const canManagePay = user?.role === 'ADMIN';
  // 总项目容器（有子项目）：无自身阶段流程，仅汇总/公用附件
  const isContainer = (detail?.childCount ?? 0) > 0;

  const reload = useCallback(async () => {
    if (!id) return;
    setLoading(true);
    try {
      const [d, ps, cs, dv, as, ls] = await Promise.all([
        projectApi.detail(id),
        paymentApi.listByProject(id),
        contractApi.listByProject(id),
        divisionApi.listByProject(id),
        attachmentApi.listByProject(id),
        projectApi.logs(id),
      ]);
      setDetail(d);
      setPayments(ps);
      setContracts(cs);
      // 待确认建议：每份合同一次，份数很少（1~5），比"再加一个批量接口"更省事
      void Promise.all(
        cs.map((c) =>
          contractApi
            .suggestions(c.id!)
            .then((list) => [c.id!, list] as const)
            .catch(() => [c.id!, []] as const),
        ),
      ).then((pairs) => setSuggests(Object.fromEntries(pairs)));
      // 项目级待归属建议（合同不存在/已有多份时产生）
      void contractApi
        .projectSuggestions(id)
        .then(setUnassigned)
        .catch(() => setUnassigned([]));
      setDivisions(dv);
      setAttachments(as);
      setLogs(ls);
    } finally {
      setLoading(false);
    }
  }, [id]);

  useEffect(() => {
    reload();
  }, [reload]);

  // 上传中心：把当前项目告知全局上传状态（用于拉取/轮询该项目的上传记录）
  const { setProjectId, tasks: uploadTasks } = useUploadTasks();
  useEffect(() => {
    setProjectId(id ?? null);
  }, [id, setProjectId]);

  // 有任务后台上传成功后，自动刷新附件列表（用户不必手动刷新页面）
  const successCount = uploadTasks.filter((t) => t.status === 'SUCCESS').length;
  const prevSuccessRef = useRef(0);
  useEffect(() => {
    if (successCount > prevSuccessRef.current) {
      reload();
    }
    prevSuccessRef.current = successCount;
  }, [successCount, reload]);

  // 总项目容器：拉取其子项目供“子项目”页签展示
  useEffect(() => {
    if (!detail?.childCount || !id) return;
    projectApi
      .page({ page: 1, size: 200, parentId: Number(id) })
      .then((res) => setChildren(res.records))
      .catch(() => setChildren([]));
  }, [id, detail?.childCount]);

  const dictName = (options: { code: string; name: string }[], code?: string | null) =>
    code ? options.find((o) => o.code === code)?.name || code : '-';

  const attachTypeName = (code?: string | null) => dictName(attachTypes, code);

  // 附件中心分组：按归属（阶段按项目顺序 → 项目级 → 付款凭证），并携带上传目标信息
  const grouped = useMemo(() => {
    interface Group {
      title: string;
      kind: 'PHASE' | 'PROJECT' | 'PARENT' | 'PAYMENT' | 'CONTRACT';
      bizType: string;
      bizId: number;
      phaseName?: string;
      items: AttachmentItem[];
    }
    const map = new Map<string, Group>();
    for (const a of attachments) {
      let key: string;
      let kind: Group['kind'];
      let bizType = a.bizType;
      let bizId = a.bizId;
      let title: string;
      let phaseName: string | undefined;
      if (a.bizType === 'PROJECT_PHASE') {
        key = `PHASE:${a.bizId}`;
        kind = 'PHASE';
        // phaseName 来自后端按"本项目阶段"匹配；匹配不到说明附件指向的阶段已删除/不属于本项目
        // （重灌演示数据后旧附件仍指着老阶段 id 就会这样），如实说明而不是只写"未知阶段"
        title = `阶段：${a.phaseName || '未匹配（阶段可能已删除）'}`;
        phaseName = a.phaseName || undefined;
      } else if (a.bizType === 'PAYMENT') {
        const pay = payments.find((pr) => pr.id === a.bizId);
        key = `PAYMENT:${a.bizId}`;
        kind = 'PAYMENT';
        bizId = a.bizId;
        const node = pay ? payNodeTag(pay.nodeCode) : null;
        title = pay
          ? `${pay.nodeName || node?.text || '款项'}${
              pay.planAmount ? `（计划 ${fmtMoney(pay.planAmount)} 元）` : ''
            }`
          : '付款凭证';
      } else if (a.bizType === 'CONTRACT') {
        // 合同附件（V11）：合同正本、法务意见、会签表、履约保函等
        const c = contracts.find((ct) => ct.id === a.bizId);
        key = `CONTRACT:${a.bizId}`;
        kind = 'CONTRACT';
        bizId = a.bizId;
        title = `合同：${a.bizName || c?.name || '未知合同'}`;
      } else if (a.bizType === 'PROJECT' && a.phaseName === '总项目公用附件') {
        // 父级总项目公用附件（子项目共用查看）
        key = `PARENT:${a.bizId}`;
        kind = 'PARENT';
        bizId = a.bizId;
        title = '总项目公用附件';
      } else {
        key = 'PROJECT';
        kind = 'PROJECT';
        bizId = Number(id);
        title = isContainer ? '总项目公用附件' : '项目附件';
      }
      let g = map.get(key);
      if (!g) {
        g = { title, kind, bizType, bizId, phaseName, items: [] };
        map.set(key, g);
      }
      g.items.push(a);
    }
    const groups = [...map.values()];
    const rank = { PHASE: 0, CONTRACT: 1, PROJECT: 2, PARENT: 3, PAYMENT: 4 } as const;
    groups.sort((a, b) => {
      if (a.kind === 'PHASE' && b.kind === 'PHASE') {
        const ai = detail?.phases.findIndex((p) => p.id === a.bizId);
        const bi = detail?.phases.findIndex((p) => p.id === b.bizId);
        return (ai === undefined || ai < 0 ? 999 : ai) - (bi === undefined || bi < 0 ? 999 : bi);
      }
      return rank[a.kind] - rank[b.kind];
    });
    return groups;
  }, [attachments, detail, id, payments, isContainer, contracts]);

  // 附件中心筛选（类别 / 归属）
  const [attachTypeFilter, setAttachTypeFilter] = useState<string[]>([]);
  const [groupFilter, setGroupFilter] = useState<string[]>([]);

  /**
   * AI 索引状态（需求②：附件列表要能看到"是否已可检索"）。
   *
   * - 只有进入附件中心页签才发请求（避免每次打开项目都白跑一次批量状态查询）；
   * - 状态以批量接口 `#8` 为准，附件记录里若自带 aiIndexStatus 则作为兜底，
   *   两者都没有时显示"未解析"而不是空白——用户需要知道"这个附件还不能被检索"。
   */
  /**
   * 当前页签（受控）。
   * 初值支持 URL 参数：AI 引用跳转用 `?tab=attach` 直接落到附件中心，
   * 这样首帧就是目标页签，不会先闪一下默认页签再跳。
   * 注意容器项目没有 phases 页签，故仅在非容器时才认 `tab=phases`。
   */
  const initialTab = (() => {
    const t = new URLSearchParams(location.search).get('tab');
    if (t === 'attach') return 'attach';
    if (!isContainer && t === 'phases') return 'phases';
    return isContainer ? 'info' : 'phases';
  })();
  const [activeTab, setActiveTab] = useState(initialTab);
  const attachmentIds = useMemo(() => attachments.map((a) => a.id), [attachments]);
  const aiStatus = useAiAttachmentStatus(attachmentIds, activeTab === 'attach');
  /**
   * 附件在当前存储里读不读得到（批量探测，按 50 个一批，失败静默降级为"不显示标签"）。
   *
   * 为什么在附件列表一加载就探：本项目四处都在展示附件（阶段卡片 / 付款凭证 / 合同附件 /
   * 附件中心），用户很可能直接落在其中任意一处；只探一次、四处共用同一份结论，
   * 比"每处各探一次"或"每行一个请求"便宜得多（服务端对该接口另有 60 秒内存缓存）。
   */
  const availability = useAttachmentAvailability(attachmentIds);

  /**
   * 需要（重新）解析的附件：状态为"未解析"或"解析失败"的。
   * 状态优先取批量接口，其次取附件记录自带字段，都没有时按"未解析"处理
   * （AI 服务不可用时 aiStatus.error 会给出提示，不会让人误以为"已经入库了"）。
   *
   * ⚠️ 这个 `useMemo` **必须留在本处（所有提前 return 之前）**：它原先被写在页面中段的
   * `if (!detail) return …` 之后，首屏 detail 为空时不执行、加载完成后才开始执行 →
   * 「Rendered more hooks than during the previous render」（React #310，v3.5.1 踩过一次的同型缺陷；
   * `tsc`/`vite build` 都发现不了，只有真跑页面才会炸）。
   */
  const aiPendingIds = useMemo(
    () =>
      attachments
        .filter((a) => {
          const s = aiStatus.map[a.id]?.indexStatus ?? a.aiIndexStatus ?? 'NOT_PARSED';
          return s === 'NOT_PARSED' || s === 'FAILED';
        })
        .map((a) => a.id),
    [attachments, aiStatus.map],
  );

  // 附件在线预览 / 操作日志分页
  const [previewAtt, setPreviewAtt] = useState<AttachmentItem | null>(null);

  /**
   * 打开附件预览（四处列表共用）。
   *
   * 不可读的附件**照样打开弹窗**，但把 `available=false` 一并带过去——弹窗自己知道这一点后
   * 一个请求都不发，直接显示「本地附件·当前存储不可读」+ 同一句说明。
   * 这样既没有 404 噪音，又比一句 toast 多给了一层上下文（哪个文件、为什么、该怎么办）。
   */
  const openAttachmentPreview = (a: AttachmentItem) => {
    setPreviewAtt({ ...a, available: availability[a.id] });
  };

  /**
   * 下载链接的点击守卫：不可读就不导航。
   *
   * `attachmentUrl()` 是 `<a href>`，点一下浏览器就会发一次注定 404 的请求（服务端回
   * 「附件文件缺失」）。这类附件在服务器上永远读不到，所以直接拦下并提示同一句文案。
   */
  const guardDownload = (a: AttachmentItem) => (e: MouseEvent<HTMLElement>) => {
    if (availability[a.id] === false) {
      e.preventDefault();
      message.warning(LOCAL_ATTACHMENT_UNREADABLE_TIP);
    }
  };

  const [logPage, setLogPage] = useState(1);
  const [logSize, setLogSize] = useState(8);
  // 子项目（总项目容器视图）
  const [children, setChildren] = useState<ProjectListItem[]>([]);
  // 新建子项目时预设父项目
  const [presetParent, setPresetParent] = useState<number | null>(null);
  const [editingChild, setEditingChild] = useState(false);
  // 「所属总项目」候选（顶层项目）：编辑/新建弹窗需要。之前漏传导致新建子项目时
  // 该字段不渲染、parentId 没进表单，建成了普通项目（2026-11-03 修）
  const [parentOptions, setParentOptions] = useState<ParentOption[]>([]);
  useEffect(() => {
    if (!editOpen) return;
    projectApi
      .page({ page: 1, size: 500 })
      .then((res) =>
        // 排除自己：项目不能把自己设为自己的父项目
        setParentOptions(
          res.records
            .filter((r) => r.id !== Number(id))
            .map((r) => ({ id: r.id, name: r.name, code: r.code })),
        ),
      )
      .catch(() => undefined);
  }, [editOpen, id]);

  /**
   * 从 AI 问答/文档库点引用跳进来时（`?tab=attach&aiPreviewAttachmentId=N`）自动打开该附件预览。
   *
   * 为什么要支持这个入口：引用出处只保证 attachmentId + 文件名 + 页码，而本页的预览数据
   * （AttachmentItem）是现成的，跳过来预览最省事、也不会打断对话里的其它引用。
   * 用 useAttachmentPreview 构造最小 AttachmentItem，与 AI 模块内的就地预览是同一实现。
   */
  const aiPreview = useAttachmentPreview();
  /** 已处理过的参数值：避免关闭预览后被同一个 URL 参数反复弹开 */
  const handledPreviewRef = useRef<string | null>(null);
  useEffect(() => {
    if (!id) return;
    const params = new URLSearchParams(location.search);
    const raw = params.get(AI_PREVIEW_ATTACHMENT_PARAM);
    /*
     * 没有这个参数就直接 return —— 这一行是必须的，不是"优化"。
     *
     * 2026-11-06 线上问题：本 effect 原先**无条件**往下走，没参数时 `params.get()` 返回 null，
     * `Number(null)` 得到 **0**，而 `0 ?? null` 仍然是 0、`!0` 又是 true，于是调用方判定
     * "三个标识全空"，**每打开一个项目详情页就弹一次**「这条引用没有可定位的附件标识」。
     * 用户看到的现象像是"AI 引用坏了"，实际与引用、附件、解析全都无关，纯前端空参数没挡住。
     * 所以这里既要先判空，也要把非法值过滤掉（`abc`、0、负数都不是合法附件 id）。
     */
    if (!raw) return;
    const aid = Number(raw);
    if (!Number.isFinite(aid) || aid <= 0) return;
    // 已处理标记带上项目 id：从 AI 跳到项目 B、再跳到项目 C 时参数值相同也要各弹一次
    const handledKey = `${id}:${aid}`;
    if (handledPreviewRef.current === handledKey) return;
    handledPreviewRef.current = handledKey;
    void aiPreview.open({
      attachmentId: aid,
      filename: params.get(AI_PREVIEW_FILENAME_PARAM),
    });
    // aiPreview.open 每次渲染都是新引用，故不进依赖：这里只在 URL 参数变化时执行一次
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id, location.search]);

  const onProjectSaved = async (values: ProjectForm) => {
    setSubmitting(true);
    try {
      if (editingChild) {
        const newId = await projectApi.create(values);
        message.success('子项目已创建');
        setEditOpen(false);
        setEditingChild(false);
        setPresetParent(null);
        navigate(`/projects/${newId}`);
        return;
      }
      if (!detail) return;
      await projectApi.update(detail.id, values);
      message.success('项目信息已更新');
      setEditOpen(false);
      reload();
    } finally {
      setSubmitting(false);
    }
  };

  const onPhaseSaved = async (data: Partial<PhaseItem>) => {
    if (!detail) return;
    setSubmitting(true);
    try {
      await projectApi.updatePhase(detail.id, phaseModal.phase!.id, data);
      message.success('阶段已更新');
      setPhaseModal({ open: false, phase: null });
      reload();
    } finally {
      setSubmitting(false);
    }
  };

  const header = useMemo(() => {
    if (!detail) return null;
    return (
      <Card size="small" style={{ marginBottom: 12 }}>
        <Row gutter={16} align="middle">
          <Col flex="auto">
            <Space size={12} wrap>
              <Button icon={<ArrowLeftOutlined />} onClick={() => navigate('/projects')}>
                返回
              </Button>
              <span style={{ fontSize: 18, fontWeight: 600 }}>{detail.name}</span>
              {detail.parentId && detail.parentName ? (
                <a style={{ fontSize: 13 }} onClick={() => navigate(`/projects/${detail.parentId}`)}>
                  ← 所属总项目：{detail.parentName}
                </a>
              ) : null}
              <Tag color="geekblue">{PROJECT_TYPES[detail.type] || detail.type}</Tag>
              {statusMeta(detail.status) ? (
                <Tag color={statusMeta(detail.status)!.color}>{statusMeta(detail.status)!.text}</Tag>
              ) : null}
              <span style={{ color: '#8c8c8c' }}>{detail.code}</span>
            </Space>
          </Col>
          <Col>
            <Space size={8}>
              {canEdit && !detail.parentId && (
                <Button
                  icon={<PlusOutlined />}
                  onClick={() => {
                    setEditingChild(true);
                    setPresetParent(detail.id);
                    setEditOpen(true);
                  }}
                >
                  新增子项目
                </Button>
              )}
              {canEdit && (
                <Button type="primary" icon={<EditOutlined />} onClick={() => setEditOpen(true)}>
                  编辑基本信息
                </Button>
              )}
              <Button icon={<ReloadOutlined />} onClick={reload}>
                刷新
              </Button>
            </Space>
          </Col>
        </Row>
        <Row gutter={16} style={{ marginTop: 12 }}>
          <Col xs={24} md={6}>
            {isContainer ? (
              <>定位：<b>总项目（汇总容器）</b></>
            ) : (
              <>
                当前阶段：<b>{detail.currentPhaseName || '-'}</b>
              </>
            )}
          </Col>
          <Col xs={24} md={6}>
            {isContainer ? (
              <>阶段流程：由各子项目独立推进</>
            ) : (
              <>
                整体进度：
                <Progress percent={detail.overallProgress || 0} size="small" style={{ width: 140, display: 'inline-block', marginLeft: 6 }} />
              </>
            )}
          </Col>
          <Col xs={24} md={6}>
            项目经理：{detail.managerName || '-'}
          </Col>
          <Col xs={24} md={6}>
            {isContainer ? (
              <>
                子项目：<b>{detail.childCount} 个</b>（合同按子项目分别签订）
              </>
            ) : (
              <>
                合同总额：<b>{fmtMoney(detail.contractTotal)}</b> 元
              </>
            )}
          </Col>
        </Row>
      </Card>
    );
  }, [detail, canEdit, navigate, reload]);

  // ⚠️ 以下 hook 必须在 `if (!detail) return ...` **之前**——React 要求每次渲染的 hook
  // 调用顺序与数量完全一致；放在提前 return 之后会导致首屏（loading）少调 hook、
  // 加载完成后又多调，直接抛 React #310（Rendered more hooks than during the previous render）。
  // 付款节点顺序：按字典顺序排，保证"预付款 → 到货款 → 初验 → 终验 → 质保"的可读顺序
  const payNodeOrder = useMemo(() => {
    const m = new Map<string, number>();
    payNodes.forEach((n, i) => m.set(n.code, i));
    return m;
  }, [payNodes]);

  const contractById = useMemo(() => {
    const m = new Map<number, ContractItem>();
    contracts.forEach((c) => {
      if (c.id != null) m.set(c.id, c);
    });
    return m;
  }, [contracts]);

  // ── 筛选（工具条状态）──
  const [payStatusSel, setPayStatusSel] = useState<string[]>([]);
  const [payContractSel, setPayContractSel] = useState<number | null>(null);
  const [payKeyword, setPayKeyword] = useState('');

  const filteredPayments = useMemo(() => {
    const kw = payKeyword.trim().toLowerCase();
    return payments
      .filter((p) => (payStatusSel.length ? payStatusSel.includes(p.status) : true))
      .filter((p) => (payContractSel === null ? true : p.contractId === payContractSel))
      .filter((p) => {
        if (!kw) return true;
        const c = p.contractId != null ? contractById.get(p.contractId) : undefined;
        return [
          p.nodeName,
          p.conditionDesc,
          p.handler,
          p.invoiceNo,
          p.voucherNo,
          p.payeeName,
          c?.name,
          c?.vendorName,
        ]
          .filter(Boolean)
          .some((v) => String(v).toLowerCase().includes(kw));
      })
      .sort((a, b) => {
        const ca = a.contractId ?? 0;
        const cb = b.contractId ?? 0;
        if (ca !== cb) return ca - cb;
        const oa = payNodeOrder.get(a.nodeCode) ?? 99;
        const ob = payNodeOrder.get(b.nodeCode) ?? 99;
        if (oa !== ob) return oa - ob;
        return (a.id ?? 0) - (b.id ?? 0);
      });
  }, [payments, payStatusSel, payContractSel, payKeyword, contractById, payNodeOrder]);

  if (!detail) {
    return (
      <div>
        {header}
        <Card loading={loading}>
          <Empty description="加载项目详情失败或项目不存在" />
        </Card>
      </div>
    );
  }

  const phaseContent =
    detail.phases.length === 0 ? (
      <Empty description="暂无阶段" />
    ) : (
      <div className="pm-tl">
        {detail.phases.map((ph, idx) => {
          const pAtts = attachments.filter((a) => a.bizType === 'PROJECT_PHASE' && a.bizId === ph.id);
          const today = dayjs().startOf('day');
          const notClosed = ph.status === 'IN_PROGRESS' || ph.status === 'NOT_STARTED';
          const overdue = notClosed && !!ph.planFinishDate && dayjs(ph.planFinishDate).isBefore(today);
          const overdueDays = overdue ? today.diff(dayjs(ph.planFinishDate), 'day') : 0;
          const cls =
            ph.status === 'DONE' ? 'done' : ph.status === 'IN_PROGRESS' ? 'act' : ph.status === 'SKIPPED' ? 'skip' : 'wait';
          const st = PHASE_STATUS[ph.status];
          const payName = ph.payNode ? payNodes.find((n) => n.code === ph.payNode)?.name || ph.payNode : null;
          return (
            <div key={ph.id} className={`pm-tl-item ${cls}${overdue ? ' overdue' : ''}`}>
              <div className="pm-phase-card">
                <div className="pm-phase-head">
                  <div className="pm-tt">
                    <span className="pm-no">STEP {idx + 1}</span>
                    <span className="pm-nm">{ph.phaseName}</span>
                    {st ? <Tag color={st.color}>{st.text}</Tag> : null}
                    {payName ? <Tag color="gold">{payName}</Tag> : null}
                  </div>
                  {canUpload && (
                    <Space size={6} style={{ flexShrink: 0 }}>
                      <Button size="small" icon={<EditOutlined />} onClick={() => setPhaseModal({ open: true, phase: ph })}>
                        记录/推进
                      </Button>
                      <Button
                        size="small"
                        type="primary"
                        ghost
                        icon={<UploadOutlined />}
                        onClick={() =>
                          setUpload({ open: true, bizType: 'PROJECT_PHASE', bizId: ph.id, label: ph.phaseName })
                        }
                      >
                        上传附件
                      </Button>
                    </Space>
                  )}
                </div>
                {overdue && (
                  <div className="pm-od">⚠ 本阶段计划完成日期 {fmtDate(ph.planFinishDate)} 已逾期 {overdueDays} 天</div>
                )}
                <div className="pm-meta">
                  <span className="it">
                    <b>计划</b>
                    {fmtDate(ph.planStartDate)} ~ {fmtDate(ph.planFinishDate)}
                  </span>
                  <span className="it">
                    <b>实际开始</b>
                    {fmtDate(ph.actualStartDate)}
                  </span>
                  <span className="it">
                    <b>实际完成</b>
                    {fmtDate(ph.actualFinishDate)}
                  </span>
                  <span className="it">
                    <b>负责人</b>
                    {ph.managerName || '-'}
                  </span>
                  {ph.percent ? (
                    <span className="it">
                      <b>完成比例</b>
                      {ph.percent}%
                    </span>
                  ) : null}
                </div>
                {ph.payNode
                  ? (() => {
                      // 付款明细与流程付款节点互通：按节点编码在同项目付款记录中查找
                      const pay = payments.find((p) => p.nodeCode === ph.payNode);
                      const node = payNodeTag(ph.payNode);
                      const hasAmount = !!pay && (pay.planAmount != null || pay.paidAmount != null);
                      return (
                        <div
                          style={{
                            display: 'flex',
                            justifyContent: 'space-between',
                            alignItems: 'center',
                            gap: 10,
                            background: '#fffdf3',
                            border: '1px solid #ffe7a3',
                            borderRadius: 8,
                            padding: '6px 12px',
                            margin: '6px 0 8px',
                            flexWrap: 'wrap',
                          }}
                        >
                          <Space size={8} wrap>
                            <span style={{ fontWeight: 600 }}>💰 付款节点</span>
                            <Tag color={node.color}>{node.text}</Tag>
                            {pay ? (
                              hasAmount ? (
                                <>
                                  <span style={{ fontSize: 13 }}>
                                    计划 <b>{fmtMoney(pay.planAmount)}</b> 元 · 已付{' '}
                                    <b style={{ color: '#1677ff' }}>{fmtMoney(pay.paidAmount)}</b> 元
                                  </span>
                                  {(() => {
                                    const st = payStatusTag(pay.status);
                                    return <Tag color={st.color}>{st.text}</Tag>;
                                  })()}
                                </>
                              ) : (
                                <Tag color="orange">金额未填写</Tag>
                              )
                            ) : (
                              <Tag color="gold">未登记付款</Tag>
                            )}
                          </Space>
                          {canManagePay && (
                            <Button
                              size="small"
                              onClick={() =>
                                setPayModal({
                                  open: true,
                                  item: pay || null,
                                  nodeCode: ph.payNode || undefined,
                                  contractId: contracts.length === 1 ? (contracts[0].id ?? null) : null,
                                })
                              }
                            >
                              {pay ? '编辑登记' : '登记付款'}
                            </Button>
                          )}
                        </div>
                      );
                    })()
                  : null}
                {ph.note ? <div className="pm-note">{ph.note}</div> : null}
                {(() => {
                  const px = ph as any;
                  if (!px.guide && !px.keyMaterials) return null;
                  return (
                    <Collapse
                      ghost
                      size="small"
                      style={{ marginTop: 6, maxWidth: 640 }}
                      items={[
                        {
                          key: 'guide' + ph.id,
                          label: <span style={{ color: '#1677ff' }}>阶段说明 · 关键材料</span>,
                          children: (
                            <div style={{ whiteSpace: 'pre-wrap', fontSize: 13, lineHeight: 1.8 }}>
                              {px.guide ? <div><b>要做什么：</b>{px.guide}</div> : null}
                              {px.keyMaterials ? (
                                <div style={{ marginTop: 6 }}>
                                  <b>关键材料：</b>
                                  <ul style={{ margin: '4px 0 0 18px' }}>
                                    {String(px.keyMaterials)
                                      .split('\n')
                                      .map((m: string, mi: number) => (m.trim() ? <li key={mi}>{m.trim()}</li> : null))}
                                  </ul>
                                </div>
                              ) : null}
                            </div>
                          ),
                        },
                      ]}
                    />
                  );
                })()}
                {ph.resultFields && typeof ph.resultFields === 'object' && Object.keys(ph.resultFields).length > 0 ? (
                  <div style={{ margin: '0 0 4px' }}>
                    {Object.entries(ph.resultFields).map(([k, v]) => (
                      <Tag key={k} style={{ marginBottom: 4 }}>
                        {k}：{String(v)}
                      </Tag>
                    ))}
                  </div>
                ) : null}
                {ph.status === 'IN_PROGRESS' ? (
                  <div className="pm-progress">
                    <Progress percent={ph.percent} size="small" />
                  </div>
                ) : null}
                {pAtts.length > 0 ? (
                  <div className="pm-chips">
                    {pAtts.map((a) => (
                      <Tooltip
                        key={a.id}
                        title={
                          availability[a.id] === false
                            ? `${a.fileName} · 点击看说明：${LOCAL_ATTACHMENT_UNREADABLE_TIP}`
                            : `${a.fileName} · ${fmtFileSize(a.fileSize)} · ${a.uploadUserName || '系统'} · 点击预览`
                        }
                      >
                        <span
                          className={
                            availability[a.id] === false ? 'pm-chip pm-chip-unreadable' : 'pm-chip'
                          }
                          style={{ cursor: 'pointer' }}
                          onClick={() => openAttachmentPreview(a)}
                        >
                          <span className="pm-ext">{(a.fileExt || 'file').toUpperCase()}</span>
                          <span className="pm-name">{a.fileName}</span>
                          <span className="pm-sz">{fmtFileSize(a.fileSize)}</span>
                        </span>
                      </Tooltip>
                    ))}
                  </div>
                ) : (
                  <div className="pm-muted" style={{ marginTop: 6 }}>
                    暂无附件
                  </div>
                )}
              </div>
            </div>
          );
        })}
      </div>
    );

  const infoContent = (
    <Card size="small">
      <Descriptions bordered column={2} size="small">
        <Descriptions.Item label="项目编号">{detail.code}</Descriptions.Item>
        <Descriptions.Item label="项目名称">{detail.name}</Descriptions.Item>
        <Descriptions.Item label="项目类型">{PROJECT_TYPES[detail.type]}</Descriptions.Item>
        <Descriptions.Item label="项目状态">
          {statusMeta(detail.status)?.text || detail.status || '-'}
        </Descriptions.Item>
        <Descriptions.Item label="甲方单位">{detail.ownerUnit || '-'}</Descriptions.Item>
        <Descriptions.Item label="项目经理">{detail.managerName || '-'}</Descriptions.Item>
        <Descriptions.Item label="参与人员">{(detail.memberNames || []).join('、') || '-'}</Descriptions.Item>
        <Descriptions.Item label="供应商">{detail.vendorName || '-'}</Descriptions.Item>
        <Descriptions.Item label="供应商联系人">{detail.vendorContact || '-'}</Descriptions.Item>
        <Descriptions.Item label="批复文号">{detail.approveNo || '-'}</Descriptions.Item>
        <Descriptions.Item label="项目来源">{dictName(sources, detail.projectSource)}</Descriptions.Item>
        <Descriptions.Item label="预算金额">{fmtMoney(detail.budgetAmount)} 元</Descriptions.Item>
        <Descriptions.Item label="资金来源">{dictName(fundSources, detail.fundSource)}</Descriptions.Item>
        <Descriptions.Item label="招标方式">{dictName(bidTypes, detail.bidType)}</Descriptions.Item>
        <Descriptions.Item label="中标金额">{fmtMoney(detail.bidAmount)} 元</Descriptions.Item>
        <Descriptions.Item label="合同编号">{detail.contractNo || '-'}</Descriptions.Item>
        <Descriptions.Item label="合同金额">{fmtMoney(detail.contractAmount)} 元</Descriptions.Item>
        <Descriptions.Item label="变更金额">
          {fmtMoney(detail.changeAmount)} 元
        </Descriptions.Item>
        <Descriptions.Item label="合同当前总额">
          <b>{fmtMoney(detail.contractTotal)}</b> 元
        </Descriptions.Item>
        <Descriptions.Item label="立项日期">{fmtDate(detail.approveDate)}</Descriptions.Item>
        <Descriptions.Item label="计划起止">
          {fmtDate(detail.planStartDate)} ~ {fmtDate(detail.planFinishDate)}
        </Descriptions.Item>
        <Descriptions.Item label="实际完成(终验)">{fmtDate(detail.actualFinishDate)}</Descriptions.Item>
        <Descriptions.Item label="创建/更新时间">
          {fmtDateTime(detail.createTime)} / {fmtDateTime(detail.updateTime)}
        </Descriptions.Item>
        <Descriptions.Item label="建设内容" span={2}>
          {detail.contentSummary || '-'}
        </Descriptions.Item>
        <Descriptions.Item label="备注" span={2}>
          {detail.remark || '-'}
        </Descriptions.Item>
      </Descriptions>
      <ProjectOverviewPanel projectId={detail.id} overview={detail.overview} canEdit={canEdit} onSaved={reload} />
    </Card>
  );

  // 资金汇总：按实际合同/付款数据实时计算（登记合同/付款后 reload 即刷新，与列表/详情口径一致）
  const totalFromContracts = contracts.reduce((s, c) => s + (c.contractAmount || 0) + (c.changeAmount || 0), 0);
  const paidFromPayments = payments.reduce((s, p) => s + (p.paidAmount || 0), 0);

  const fundSummary = (
    <Row gutter={12} style={{ marginBottom: 12 }}>
      <Col span={6}>
        <Card size="small">预算金额：<b>{fmtMoney(detail.budgetAmount)}</b></Card>
      </Col>
      <Col span={6}>
        <Card size="small">合同总额：<b>{fmtMoney(totalFromContracts)}</b></Card>
      </Col>
      <Col span={6}>
        <Card size="small">累计已付：<b style={{ color: '#1677ff' }}>{fmtMoney(paidFromPayments)}</b></Card>
      </Col>
      <Col span={6}>
        <Card size="small">
          待付：<b style={{ color: '#fa541c' }}>{fmtMoney(Math.max(totalFromContracts - paidFromPayments, 0))}</b>
        </Card>
      </Col>
    </Row>
  );

  /* ==================== 资金情况：以「付款」为主线 ====================
   * 设计取舍（为什么是"表格 + 可展开行"而不是纯折叠卡片）：
   *   ① 资金情况最常见的动作是"横向对比"——哪几笔还没付、金额对不对、日期排不排得过来；
   *      表格列天然对齐，折叠卡片的标题区放不下这些需要对齐的信息；
   *   ② 折叠项只承载**关联信息**（收款账户、报销附件、过程留痕），
   *      不与列里已展示的基本信息重复，展开才有意义；
   *   ③ 列宽固定，长文件名/长合同名不会把版面撑乱。
   * 一条记录 = 一笔付款；合同只作为该笔付款的归属方出现（不再以合同为父节点组织）。
   */


  /** 单笔付款的凭证附件 */
  const payVouchersOf = (pay: PaymentItem) =>
    attachments.filter((a) => a.bizType === 'PAYMENT' && a.bizId === pay.id);

  /** 报销所需附件齐备情况（字典 PAY_REQUIRED_ATTACH 配置要求，界面据此提示补件） */
  const payChecklistOf = (pay: PaymentItem) => {
    const atts = payVouchersOf(pay);
    return payRequiredAtts.map((r) => ({
      code: r.code,
      name: r.name,
      items: atts.filter((a) => a.attachType === r.code),
    }));
  };

  /** 缺件判断：只有"已付款"才要求凭证齐备；未付款缺件属正常，不算问题 */
  const payMissingDocs = (pay: PaymentItem): string[] => {
    if (pay.status === 'UNPAID' || payRequiredAtts.length === 0) return [];
    const have = new Set(payVouchersOf(pay).map((a) => a.attachType));
    return payRequiredAtts.filter((r) => !have.has(r.code)).map((r) => r.name);
  };


  const filteredPaid = filteredPayments.reduce((s, p) => s + (p.paidAmount || 0), 0);
  const unboundPays = payments.filter((p) => !p.contractId);
  const riskyPays = payments.filter((p) => payMissingDocs(p).length > 0);

  const payColumns: ColumnsType<PaymentItem> = [
    {
      title: '付款节点',
      dataIndex: 'nodeName',
      width: 200,
      render: (_, p) => {
        const n = p.nodeCode ? payNodeTag(p.nodeCode) : null;
        return (
          <div>
            <Space size={6} wrap>
              <b>{p.nodeName || p.nodeCode}</b>
              {n ? (
                <Tag color={n.color} style={{ marginInlineEnd: 0 }}>
                  {n.text}
                </Tag>
              ) : null}
            </Space>
            {p.conditionDesc ? (
              <div style={{ fontSize: 12, color: '#8c8c8c', marginTop: 2 }}>{p.conditionDesc}</div>
            ) : null}
          </div>
        );
      },
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 96,
      render: (v: string) => {
        const m = PAYMENT_STATUS[v];
        return m ? <Tag color={m.color}>{m.text}</Tag> : v;
      },
    },
    {
      title: '实付 / 计划(元)',
      key: 'amount',
      width: 150,
      align: 'right',
      render: (_, p) => (
        <div>
          <b style={{ fontSize: 15 }}>{fmtMoney(p.paidAmount || 0)}</b>
          <div style={{ fontSize: 12, color: '#8c8c8c' }}>计划 {fmtMoney(p.planAmount || 0)}</div>
        </div>
      ),
    },
    {
      title: '付款日期',
      key: 'payDate',
      width: 135,
      render: (_, p) =>
        p.paidDate ? (
          fmtDate(p.paidDate)
        ) : p.planDate ? (
          <span style={{ color: '#8c8c8c' }}>计划 {fmtDate(p.planDate)}</span>
        ) : (
          <span style={{ color: '#bfbfbf' }}>—</span>
        ),
    },
    {
      title: '付款方式',
      dataIndex: 'payMethod',
      width: 108,
      render: (v?: string | null) => {
        const m = payMethodTag(v);
        return v ? <Tag color={m.color}>{m.text}</Tag> : <span style={{ color: '#bfbfbf' }}>—</span>;
      },
    },
    {
      title: '关联合同',
      dataIndex: 'contractId',
      width: 210,
      ellipsis: true,
      render: (v?: number | null) => {
        const c = v != null ? contractById.get(v) : undefined;
        if (!c) {
          return (
            <Tooltip title="该付款未关联合同，请核实付款依据">
              <Tag color="warning">未关联合同</Tag>
            </Tooltip>
          );
        }
        const t = contractTypeTag(c.contractType);
        return (
          <Space size={4} wrap>
            <Tag color={t.color} style={{ marginInlineEnd: 0 }}>
              {t.text}
            </Tag>
            <span title={c.name}>{c.name}</span>
          </Space>
        );
      },
    },
    {
      title: '收款方',
      key: 'payee',
      width: 170,
      ellipsis: true,
      render: (_, p) => {
        const c = p.contractId != null ? contractById.get(p.contractId) : undefined;
        const name = p.payeeName || c?.vendorName;
        return name || <span style={{ color: '#bfbfbf' }}>—</span>;
      },
    },
    {
      title: '报销凭证',
      key: 'docs',
      width: 110,
      align: 'center',
      render: (_, p) => {
        const atts = payVouchersOf(p);
        if (payRequiredAtts.length === 0) {
          return atts.length ? (
            <Tag color="blue">{atts.length} 个附件</Tag>
          ) : (
            <span style={{ color: '#bfbfbf' }}>—</span>
          );
        }
        const miss = payMissingDocs(p);
        const ok = payRequiredAtts.length - miss.length;
        const color =
          p.status === 'UNPAID' ? 'default' : miss.length === 0 ? 'success' : ok === 0 ? 'error' : 'warning';
        return (
          <Tooltip
            title={
              p.status === 'UNPAID'
                ? '尚未付款；付款后需补齐报销附件'
                : miss.length
                  ? `缺：${miss.join('、')}`
                  : '报销附件齐备'
            }
          >
            <Tag color={color}>
              {ok}/{payRequiredAtts.length}
            </Tag>
          </Tooltip>
        );
      },
    },
    {
      title: '操作',
      key: 'op',
      width: 200,
      fixed: 'right',
      render: (_, row) =>
        canManagePay || canEdit ? (
          <Space size={0}>
            {canManagePay && (
              <Button size="small" type="link" onClick={() => setPayModal({ open: true, item: row })}>
                编辑
              </Button>
            )}
            {canEdit && (
              <Button
                size="small"
                type="link"
                icon={<PaperClipOutlined />}
                onClick={() =>
                  row.id &&
                  setUpload({
                    open: true,
                    bizType: 'PAYMENT',
                    bizId: row.id,
                    label: `付款凭证：${row.nodeName}`,
                  })
                }
              >
                凭证
              </Button>
            )}
            {canManagePay && (
              <Button
                size="small"
                type="link"
                danger
                onClick={() => {
                  Modal.confirm({
                    title: '删除付款记录',
                    content: `确定删除「${row.nodeName}」这条付款记录吗？（已上传的凭证附件不会被删除）`,
                    okButtonProps: { danger: true },
                    onOk: async () => {
                      await paymentApi.remove(row.id!);
                      reload();
                    },
                  });
                }}
              >
                删除
              </Button>
            )}
          </Space>
        ) : null,
    },
  ];

  /** 展开行：只放"关联信息"——付款明细留痕、收款账户、报销附件、已传凭证 */
  const renderPayDetail = (p: PaymentItem) => {
    const c = p.contractId != null ? contractById.get(p.contractId) : undefined;
    const atts = payVouchersOf(p);
    const checklist = payChecklistOf(p);
    const miss = payMissingDocs(p);
    const paid = p.paidAmount || 0;
    const plan = p.planAmount || 0;
    const diff = plan - paid;
    return (
      <div style={{ padding: '8px 12px 10px 44px', background: '#fafafa' }}>
        <Row gutter={16}>
          <Col span={13}>
            <Descriptions size="small" column={2} bordered title="付款明细与留痕">
              <Descriptions.Item label="计划金额">{fmtMoney(plan)} 元</Descriptions.Item>
              <Descriptions.Item label="实付金额">
                <b>{fmtMoney(paid)}</b> 元
              </Descriptions.Item>
              <Descriptions.Item label="计划付款日">{fmtDate(p.planDate) || '—'}</Descriptions.Item>
              <Descriptions.Item label="实际付款日">{fmtDate(p.paidDate) || '—'}</Descriptions.Item>
              <Descriptions.Item label="与计划差额">
                {plan === 0 ? (
                  <span style={{ color: '#bfbfbf' }}>—</span>
                ) : diff === 0 ? (
                  <Tag color="success">与计划一致</Tag>
                ) : (
                  <span style={{ color: '#fa8c16' }}>
                    {diff > 0 ? '少付 ' : '多付 '}
                    {fmtMoney(Math.abs(diff))} 元
                  </span>
                )}
              </Descriptions.Item>
              <Descriptions.Item label="付款进度">
                {plan > 0 ? `${Math.round((paid / plan) * 100)}%` : '—'}
              </Descriptions.Item>
              <Descriptions.Item label="付款方式">{payMethodTag(p.payMethod).text}</Descriptions.Item>
              <Descriptions.Item label="经办人">{p.handler || '—'}</Descriptions.Item>
              <Descriptions.Item label="发票号">{p.invoiceNo || '—'}</Descriptions.Item>
              <Descriptions.Item label="凭证/报销单号">{p.voucherNo || '—'}</Descriptions.Item>
              <Descriptions.Item label="触发条件" span={2}>
                {p.conditionDesc || '—'}
              </Descriptions.Item>
              <Descriptions.Item label="备注" span={2}>
                {p.remark || '—'}
              </Descriptions.Item>
            </Descriptions>
          </Col>
          <Col span={11}>
            {/* 收款账户：付款前必须核对，黄底高亮；付款记录保存的是"付款当时"的账户快照 */}
            <Card
              size="small"
              title="本次付款的收款账户"
              style={{ borderColor: '#ffe58f', background: '#fffbf0', marginBottom: 12 }}
            >
              {p.payeeAccount || p.payeeName || p.payeeBank ? (
                <Descriptions size="small" column={1} colon={false}>
                  <Descriptions.Item label="收款户名">{p.payeeName || '—'}</Descriptions.Item>
                  <Descriptions.Item label="开户银行">{p.payeeBank || '—'}</Descriptions.Item>
                  <Descriptions.Item label="银行账号">
                    <span style={{ fontFamily: 'monospace', fontWeight: 600 }}>{p.payeeAccount || '—'}</span>
                  </Descriptions.Item>
                </Descriptions>
              ) : (
                <div style={{ fontSize: 12, color: '#8c8c8c' }}>
                  未记录本次付款的收款账户。
                  {c && (c.payeeAccount || c.payeeName) ? (
                    <div style={{ marginTop: 6 }}>
                      合同登记的账户：{c.payeeName || '—'} / {c.payeeBank || '—'} /{' '}
                      <span style={{ fontFamily: 'monospace' }}>{c.payeeAccount || '—'}</span>
                      <div style={{ color: '#fa8c16', marginTop: 4 }}>
                        建议在付款记录里留下账户快照——合同账户可能中途变更，事后核对以当时为准。
                      </div>
                    </div>
                  ) : null}
                </div>
              )}
            </Card>

            {/* 报销所需附件清单：缺件直接影响报账，红黄两档提示 */}
            <Card
              size="small"
              title="报销所需附件"
              style={{ borderColor: miss.length ? '#ffccc7' : undefined }}
            >
              {payRequiredAtts.length === 0 ? (
                <span style={{ fontSize: 12, color: '#8c8c8c' }}>
                  尚未配置所需附件清单（字典 PAY_REQUIRED_ATTACH，可在「系统管理 → 基础字典」维护）
                </span>
              ) : (
                <Space direction="vertical" size={6} style={{ width: '100%' }}>
                  {checklist.map((item) => {
                    const uploaded = item.items.length > 0;
                    const needPay = p.status !== 'UNPAID';
                    return (
                      <div
                        key={item.code}
                        style={{ display: 'flex', alignItems: 'center', gap: 6, fontSize: 13 }}
                      >
                        {uploaded ? (
                          <CheckCircleOutlined style={{ color: '#52c41a' }} />
                        ) : (
                          <CloseCircleOutlined style={{ color: needPay ? '#ff4d4f' : '#bfbfbf' }} />
                        )}
                        <span>{item.name}</span>
                        {uploaded ? (
                          <Tag color="success" style={{ marginInlineEnd: 0 }}>
                            {item.items.length} 份
                          </Tag>
                        ) : needPay ? (
                          <Tag color="error" style={{ marginInlineEnd: 0 }}>
                            缺失
                          </Tag>
                        ) : (
                          <Tag style={{ marginInlineEnd: 0 }}>待补</Tag>
                        )}
                        {!uploaded && canEdit && p.id ? (
                          <Button
                            size="small"
                            type="link"
                            style={{ padding: 0, height: 'auto' }}
                            onClick={() =>
                              setUpload({
                                open: true,
                                bizType: 'PAYMENT',
                                bizId: p.id!,
                                label: `付款凭证：${p.nodeName}`,
                                fixedAttachType: item.code,
                              })
                            }
                          >
                            上传
                          </Button>
                        ) : null}
                      </div>
                    );
                  })}
                </Space>
              )}
            </Card>
          </Col>
        </Row>

        {/* 已上传凭证 */}
        <div style={{ marginTop: 12 }}>
          <div style={{ marginBottom: 6, display: 'flex', alignItems: 'center', gap: 8 }}>
            <span style={{ fontSize: 12, color: '#8c8c8c' }}>已上传凭证（{atts.length}）</span>
            {canEdit && p.id ? (
              <Button
                size="small"
                type="primary"
                ghost
                icon={<UploadOutlined />}
                onClick={() =>
                  setUpload({
                    open: true,
                    bizType: 'PAYMENT',
                    bizId: p.id!,
                    label: `付款凭证：${p.nodeName}`,
                  })
                }
              >
                上传凭证
              </Button>
            ) : null}
          </div>
          {atts.length ? (
            <Space size={[10, 10]} wrap>
              {atts.map((a) => (
                <Space key={a.id} size={4}>
                  <Tag color={fileExtTag(a.fileExt).color} style={{ marginInlineEnd: 0 }}>
                    {fileExtTag(a.fileExt).text}
                  </Tag>
                  <Button
                    size="small"
                    type="link"
                    icon={<FileTextOutlined />}
                    onClick={() => openAttachmentPreview(a)}
                    style={{ paddingLeft: 0 }}
                  >
                    {a.fileName.length > 24 ? a.fileName.slice(0, 24) + '…' : a.fileName}
                  </Button>
                  {a.attachType ? <Tag>{attachTypeName(a.attachType)}</Tag> : null}
                  <AttachmentAvailabilityTag available={availability[a.id]} />
                  <span style={{ fontSize: 12, color: '#bfbfbf' }}>{fmtFileSize(a.fileSize)}</span>
                  <a href={attachmentUrl(a.id)} download={a.fileName} onClick={guardDownload(a)}>
                    <DownloadOutlined style={{ color: '#8c8c8c' }} />
                  </a>
                </Space>
              ))}
            </Space>
          ) : (
            <span style={{ fontSize: 12, color: '#bfbfbf' }}>暂无凭证附件</span>
          )}
        </div>
      </div>
    );
  };

  const fundContent = (
    <div>
      {fundSummary}

      {(unboundPays.length > 0 || riskyPays.length > 0) && (
        <Alert
          type="warning"
          showIcon
          style={{ marginBottom: 12 }}
          message={
            <span style={{ fontSize: 13 }}>
              {unboundPays.length > 0 && (
                <span>
                  有 <b>{unboundPays.length}</b> 笔付款未关联合同
                </span>
              )}
              {unboundPays.length > 0 && riskyPays.length > 0 ? '；' : ''}
              {riskyPays.length > 0 && (
                <span>
                  有 <b>{riskyPays.length}</b> 笔已付款的报销附件不齐
                </span>
              )}
              ，请核实（展开对应行可查看缺哪几项）。
            </span>
          }
        />
      )}

      {/* 工具条：新增 / 筛选 */}
      <div
        style={{
          marginBottom: 12,
          display: 'flex',
          justifyContent: 'space-between',
          alignItems: 'center',
          flexWrap: 'wrap',
          gap: 8,
        }}
      >
        <Space wrap>
          {canManagePay && (
            <Button type="primary" icon={<PlusOutlined />} onClick={() => setPayModal({ open: true, item: null })}>
              登记付款
            </Button>
          )}
          <Select
            mode="multiple"
            allowClear
            placeholder="按状态筛选"
            style={{ minWidth: 170 }}
            value={payStatusSel}
            onChange={setPayStatusSel}
            options={Object.entries(PAYMENT_STATUS).map(([value, m]) => ({ value, label: m.text }))}
          />
          <Select
            allowClear
            placeholder="按合同筛选"
            style={{ minWidth: 220 }}
            value={payContractSel ?? undefined}
            onChange={(v?: number) => setPayContractSel(v ?? null)}
            options={contracts.map((c) => ({
              value: c.id!,
              label: c.name + (c.contractNo ? `（${c.contractNo}）` : ''),
            }))}
          />
          <Input
            allowClear
            placeholder="搜节点 / 经办人 / 发票号"
            style={{ width: 200 }}
            value={payKeyword}
            onChange={(e) => setPayKeyword(e.target.value)}
          />
        </Space>
        <span style={{ fontSize: 12, color: '#8c8c8c' }}>
          共 {filteredPayments.length} 笔 · 实付合计{' '}
          <b style={{ color: '#1677ff' }}>{fmtMoney(filteredPaid)}</b> 元
        </span>
      </div>

      {payments.length === 0 ? (
        <Card size="small">
          <Empty description="尚未登记付款记录（付款需先有合同：合同管理 → 登记合同）" />
        </Card>
      ) : filteredPayments.length === 0 ? (
        <Card size="small">
          <Empty description="没有符合筛选条件的付款记录" />
        </Card>
      ) : (
        <Table<PaymentItem>
          rowKey={(r) => r.id ?? `new-${r.nodeCode}-${r.contractId ?? 'none'}`}
          columns={payColumns}
          dataSource={filteredPayments}
          pagination={false}
          size="small"
          scroll={{ x: 1300 }}
          expandable={{
            expandedRowRender: renderPayDetail,
            // 默认收起：一屏能看全所有付款，需要核对哪笔再展开（展开内容较重）
            defaultExpandedRowKeys: [],
          }}
        />
      )}
    </div>
  );

  // ── 合同管理 tab：只做"合同登记 + 合同附件" ──────────────────────
  // 付款明细不在这里重复展示（挪到「资金情况」），此处只给合同级的付款进度结论。
  const contractManageContent = (
    <div>
      <div
        style={{
          marginBottom: 12,
          display: 'flex',
          justifyContent: 'space-between',
          alignItems: 'center',
          flexWrap: 'wrap',
          gap: 8,
        }}
      >
        <Space>
          <Button type="primary" icon={<PlusOutlined />} onClick={() => openContractForm(null)}>
            登记合同
          </Button>
          <span style={{ fontSize: 12, color: '#8c8c8c' }}>
            一个项目可签多份合同（施工主合同、第三方测评、方案评估、监理服务、预算编制…）
          </span>
        </Space>
        <span style={{ fontSize: 12, color: '#8c8c8c' }}>
          共 {contracts.length} 份 · 合同总额{' '}
          <b>{fmtMoney(contracts.reduce((s, c) => s + (c.contractAmount || 0), 0))}</b> 元
        </span>
      </div>

      {unassigned.length ? (
        <Alert
          type="warning"
          showIcon
          style={{ marginBottom: 10 }}
          message={`有 ${unassigned.length} 项从附件解析出的合同信息尚未归属合同`}
          description="项目里已有合同，为避免重复建档，这几项没有自动写入。请点右侧按钮指定归属合同（也可先登记新合同再回来认领）。"
          action={
            <Button
              size="small"
              onClick={() => {
                const first = unassigned[0];
                setSuggestModal({
                  contractId: 0,
                  suggestion: first,
                  fields: JSON.parse(first.fieldsJson || '[]') as ContractSuggestionField[],
                });
                setPickedKeys((JSON.parse(first.fieldsJson || '[]') as ContractSuggestionField[]).map((f) => f.key));
                setAssignContractId(contracts.length === 1 ? contracts[0].id! : null);
              }}
            >
              去归属
            </Button>
          }
        />
      ) : null}

      {contracts.length === 0 ? (
        <Empty description="尚未登记合同" />
      ) : (
        <Collapse
          defaultActiveKey={contracts.length ? [String(contracts[0].id)] : []}
          items={contracts.map((c) => {
            const rows = payments.filter((p) => p.contractId === c.id);
            const paid = rows.reduce((s, p) => s + (p.paidAmount || 0), 0);
            const paidCnt = rows.filter((p) => p.status === 'PAID' || (p.paidAmount || 0) > 0).length;
            const typeTag = contractTypeTag(c.contractType);
            const stateTag = contractStatusTag(c.contractStatus);
            const pct = c.contractAmount
              ? Math.min(100, Math.round((paid / c.contractAmount) * 100))
              : 0;
            const cAtts = attachments.filter((a) => a.bizType === 'CONTRACT' && a.bizId === c.id);
            return {
              key: String(c.id),
              label: (
                <Space wrap size={8}>
                  <b>{c.name}</b>
                  <Tag color={typeTag.color}>{typeTag.text}</Tag>
                  {c.contractStatus ? <Tag color={stateTag.color}>{stateTag.text}</Tag> : null}
                  {c.contractNo ? <Tag>{c.contractNo}</Tag> : null}
                  <span style={{ fontSize: 12 }}>
                    合同金额 <b>{fmtMoney(c.contractAmount)}</b> 元
                  </span>
                  <span style={{ fontSize: 12, color: '#1677ff' }}>
                    已付 {fmtMoney(paid)} 元（{pct}%）
                  </span>
                  {c.vendorName ? (
                    <span style={{ fontSize: 12, color: '#8c8c8c' }}>乙方：{c.vendorName}</span>
                  ) : null}
                  <Tag color={cAtts.length ? 'blue' : 'default'} style={{ marginInlineEnd: 0 }}>
                    附件 {cAtts.length}
                  </Tag>
                  {suggests[c.id!]?.length ? (
                    // 待确认角标：解析完成后自动出现。点它不会展开/收起折叠面板（stopPropagation）
                    <Tag
                      color="gold"
                      style={{ cursor: 'pointer', marginInlineEnd: 0 }}
                      onClick={(e) => {
                        e.stopPropagation();
                        const first = suggests[c.id!][0];
                        setSuggestModal({
                          contractId: c.id!,
                          suggestion: first,
                          fields: JSON.parse(first.fieldsJson || '[]') as ContractSuggestionField[],
                        });
                        setPickedKeys((JSON.parse(first.fieldsJson || '[]') as ContractSuggestionField[]).map((f) => f.key));
                      }}
                    >
                      待确认 {suggests[c.id!].length} 项合同信息
                    </Tag>
                  ) : null}
                </Space>
              ),
              extra: canManagePay ? (
                <div onClick={(e) => e.stopPropagation()}>
                  <Space size={0}>
                    <Button size="small" type="link" onClick={() => openContractForm(c)}>
                      编辑
                    </Button>
                    <Popconfirm
                      title="删除该合同？"
                      description="付款记录不会被删除，但会解除与该合同的关联。"
                      onConfirm={async () => {
                        await contractApi.remove(c.id!);
                        message.success('合同已删除');
                        reload();
                      }}
                    >
                      <Button size="small" type="link" danger>
                        删除
                      </Button>
                    </Popconfirm>
                  </Space>
                </div>
              ) : undefined,
              children: (
                <div>
                  {/* ① 合同双方 —— 最要紧的信息放最上面 */}
                  <Row gutter={16} style={{ marginBottom: 12 }}>
                    <Col span={12}>
                      <Card size="small" title="合同双方">
                        <div style={{ marginBottom: 8 }}>
                          <div style={{ color: '#8c8c8c', fontSize: 12 }}>甲方（建设单位）</div>
                          <div style={{ fontWeight: 600, fontSize: 15 }}>{c.partyA || '—'}</div>
                        </div>
                        <div>
                          <div style={{ color: '#8c8c8c', fontSize: 12 }}>乙方（承接单位）</div>
                          <div style={{ fontWeight: 600, fontSize: 15 }}>{c.vendorName || '—'}</div>
                          {c.vendorContact ? (
                            <span style={{ fontSize: 12, color: '#8c8c8c' }}>{c.vendorContact}</span>
                          ) : null}
                        </div>
                      </Card>
                    </Col>
                    <Col span={12}>
                      <Card size="small" title="关键时间">
                        <Descriptions column={1} size="small" colon={false}>
                          <Descriptions.Item label="签订日期">
                            {fmtDate(c.signDate) || '—'}
                          </Descriptions.Item>
                          <Descriptions.Item label="生效日期">
                            {fmtDate(c.effectiveDate) || '—'}
                          </Descriptions.Item>
                          <Descriptions.Item label="工期">
                            {c.startDate || c.endDate
                              ? `${fmtDate(c.startDate) || '—'} ~ ${fmtDate(c.endDate) || '—'}`
                              : '—'}
                          </Descriptions.Item>
                        </Descriptions>
                      </Card>
                    </Col>
                  </Row>

                  {/* ② 付款账户 —— 单独成块、账号用等宽字体，付款前必须核对 */}
                  <Card
                    size="small"
                    title="合同付款账户"
                    style={{ marginBottom: 12, borderColor: '#ffe58f', background: '#fffbf0' }}
                  >
                    {c.payeeAccount || c.payeeName || c.payeeBank ? (
                      <Descriptions column={3} size="small">
                        <Descriptions.Item label="收款户名">{c.payeeName || '—'}</Descriptions.Item>
                        <Descriptions.Item label="开户银行">{c.payeeBank || '—'}</Descriptions.Item>
                        <Descriptions.Item label="银行账号">
                          <span style={{ fontFamily: 'monospace', fontWeight: 600, fontSize: 14 }}>
                            {c.payeeAccount || '—'}
                          </span>
                        </Descriptions.Item>
                      </Descriptions>
                    ) : (
                      <span style={{ color: '#bfbfbf' }}>未填写收款账户信息</span>
                    )}
                  </Card>

                  {/* ③ 金额 / 质保 / 验收标准 */}
                  <Descriptions bordered size="small" column={4} style={{ marginBottom: 14 }}>
                    <Descriptions.Item label="合同金额">
                      <b>{fmtMoney(c.contractAmount)}</b> 元
                    </Descriptions.Item>
                    <Descriptions.Item label="中标金额">
                      {c.bidAmount ? `${fmtMoney(c.bidAmount)} 元` : '—'}
                    </Descriptions.Item>
                    <Descriptions.Item label="变更金额">
                      {c.changeAmount ? `${fmtMoney(c.changeAmount)} 元` : '—'}
                    </Descriptions.Item>
                    <Descriptions.Item label="结算金额">
                      {c.settleAmount ? `${fmtMoney(c.settleAmount)} 元` : '—'}
                    </Descriptions.Item>
                    <Descriptions.Item label="质保金">
                      {c.warrantyAmount ? `${fmtMoney(c.warrantyAmount)} 元` : '—'}
                    </Descriptions.Item>
                    <Descriptions.Item label="质保期">
                      {c.warrantyMonths ? `${c.warrantyMonths} 个月` : '—'}
                    </Descriptions.Item>
                    <Descriptions.Item label="验收标准" span={2}>
                      {c.acceptanceStandard || '—'}
                    </Descriptions.Item>
                  </Descriptions>

                  {/* ④ 付款进度结论（明细在「资金情况」，此处不重复列表） */}
                  <div
                    style={{
                      marginBottom: 14,
                      padding: '8px 12px',
                      background: '#fafafa',
                      borderRadius: 6,
                      display: 'flex',
                      justifyContent: 'space-between',
                      alignItems: 'center',
                      flexWrap: 'wrap',
                      gap: 8,
                    }}
                  >
                    <Space wrap size={16} style={{ fontSize: 12 }}>
                      <span>
                        付款节点 <b>{rows.length}</b> 个
                      </span>
                      <span>
                        已付 <b style={{ color: '#1677ff' }}>{fmtMoney(paid)}</b> 元（{pct}%）
                      </span>
                      <span>
                        待付{' '}
                        <b style={{ color: '#fa541c' }}>
                          {fmtMoney(Math.max((c.contractAmount || 0) - paid, 0))}
                        </b>{' '}
                        元
                      </span>
                      <span style={{ color: '#8c8c8c' }}>
                        已付款 {paidCnt}/{rows.length} 笔
                      </span>
                    </Space>
                    <span style={{ fontSize: 12, color: '#8c8c8c' }}>
                      付款明细与报销凭证请到「资金情况」查看
                    </span>
                  </div>

                  {/* ⑤ 合同附件：合同正本 + 法务意见 / 会签表 / 授权委托 / 履约保函等关联件 */}
                  <Card
                    size="small"
                    title={`合同附件（${cAtts.length}）`}
                    extra={
                      canEdit ? (
                        <Button
                          size="small"
                          type="primary"
                          ghost
                          icon={<UploadOutlined />}
                          onClick={() =>
                            setUpload({
                              open: true,
                              bizType: 'CONTRACT',
                              bizId: c.id!,
                              label: c.name,
                            })
                          }
                        >
                          上传合同附件
                        </Button>
                      ) : undefined
                    }
                  >
                    {cAtts.length ? (
                      <div>
                        {CONTRACT_ATTACH_GROUPS.map((g) => {
                          const items = cAtts.filter((a) => contractAttachGroupOf(a.attachType) === g.key);
                          if (!items.length) return null;
                          return (
                            <div key={g.key} style={{ marginBottom: 10 }}>
                              <div style={{ fontSize: 12, color: '#8c8c8c', marginBottom: 4 }}>
                                {contractAttachGroupTitle(g.key)}（{items.length}）
                              </div>
                              <Space size={[10, 8]} wrap>
                                {items.map((a) => (
                                  <Space key={a.id} size={4}>
                                    <Tag color={fileExtTag(a.fileExt).color} style={{ marginInlineEnd: 0 }}>
                                      {fileExtTag(a.fileExt).text}
                                    </Tag>
                                    <Button
                                      size="small"
                                      type="link"
                                      icon={<FileTextOutlined />}
                                      onClick={() => openAttachmentPreview(a)}
                                      style={{ paddingLeft: 0 }}
                                    >
                                      {a.fileName.length > 24 ? a.fileName.slice(0, 24) + '…' : a.fileName}
                                    </Button>
                                    {a.attachType ? <Tag>{attachTypeName(a.attachType)}</Tag> : null}
                                    <AttachmentAvailabilityTag available={availability[a.id]} />
                                    <a href={attachmentUrl(a.id)} download={a.fileName} onClick={guardDownload(a)}>
                                      <DownloadOutlined style={{ color: '#8c8c8c' }} />
                                    </a>
                                  </Space>
                                ))}
                              </Space>
                            </div>
                          );
                        })}
                      </div>
                    ) : (
                      <Empty
                        image={Empty.PRESENTED_IMAGE_SIMPLE}
                        description="暂无合同附件（可上传合同正本、法务意见书、合同会签表、授权委托书、履约保函等）"
                      />
                    )}
                  </Card>

                  {(c.scopeRemark || c.remark) && (
                    <div style={{ marginTop: 10, fontSize: 12, color: '#8c8c8c' }}>
                      {c.scopeRemark ? <div>范围说明：{c.scopeRemark}</div> : null}
                      {c.remark ? <div>备注：{c.remark}</div> : null}
                    </div>
                  )}
                </div>
              ),
            };
          })}
        />
      )}
    </div>
  );


  // ── V10：项目分工 tab ──────────────────────────────────────────
  const divisionContent = (() => {
    // 后端返回扁平列表，这里组装成 Table 的树形数据（模块 → 子模块）
    const build = (pid: number | null): ProjectDivisionItem[] =>
      divisions
        .filter((d) => (d.parentId ?? null) === pid)
        .map((d) => {
          const kids = build(d.id ?? null);
          return kids.length ? { ...d, children: kids } : { ...d };
        });
    const treeData = build(null);

    const countBy = (s: string) => divisions.filter((d) => d.status === s).length;

    const columns: ColumnsType<ProjectDivisionItem> = [
      { title: '模块 / 子模块', dataIndex: 'name', key: 'name', width: 240 },
      {
        title: '负责方',
        dataIndex: 'ownerSide',
        key: 'ownerSide',
        width: 90,
        render: (v?: string | null) => {
          if (!v) return '—';
          const m = ownerSideTag(v);
          return <Tag color={m.color}>{m.text}</Tag>;
        },
      },
      {
        title: '负责人（甲 / 乙）',
        key: 'owners',
        width: 150,
        render: (_, r) => (
          <div style={{ fontSize: 12 }}>
            <div>甲：{r.ownerName || '—'}</div>
            <div>乙：{r.vendorOwner || '—'}</div>
          </div>
        ),
      },
      {
        title: '计划（开发 / 调试 / 上线）',
        key: 'plan',
        width: 200,
        render: (_, r) => (
          <div style={{ fontSize: 12 }}>
            <div>开发：{fmtDate(r.planDevDate) || '—'}</div>
            <div>调试：{fmtDate(r.planTestDate) || '—'}</div>
            <div>上线：{fmtDate(r.planOnlineDate) || '—'}</div>
          </div>
        ),
      },
      {
        title: '进度',
        dataIndex: 'progress',
        key: 'progress',
        width: 150,
        render: (v?: number | null) => (
          <Progress percent={v ?? 0} size="small" status={v === 100 ? 'success' : 'active'} />
        ),
      },
      {
        title: '状态',
        dataIndex: 'status',
        key: 'status',
        width: 100,
        render: (v?: string | null) => {
          if (!v) return '—';
          const m = divisionStatusTag(v);
          return <Tag color={m.color}>{m.text}</Tag>;
        },
      },
      { title: '备注', dataIndex: 'remark', key: 'remark', ellipsis: true },
      {
        title: '操作',
        key: 'op',
        width: 170,
        render: (_, r) => (
          <Space size={0}>
            <Button size="small" type="link" onClick={() => openDivisionForm(r, null)}>
              编辑
            </Button>
            <Button size="small" type="link" onClick={() => openDivisionForm(null, r.id ?? null)}>
              加子模块
            </Button>
            <Popconfirm
              title="删除该分工？"
              description="其下的子模块会一并删除。"
              onConfirm={async () => {
                await divisionApi.remove(r.id!);
                message.success('已删除');
                reload();
              }}
            >
              <Button size="small" type="link" danger>
                删除
              </Button>
            </Popconfirm>
          </Space>
        ),
      },
    ];

    return (
      <div>
        <div
          style={{
            marginBottom: 12,
            display: 'flex',
            justifyContent: 'space-between',
            alignItems: 'center',
            flexWrap: 'wrap',
            gap: 8,
          }}
        >
          <Space>
            <Button type="primary" icon={<PlusOutlined />} onClick={() => openDivisionForm(null, null)}>
              新增分工
            </Button>
            <span style={{ fontSize: 12, color: '#8c8c8c' }}>
              按「模块 → 子模块」登记：谁负责、计划什么时候完成、现在到哪一步
            </span>
          </Space>
          <Space size={14} style={{ fontSize: 12 }}>
            <span>
              共 <b>{divisions.length}</b> 项
            </span>
            <span style={{ color: '#52c41a' }}>已完成 {countBy('DONE')}</span>
            <span style={{ color: '#1677ff' }}>进行中 {countBy('DOING')}</span>
            <span style={{ color: '#ff4d4f' }}>风险 {countBy('RISK')}</span>
          </Space>
        </div>
        {divisions.length === 0 ? (
          <Empty description="尚未登记项目分工" />
        ) : (
          <Table
            rowKey="id"
            size="small"
            columns={columns}
            dataSource={treeData}
            pagination={false}
            defaultExpandAllRows
          />
        )}
      </div>
    );
  })();

  /** 逐个触发解析（串行：解析是重活，同时扔几十个只会让队列更难看清进度） */
  const reparseAllPending = async () => {
    for (const aid of aiPendingIds) {
      await aiStatus.reparse(aid);
    }
    message.success(`已提交 ${aiPendingIds.length} 个附件的解析任务，可在「AI 与知识库 → 任务队列」查看进度`);
  };

  const attachContent = (() => {
    const visible = grouped.filter((g) => {
      if (attachTypeFilter?.length && !g.items.some((it) => !!it.attachType && attachTypeFilter.includes(it.attachType)))
        return false;
      if (groupFilter?.length && !groupFilter.includes(g.title)) return false;
      return true;
    });
    const groupOptions = grouped.map((g) => ({ value: g.title, label: g.title }));
    return (
      <Card size="small">
        <Space wrap style={{ marginBottom: 12 }}>
          {canUpload && (
            <Button
              type="primary"
              icon={<UploadOutlined />}
              onClick={() =>
                setUpload({ open: true, bizType: 'PROJECT', bizId: Number(id), label: isContainer ? '总项目公用附件' : '项目级附件' })
              }
            >
              上传附件（项目级）
            </Button>
          )}
          {/* 统一的上传入口：随时查看后台进度与历史记录（不依赖上传弹窗是否打开） */}
          <UploadTaskCenter />
          {/*
            批量补解析：只处理"未解析/解析失败"的附件——这两种才是真的没被 AI 读到；
            不加"全部重解析"，避免一次点击把整个项目的附件重新排队（成本高且没必要）。
          */}
          {canUpload && aiPendingIds.length > 0 ? (
            <Tooltip title="对尚未入库或上次解析失败的附件逐个触发解析；解析在后台进行">
              <Button
                icon={<RobotOutlined />}
                loading={aiStatus.parsingIds.length > 0}
                onClick={() => void reparseAllPending()}
              >
                解析未入库附件（{aiPendingIds.length}）
              </Button>
            </Tooltip>
          ) : null}
          {aiStatus.error ? (
            <Tooltip title={aiStatus.error}>
              <Tag color="warning">AI 服务不可用，附件索引状态暂时读不到</Tag>
            </Tooltip>
          ) : null}
          <Select
            mode="multiple"
            allowClear
            placeholder="文档类别"
            style={{ width: 200 }}
            value={attachTypeFilter}
            onChange={(v) => setAttachTypeFilter(v as string[])}
            options={attachTypes.map((d) => ({ value: d.code, label: d.name }))}
            maxTagCount="responsive"
          />
          <Select
            mode="multiple"
            allowClear
            placeholder="按归属过滤"
            style={{ width: 220 }}
            value={groupFilter}
            onChange={(v) => setGroupFilter(v as string[])}
            options={groupOptions}
            maxTagCount="responsive"
          />
        </Space>
        {grouped.length === 0 ? (
          <Empty description="暂无附件" />
        ) : visible.length === 0 ? (
          <Empty description="没有符合当前过滤条件的附件" />
        ) : (
          <Collapse
            key={visible.map((g) => g.title).join('|')}
            defaultActiveKey={visible.map((g) => g.title)}
            items={visible.map((g) => ({
              key: g.title,
              label: (
                <Space size={8}>
                  <b style={{ fontSize: 14 }}>{g.title}</b>
                  <span style={{ color: '#8c8c8c', fontSize: 12 }}>{g.items.length} 个文件</span>
                  {canUpload && g.kind !== 'PAYMENT' && g.kind !== 'PARENT' ? (
                    <Button
                      size="small"
                      type="primary"
                      ghost
                      icon={<UploadOutlined />}
                      onClick={(e) => {
                        e.stopPropagation();
                        setUpload({
                          open: true,
                          bizType: g.bizType,
                          bizId: g.bizId,
                          label:
                            g.kind === 'PHASE'
                              ? g.phaseName || '阶段'
                              : g.kind === 'CONTRACT'
                                ? g.title.replace(/^合同：/, '')
                                : isContainer
                                  ? '总项目公用附件'
                                  : '项目级附件',
                        });
                      }}
                    >
                      上传到此{g.kind === 'PHASE' ? '阶段' : g.kind === 'CONTRACT' ? '合同' : ''}
                    </Button>
                  ) : null}
                </Space>
              ),
              children: (
                <List
                  size="small"
                  dataSource={g.items}
                  renderItem={(a) => (
                    <List.Item
                      actions={[
                        <Tooltip key="pv" title="在线预览">
                          <Button
                            size="small"
                            type="link"
                            icon={<EyeOutlined />}
                            onClick={() => openAttachmentPreview(a)}
                          >
                            预览
                          </Button>
                        </Tooltip>,
                        <Tooltip key="dl" title={availability[a.id] === false ? LOCAL_ATTACHMENT_UNREADABLE_TIP : '下载'}>
                          <Button
                            size="small"
                            type="link"
                            icon={<DownloadOutlined />}
                            href={availability[a.id] === false ? undefined : attachmentUrl(a.id)}
                            download={a.fileName}
                            onClick={guardDownload(a)}
                          >
                            下载
                          </Button>
                        </Tooltip>,
                        ...(canEdit
                          ? [
                              <Button
                                key="del"
                                size="small"
                                type="link"
                                danger
                                onClick={() => {
                                  Modal.confirm({
                                    title: '删除附件',
                                    // 2026-11-06：删除已是全链路清理（文件、AI 索引、解析历史一起删），
                                    // 旧文案"保留文件"与实际行为不符，会让人以为还能找回。
                                    content: `确定删除「${a.fileName}」吗？文件、解析产物与检索索引将一并清除，且不可恢复。`,
                                    okButtonProps: { danger: true },
                                    onOk: async () => {
                                      await attachmentApi.remove(a.id);
                                      // docId → attachmentId 的映射缓存必须失效，否则引用还会跳到已删附件
                                      clearDocAttachmentCache();
                                      reload();
                                    },
                                  });
                                }}
                              >
                                删除
                              </Button>,
                            ]
                          : []),
                      ]}
                    >
                      <Space wrap>
                        <FileTextOutlined />
                        <span>{a.fileName}</span>
                        {/* 当前存储里读不到（通常是本地用 local 存储传的）：只在这时打标签 */}
                        <AttachmentAvailabilityTag available={availability[a.id]} compact />
                        {a.attachType ? <Tag>{attachTypeName(a.attachType)}</Tag> : null}
                        {/* AI 索引状态：让用户一眼看出"这个附件能不能被问答检索到" */}
                        <AttachmentAiStatusTag
                          status={aiStatus.map[a.id]}
                          fallbackIndexStatus={a.aiIndexStatus}
                          fallbackError={a.aiError}
                          canManage={canUpload}
                          parsing={aiStatus.parsingIds.includes(a.id)}
                          onReparse={() => void aiStatus.reparse(a.id)}
                          compact
                        />
                        <span style={{ color: '#8c8c8c', fontSize: 12 }}>{fmtFileSize(a.fileSize)}</span>
                        <span style={{ color: '#8c8c8c', fontSize: 12 }}>
                          {a.uploadUserName || '-'} · {fmtDateTime(a.uploadTime)}
                        </span>
                      </Space>
                    </List.Item>
                  )}
                />
              ),
            }))}
          />
        )}
      </Card>
    );
  })();

  const logContent = (() => {
    const totalPages = Math.max(1, Math.ceil(logs.length / logSize));
    const cur = Math.min(logPage, totalPages);
    const slice = logs.slice((cur - 1) * logSize, cur * logSize);
    const actionColor = (act?: string) =>
      !act ? 'default' : act.includes('DELETE') ? 'red' : act.includes('UPLOAD') ? 'green' : act === 'LOGIN' ? 'default' : 'blue';
    return (
      <Card size="small">
        <div style={{ fontSize: 12, color: '#8c8c8c', marginBottom: 10 }}>
          共 {logs.length} 条操作记录（按时间倒序），实时记录本项目的创建、编辑、阶段推进、附件与付款操作。
        </div>
        {logs.length === 0 ? (
          <Empty description="暂无操作日志" />
        ) : (
          <>
            <List
              size="small"
              dataSource={slice}
              renderItem={(l) => (
                <List.Item style={{ padding: '10px 0', alignItems: 'flex-start' }}>
                  <Space align="start" size={10} style={{ width: '100%' }}>
                    <Avatar
                      size={32}
                      style={{ background: '#2f5d8a', flexShrink: 0, marginTop: 2 }}
                    >
                      {(l.userName || '系')[0]}
                    </Avatar>
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <Space size={8} wrap>
                        <b style={{ fontSize: 13 }}>{l.userName || '系统'}</b>
                        <span style={{ color: '#bfbfbf', fontSize: 12 }}>{fmtDateTime(l.createTime)}</span>
                        <Tag color={actionColor(l.action)}>{l.action}</Tag>
                      </Space>
                      <div
                        style={{
                          marginTop: 4,
                          background: '#f7f9fc',
                          borderRadius: 8,
                          padding: '8px 12px',
                          fontSize: 13,
                          color: '#404040',
                          lineHeight: 1.7,
                        }}
                      >
                        {l.detail}
                      </div>
                    </div>
                  </Space>
                </List.Item>
              )}
            />
            {totalPages > 1 && (
              <div style={{ textAlign: 'center', marginTop: 8 }}>
                <Pagination
                  size="small"
                  current={cur}
                  pageSize={logSize}
                  total={logs.length}
                  showSizeChanger
                  pageSizeOptions={[5, 8, 15, 30]}
                  onChange={(p, s) => {
                    setLogPage(p);
                    setLogSize(s);
                  }}
                  showTotal={(t) => `共 ${t} 条`}
                />
              </div>
            )}
          </>
        )}
      </Card>
    );
  })();

  // 子项目付款标签摘要（与项目管理列表卡片同款）
  const childPayChips = (list?: ProjectListItem['payments']) => {
    if (!list || list.length === 0) return <span style={{ color: '#bfbfbf' }}>—</span>;
    const show = list.slice(0, 3);
    return (
      <Space size={[4, 4]} wrap>
        {show.map((p) => {
          const node = payNodeTag(p.nodeCode);
          const st = payStatusTag(p.status);
          const paid = (p.paidAmount || 0) > 0;
          return (
            <Tooltip
              key={p.nodeCode}
              title={`${node.text}：${paid ? '已付 ' + fmtMoney(p.paidAmount) : '计划 ' + fmtMoney(p.planAmount)} 元（${st.text}）`}
            >
              <Tag color={node.color}>
                {node.text} {paid ? fmtMoney(p.paidAmount) : `计划 ${fmtMoney(p.planAmount)}`}
              </Tag>
            </Tooltip>
          );
        })}
        {list.length > 3 ? <Tag>+{list.length - 3}</Tag> : null}
      </Space>
    );
  };

  // 总项目容器：子项目页签（与项目管理列表“卡片网格”同款布局）
  const childrenTabContent = (
    <Card size="small" title={`子项目（${children.length}）`}>
      {children.length === 0 ? (
        <Empty description="暂无子项目，点击右上角“新增子项目”" />
      ) : (
        <Row gutter={[12, 12]}>
          {children.map((ch) => {
            const st = projectStatusTag(ch.status);
            const ty = projectTypeTag(ch.type);
            const ph = phaseNameTag(ch.currentPhaseName);
            return (
              <Col key={ch.id} xs={24} lg={12}>
                <Card
                  size="small"
                  hoverable
                  onClick={() => navigate(`/projects/${ch.id}`)}
                  title={
                    <Tooltip title={ch.name}>
                      <span style={{ fontWeight: 600 }}>{ch.name}</span>
                    </Tooltip>
                  }
                  extra={<Tag color={st.color}>{st.text}</Tag>}
                >
                  <div style={{ fontSize: 12, color: '#8c8c8c', marginBottom: 6 }}>
                    <span style={{ fontFamily: 'Consolas,monospace' }}>{ch.code}</span> ·{' '}
                    <Tag color={ty.color} style={{ marginRight: 0 }}>
                      {ty.text}
                    </Tag>
                  </div>
                  <div style={{ marginBottom: 6, fontSize: 12 }}>
                    当前阶段：
                    {ch.currentPhaseName ? (
                      <Tag color={ph.color} style={{ marginRight: 0 }}>
                        {ph.text}
                      </Tag>
                    ) : (
                      '-'
                    )}
                  </div>
                  <Progress percent={ch.overallProgress || 0} size="small" />
                  <div style={{ fontSize: 12, color: '#595959', marginTop: 6 }}>{childPayChips(ch.payments)}</div>
                  <div style={{ fontSize: 12, color: '#595959', marginTop: 4 }}>
                    合同 {fmtMoney(ch.contractAmount)} 元　已付 {fmtMoney(ch.paidAmount)} 元
                  </div>
                </Card>
              </Col>
            );
          })}
        </Row>
      )}
    </Card>
  );

  return (
    <div>
      {header}
      <Tabs
        // 受控：AI 引用跳转要能直接落到"附件中心"页签（`?tab=attach`）
        activeKey={activeTab}
        onChange={setActiveTab}
        items={[
          // 流程进展**总是**显示：总项目也可能有自己的阶段（线上 66 就有 11 个阶段 +
          // 挂在阶段上的合同附件）。按"容器"一刀切隐藏，用户看到的是"页签凭空少了一个"，
          // 而阶段数据其实存在。没有阶段时组件本身已渲染「暂无阶段」，不需要靠隐藏兜底。
          { key: 'phases', label: '流程进展', children: phaseContent },
          { key: 'info', label: '项目信息', children: infoContent },
          ...(isContainer
            ? [{ key: 'children', label: `子项目（${children.length}）`, children: childrenTabContent }]
            : []),
          // 资金情况对总项目**同样必要**：合同与付款就挂在总项目上（66 有 1 份合同 / 4 笔付款），
          // 隐藏它会让"钱"在总项目视角彻底不可见——用户看到的就是"页签少了一个"。
          { key: 'fund', label: '资金情况', children: fundContent },
          {
            key: 'contracts',
            label: `合同管理（${contracts.length}）`,
            children: contractManageContent,
          },
          {
            key: 'divisions',
            label: `项目分工（${divisions.length}）`,
            children: divisionContent,
          },
          { key: 'attach', label: '附件中心', children: attachContent },
          { key: 'log', label: '操作日志', children: logContent },
        ]}
      />

      <ProjectFormModal
        open={editOpen}
        initial={editingChild ? null : detail}
        parentOptions={parentOptions}
        presetParentId={editingChild ? presetParent : undefined}
        submitting={submitting}
        onOk={onProjectSaved}
        onCancel={() => {
          setEditOpen(false);
          setEditingChild(false);
          setPresetParent(null);
        }}
      />
      <PhaseEditModal
        open={phaseModal.open}
        phase={phaseModal.phase}
        submitting={submitting}
        onOk={onPhaseSaved}
        onCancel={() => setPhaseModal({ open: false, phase: null })}
      />
        {/* 合同信息待确认（V22）：解析是异步的，所以不做"上传后弹窗"，改为进合同页确认 */}
        <Modal
          open={!!suggestModal}
          title="确认从附件解析出的合同信息"
          width={760}
          okText="保存勾选项"
          cancelText="稍后"
          onCancel={() => setSuggestModal(null)}
          onOk={async () => {
            if (!suggestModal) return;
            if (!pickedKeys.length) {
              message.warning('请至少勾选一项');
              return;
            }
            // contractId=0 表示"项目级待归属"：必须先选一份合同
            if (!suggestModal.suggestion.contractId) {
              if (!assignContractId) {
                message.warning('请先选择归属合同');
                return;
              }
              const r2 = await contractApi.applyProjectSuggestion(
                id as string,
                suggestModal.suggestion.id,
                assignContractId,
                pickedKeys,
              );
              message.success(`已写入 ${r2.applied} 个字段`);
              setSuggestModal(null);
              reload();
              return;
            }
            const r = await contractApi.applySuggestion(
              suggestModal.contractId,
              suggestModal.suggestion.id,
              pickedKeys,
            );
            message.success(`已写入 ${r.applied} 个字段`);
            setSuggestModal(null);
            reload();
          }}
          footer={(_, { OkBtn, CancelBtn }) => (
            <Space>
              <Button
                danger
                onClick={async () => {
                  if (!suggestModal) return;
                  await contractApi.rejectSuggestion(suggestModal.contractId, suggestModal.suggestion.id);
                  message.success('已忽略本次解析结果');
                  setSuggestModal(null);
                  reload();
                }}
              >
                全部忽略
              </Button>
              <CancelBtn />
              <OkBtn />
            </Space>
          )}
        >
          {suggestModal ? (
            <Space direction="vertical" style={{ width: '100%' }} size={10}>
              <Alert
                type="info"
                showIcon
                message={suggestModal.suggestion.sourceNote || '来自附件解析'}
                description="解析结果只作建议，勾选并保存后才会写入合同；现值与解析值不一致的请重点核对金额与日期。"
              />
              {!suggestModal.suggestion.contractId ? (
                <Space>
                  <span style={{ fontSize: 13 }}>归属合同：</span>
                  <Select
                    style={{ width: 360 }}
                    placeholder="选择本合同信息应写入哪份合同"
                    value={assignContractId ?? undefined}
                    onChange={setAssignContractId}
                    options={contracts.map((c) => ({
                      value: c.id!,
                      label: c.name + (c.contractNo ? `（${c.contractNo}）` : ''),
                    }))}
                  />
                </Space>
              ) : null}
              <Table
                size="small"
                rowKey="key"
                pagination={false}
                dataSource={suggestModal.fields}
                rowSelection={{
                  selectedRowKeys: pickedKeys,
                  onChange: (keys) => setPickedKeys(keys as string[]),
                }}
                columns={[
                  { title: '字段', dataIndex: 'label', width: 130 },
                  {
                    title: '现值',
                    dataIndex: 'oldValue',
                    render: (v: string) => (v ? v : <Typography.Text type="secondary">未填写</Typography.Text>),
                  },
                  {
                    title: '解析值',
                    dataIndex: 'newValue',
                    render: (v: string, r: ContractSuggestionField) =>
                      r.oldValue && r.oldValue !== v ? (
                        <Typography.Text strong type="warning">{v}</Typography.Text>
                      ) : (
                        <Typography.Text strong>{v}</Typography.Text>
                      ),
                  },
                ]}
              />
            </Space>
          ) : null}
        </Modal>

      {upload && (
        <AttachmentUploadModal
          open={upload.open}
          projectId={detail.id}
          bizType={upload.bizType}
          bizId={upload.bizId}
          scopeLabel={upload.label}
          fixedAttachType={upload.fixedAttachType}
          onDone={reload}
          onCancel={() => setUpload(null)}
        />
      )}
      {payModal.open && (
        <PaymentModal
          open={payModal.open}
          projectId={detail.id}
          item={payModal.item}
          initialNodeCode={payModal.nodeCode}
          nodeOptions={payNodes}
          contracts={contracts}
          payMethods={payMethods}
          presetContractId={payModal.contractId ?? null}
          onCancel={() => setPayModal({ open: false, item: null })}
          onDone={reload}
        />
      )}
      {previewAtt && <AttachmentPreviewModal item={previewAtt} onClose={() => setPreviewAtt(null)} />}
      {/* AI 引用跳转过来的预览（?aiPreviewAttachmentId=N）：与列表里的预览共用同一组件 */}
      {aiPreview.el}
      {contractModalEl}
      {divisionModalEl}
    </div>
  );
}

/* ==================== 付款记录新增/编辑 ==================== */

interface PaymentModalProps {
  open: boolean;
  projectId: number;
  item: PaymentItem | null;
  /** 从“流程进展”付款节点带入的节点编码（新增场景） */
  initialNodeCode?: string;
  nodeOptions: { code: string; name: string }[];
  contracts: ContractItem[];
  /** 付款方式字典 */
  payMethods: { code: string; name: string }[];
  /** 新增时预选（按合同登记） */
  presetContractId?: number | null;
  onCancel: () => void;
  onDone: () => void;
}

interface PaymentFormValues {
  contractId?: number | null;
  nodeCode: string;
  /** 避免使用 name="nodeName"（与 React/antd 保留名冲突导致 elem.nodeName 报错） */
  nodeTitle?: string;
  conditionDesc?: string;
  planAmount?: number;
  planDate?: Dayjs | null;
  paidAmount?: number;
  paidDate?: Dayjs | null;
  status: string;
  remark?: string;
  // ── 付款过程信息（V11）──
  payMethod?: string;
  handler?: string;
  invoiceNo?: string;
  voucherNo?: string;
  payeeName?: string;
  payeeBank?: string;
  payeeAccount?: string;
}

function PaymentModal({
  open,
  projectId,
  item,
  initialNodeCode,
  nodeOptions,
  contracts,
  payMethods,
  presetContractId,
  onCancel,
  onDone,
}: PaymentModalProps) {
  const [form] = Form.useForm<PaymentFormValues>();
  const [saving, setSaving] = useState(false);
  const contractIdWatched = Form.useWatch('contractId', form);

  useEffect(() => {
    if (!open) return;
    if (item) {
      form.setFieldsValue({
        contractId: item.contractId ?? undefined,
        nodeCode: item.nodeCode,
        nodeTitle: item.nodeName,
        conditionDesc: item.conditionDesc,
        planAmount: item.planAmount ?? undefined,
        planDate: item.planDate ? dayjs(item.planDate) : null,
        paidAmount: item.paidAmount ?? 0,
        paidDate: item.paidDate ? dayjs(item.paidDate) : null,
        status: item.status,
        remark: item.remark,
        payMethod: item.payMethod ?? undefined,
        handler: item.handler ?? undefined,
        invoiceNo: item.invoiceNo ?? undefined,
        voucherNo: item.voucherNo ?? undefined,
        payeeName: item.payeeName ?? undefined,
        payeeBank: item.payeeBank ?? undefined,
        payeeAccount: item.payeeAccount ?? undefined,
      });
    } else {
      form.resetFields();
      form.setFieldsValue({ status: 'UNPAID', paidAmount: 0, nodeCode: initialNodeCode, contractId: presetContractId ?? undefined });
    }
  }, [open, item, initialNodeCode, presetContractId, form]);

  // 新增付款时，收款账户默认从所选合同带入（只是默认值，允许改——付款当时以实际为准）
  useEffect(() => {
    if (!open || item) return;
    const c = contracts.find((x) => x.id === contractIdWatched);
    if (!c) return;
    const cur = form.getFieldsValue(['payeeName', 'payeeBank', 'payeeAccount']);
    const empty = !cur.payeeName && !cur.payeeBank && !cur.payeeAccount;
    if (empty && (c.payeeName || c.payeeBank || c.payeeAccount)) {
      form.setFieldsValue({
        payeeName: c.payeeName ?? undefined,
        payeeBank: c.payeeBank ?? undefined,
        payeeAccount: c.payeeAccount ?? undefined,
      });
    }
  }, [open, item, contractIdWatched, contracts, form]);

  const submit = () => {
    form.validateFields().then(async (values) => {
      setSaving(true);
      try {
        const payload: PaymentItem = {
          ...(item?.id ? { id: item.id } : {}),
          projectId,
          contractId: values.contractId ?? item?.contractId ?? null,
          nodeCode: values.nodeCode,
          nodeName: values.nodeTitle || nodeOptions.find((n) => n.code === values.nodeCode)?.name || values.nodeCode,
          conditionDesc: values.conditionDesc || undefined,
          planAmount: values.planAmount ?? null,
          planDate: values.planDate ? values.planDate.format('YYYY-MM-DD') : null,
          paidAmount: values.paidAmount ?? 0,
          paidDate: values.paidDate ? values.paidDate.format('YYYY-MM-DD') : null,
          status: values.status,
          payMethod: values.payMethod || undefined,
          handler: values.handler || undefined,
          invoiceNo: values.invoiceNo || undefined,
          voucherNo: values.voucherNo || undefined,
          payeeName: values.payeeName || undefined,
          payeeBank: values.payeeBank || undefined,
          payeeAccount: values.payeeAccount || undefined,
          remark: values.remark,
        };
        if (item?.id) {
          await paymentApi.update(item.id, payload);
        } else {
          await paymentApi.create(payload);
        }
        message.success('保存成功');
        onDone();
        onCancel();
      } finally {
        setSaving(false);
      }
    });
  };

  return (
    <Modal
      title={item ? `编辑付款记录：${item.nodeName}` : '新增付款记录'}
      open={open}
      onCancel={onCancel}
      width={640}
      footer={[
        <Button key="cancel" onClick={onCancel}>
          取消
        </Button>,
        <Button key="ok" type="primary" loading={saving} onClick={submit}>
          保存
        </Button>,
      ]}
    >
      {!item && initialNodeCode && (
        <div
          style={{
            marginBottom: 12,
            background: '#e6f4ff',
            border: '1px solid #91caff',
            borderRadius: 6,
            padding: '6px 10px',
            fontSize: 13,
          }}
        >
          请按合同录入「{nodeOptions.find((n) => n.code === initialNodeCode)?.name || initialNodeCode}」的计划金额与实际支付情况。
        </div>
      )}
      <Form<PaymentFormValues> form={form} labelCol={{ span: 6 }} wrapperCol={{ span: 16 }}>
        <Form.Item label="所属合同" name="contractId">
          <Select
            allowClear
            placeholder="请选择本合同关联的付款；不选则按后端归属逻辑处理"
            options={contracts.map((c) => ({
              value: c.id!,
              label: c.name + (c.contractNo ? `（${c.contractNo}）` : ''),
            }))}
          />
        </Form.Item>
        <Form.Item label="付款节点" name="nodeCode" rules={[{ required: true, message: '请选择付款节点' }]}>
          <Select options={nodeOptions.map((n) => ({ value: n.code, label: n.name }))} />
        </Form.Item>
        <Form.Item label="节点名称" name="nodeTitle">
          <Input placeholder="默认取节点名称，可改" />
        </Form.Item>
        <Form.Item label="触发条件" name="conditionDesc">
          <Input placeholder="如：到货验收合格后 15 日内" />
        </Form.Item>
        <Form.Item label="计划金额(元)" name="planAmount">
          <InputNumber min={0} precision={2} style={{ width: '100%' }} />
        </Form.Item>
        <Form.Item label="计划付款日期" name="planDate">
          <DatePicker style={{ width: '100%' }} />
        </Form.Item>
        <Form.Item label="实付金额(元)" name="paidAmount">
          <InputNumber min={0} precision={2} style={{ width: '100%' }} />
        </Form.Item>
        <Form.Item label="实际付款日期" name="paidDate">
          <DatePicker style={{ width: '100%' }} />
        </Form.Item>
        <Form.Item label="状态" name="status" rules={[{ required: true }]}>
          <Select
            options={Object.entries(PAYMENT_STATUS).map(([value, m]) => ({ value, label: m.text }))}
          />
        </Form.Item>

        <div
          style={{
            margin: '4px 0 14px',
            padding: '6px 10px',
            background: '#fafafa',
            borderRadius: 6,
            fontSize: 12,
            color: '#8c8c8c',
          }}
        >
          以下为付款过程留痕（付款记录按"一笔款"存档，报销与事后核对都以这里为准）
        </div>
        <Form.Item label="付款方式" name="payMethod">
          <Select
            allowClear
            placeholder="银行转账 / 支票 / 汇票…"
            options={payMethods.map((d) => ({ value: d.code, label: d.name }))}
          />
        </Form.Item>
        <Form.Item label="经办人" name="handler">
          <Input placeholder="本项目付款经办人" />
        </Form.Item>
        <Form.Item label="发票号" name="invoiceNo">
          <Input placeholder="如：04432100（多张可写主要发票号）" />
        </Form.Item>
        <Form.Item label="凭证/报销单号" name="voucherNo">
          <Input placeholder="记账凭证号或报销单号" />
        </Form.Item>
        <Form.Item label="收款户名" name="payeeName">
          <Input placeholder="默认带入合同账户，可按实际付款修改" />
        </Form.Item>
        <Form.Item label="收款开户行" name="payeeBank">
          <Input />
        </Form.Item>
        <Form.Item label="收款账号" name="payeeAccount">
          <Input style={{ fontFamily: 'monospace' }} />
        </Form.Item>

        <Form.Item label="备注" name="remark">
          <Input.TextArea rows={2} />
        </Form.Item>
      </Form>
    </Modal>
  );
}
