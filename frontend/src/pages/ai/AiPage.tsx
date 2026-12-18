/**
 * 「AI 与知识库」管理页（路由 `/ai`）
 * ----------------------------------------------------------------
 * 本轮为 P0：页签只做**文档库 / 任务队列 / 服务自检 / 问答助手**四块，且四态（加载/空/错误/有数据）齐全。
 * 检索调试、评测与指标属 P1/P2（方案 §5、§8.3），本轮**不放占位页签**——放个点不动的按钮比没有更糟。
 *
 * P0-β 追加「解析流水线」签（《RAG流水线设计与并发管理》§4.9）：任务流视图（阶段条/阶段卡片/产物抽屉）
 * + 质量看板 + 进行中角标。它**不改**既有「任务队列」签——两者读的是两套接口
 * （`/api/ai/tasks` vs `/api/ai/runs`），理由见 `pages/ai/PipelineTab.tsx` 顶部注释。
 *
 * 数据来源全部是主系统后端的 `/api/ai/*`（§9 冻结契约），前端不直连 AI 服务。
 * 一处刻意的行为：AI 服务不可用时，文档库/任务队列显示"不可用"提示，而不是显示成"暂无数据"——
 * 方案 §6 要求"不让用户以为没找到"。
 */
import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Badge,
  Button,
  Card,
  Col,
  Descriptions,
  Drawer,
  Empty,
  Input,
  Modal,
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
  message,
} from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  CheckCircleOutlined,
  CloseCircleOutlined,
  DeleteOutlined,
  ExperimentOutlined,
  HistoryOutlined,
  NodeIndexOutlined,
  ReloadOutlined,
  FileTextOutlined,
  RobotOutlined,
  SearchOutlined,
} from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import { aiApi, clearDocAttachmentCache } from '@/api/ai';
import AiChatPanel, { AiChatMessage, AiThreadRequest, MessageBubble } from '@/components/ai/AiChatPanel';
import AiConversationSidebar from '@/components/ai/AiConversationSidebar';
import AiDraftDrawer from '@/components/ai/AiDraftDrawer';
import CitationTraceDrawer from '@/components/ai/CitationTraceDrawer';
import { useAttachmentPreview, buildAttachmentPreviewPath } from '@/components/ai/useAttachmentPreview';
import { AiScopeState, useAiScope } from '@/components/ai/AiScopePicker';
import { usePipelineActiveCount } from '@/components/ai/usePipelineActiveCount';
import { useAiProjects } from '@/hooks/useAiProjects';
import { useAuth } from '@/store/auth';
import { AiAskLogItem, AiCitation } from '@/types/ai';
import { fmtDateTime, fmtFileSize } from '@/utils/format';
import PipelineTab from '@/pages/ai/PipelineTab';
import {
  aiIndexStatusMeta,
  aiTaskStatusMeta,
  aiVectorBackendText,
  AiDocument,
  AiHealth,
  AiTask,
  AI_TASK_STATUS_OPTIONS,
} from '@/types/ai';

export default function AiPage() {
  const { user } = useAuth();
  const canManage = user?.role === 'ADMIN' || user?.role === 'MANAGER';
  // 与 MainLayout 菜单同一判定（前端隐藏只是顺手，真正拦截在后端）
  const scope = useAiScope();
  /**
   * 页签受控：进行中角标的轮询需要知道"用户是不是已经站在流水线签上"——
   * 在的话列表自己会 3s 轮询，角标就不必再打一次接口（省一份请求）。
   */
  const [activeKey, setActiveKey] = useState('chat');
  const activePipelineCount = usePipelineActiveCount(activeKey !== 'pipeline');
  /**
   * 「问答留痕」页点「回到对话」时的跨页签请求：问答页签收到后转成面板的 `threadRequest`。
   * 用 nonce 而不是只传 id——同一个会话连点两次也要能重新加载。
   */
  const [pendingThread, setPendingThread] = useState<AiThreadRequest | null>(null);
  const openThreadFromLogs = useCallback((conversationId: string) => {
    setPendingThread({ conversationId, nonce: Date.now() });
    setActiveKey('chat');
  }, []);

  return (
    <Tabs
      activeKey={activeKey}
      onChange={setActiveKey}
      items={[
        {
          key: 'chat',
          label: (
            <span>
              <RobotOutlined /> 问答
            </span>
          ),
          // 工作台布局：左栏会话（项目分组 → 线程）+ 右栏对话；与悬浮窗共用同一个面板组件（§10：不许写两份）
          children: <ChatWorkbench scope={scope} incomingThread={pendingThread} />,
        },
        { key: 'documents', label: '文档库', children: <DocumentsTab canManage={canManage} /> },
        { key: 'tasks', label: '任务队列', children: <TasksTab canManage={canManage} /> },
        {
          key: 'pipeline',
          label: (
            <span>
              <NodeIndexOutlined /> 解析流水线
              {activePipelineCount > 0 ? (
                <Badge
                  count={activePipelineCount}
                  size="small"
                  offset={[6, -2]}
                  title={`有 ${activePipelineCount} 个解析任务在跑`}
                />
              ) : null}
            </span>
          ),
          // 任务流视图：进行中/历史两段 + 只看失败 + 阶段条/阶段卡片/产物抽屉 + 质量看板
          children: <PipelineTab />,
        },
        {
          key: 'logs',
          label: (
            <span>
              <HistoryOutlined /> 问答留痕
            </span>
          ),
          // 从抽屉升级为独立页签：按「记录」看，能一键回到它所在的会话线程
          children: <AskLogsTab onOpenThread={openThreadFromLogs} />,
        },
        { key: 'health', label: '服务自检', children: <HealthTab /> },
      ]}
    />
  );
}

/* ==================== ⓪ 问答工作台（code-1.45） ==================== */

/**
 * 问答工作台：左栏会话（264px，项目分组 → 线程）+ 右栏对话。
 *
 * 取代原来的两个抽屉——会话切换是高频动作，抽屉每次都要「打开 → 选中 → 关闭」，
 * 而且盖住对话、切之前看不到自己要进哪个上下文。
 *
 * `key` 只用 `newNonce`（"新建对话"时重置面板）：切项目交给面板内的 `scopeKey` 逻辑，
 * 那边会明确提示"范围已变化，已清空会话"，比静默重建更容易理解。
 */
function ChatWorkbench({
  scope,
  incomingThread,
}: {
  scope: AiScopeState;
  incomingThread: AiThreadRequest | null;
}) {
  const [activeConversation, setActiveConversation] = useState<string | null>(null);
  const [threadRequest, setThreadRequest] = useState<AiThreadRequest | null>(null);
  /** 一轮问答结束后刷新左栏（可能新建了会话，也可能只是轮数 +1） */
  const [refreshKey, setRefreshKey] = useState(0);
  const [newNonce, setNewNonce] = useState(0);
  /** 左栏折叠：对话宽度不够时收起（主流 agent 面板都有） */
  const [sideCollapsed, setSideCollapsed] = useState(false);
  /** 对话规模（由内核上报）：轮数 + 总字符，用于「上下文占用」 */
  const [stats, setStats] = useState({ turns: 0, chars: 0 });
  const [health, setHealth] = useState<AiHealth | null>(null);
  /** 待确认草稿（V24）：模型起草、人确认后才写库 */
  const [draftsOpen, setDraftsOpen] = useState(false);
  const [draftCount, setDraftCount] = useState(0);
  const { projects } = useAiProjects();

  // 模型名与输入预算来自 AI 服务自述（/api/ai/health 新增 model 块）；
  // 拿不到就显示"未上报"，**不编一个模型名**。
  useEffect(() => {
    aiApi
      .health()
      .then(setHealth)
      .catch(() => setHealth(null));
  }, []);

  // 稳定引用：内核的 effect 依赖它，内联箭头会让每次渲染都触发一次上报
  const handleStats = useCallback((next: { turns: number; chars: number }) => setStats(next), []);

  /** 待确认草稿数：进页面/切换范围/确认后都刷新（徽标要准） */
  const reloadDraftCount = useCallback(() => {
    aiApi
      .draftList(scope.projectId, 'DRAFT')
      .then((list) => setDraftCount(list.length))
      .catch(() => setDraftCount(0));
  }, [scope.projectId]);

  useEffect(() => {
    reloadDraftCount();
  }, [reloadDraftCount, refreshKey]);
  const budgetChars = health?.maxInputChars && health.maxInputChars > 0 ? health.maxInputChars : 20000;
  const usedPct = Math.min(100, Math.round((stats.chars / budgetChars) * 100));
  const scopeName = scope.projectId
    ? projects.find((p) => p.id === scope.projectId)?.name ?? `项目 ${scope.projectId}`
    : '全部可访问项目';

  // 来自「问答留痕」页的「回到对话」
  useEffect(() => {
    if (incomingThread) setThreadRequest(incomingThread);
  }, [incomingThread]);

  const openThread = useCallback((conversationId: string) => {
    setActiveConversation(conversationId);
    setThreadRequest({ conversationId, nonce: Date.now() });
  }, []);

  // 必须是稳定引用：面板里的 effect 依赖它，内联箭头函数会让每次渲染都回调一次
  const handleConversationChange = useCallback((conversationId: string | null) => {
    setActiveConversation(conversationId);
    if (conversationId) setRefreshKey((k) => k + 1);
  }, []);

  return (
    <div className="flex overflow-hidden rounded-xl border border-slate-200 bg-white shadow-sm" style={{ height: 'calc(100vh - 190px)', minHeight: 420 }}>
      <AiConversationSidebar
        projectId={scope.projectId}
        activeId={activeConversation}
        onSelect={openThread}
        onNew={() => {
          setActiveConversation(null);
          setNewNonce((n) => n + 1);
        }}
        refreshKey={refreshKey}
        collapsed={sideCollapsed}
        onToggleCollapse={() => setSideCollapsed((v) => !v)}
      />
      <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column' }}>
        {/* 状态条：范围 / 轮数 / 模型 / 上下文占用（对标主流 agent 面板的顶部信息栏） */}
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            gap: 10,
            padding: '8px 14px',
            borderBottom: '1px solid #f1f5f9',
            background: '#fff',
            flex: '0 0 auto',
          }}
        >
          <Tag color={scope.projectId ? 'blue' : 'default'} style={{ marginInlineEnd: 0 }}>
            {scopeName}
          </Tag>
          <span style={{ fontSize: 12, color: '#8c8c8c' }}>
            {stats.turns} 轮 · {stats.chars} 字
          </span>
          <div style={{ flex: 1 }} />
          <Badge count={draftCount} size="small" offset={[-2, 2]}>
            <Button size="small" icon={<FileTextOutlined />} onClick={() => setDraftsOpen(true)}>
              待确认草稿
            </Button>
          </Badge>
          <Tooltip title="当前对话模型（由 AI 服务配置，主系统不提供在线切换）">
            <Select
              size="small"
              value={health?.chatModel ?? '__default__'}
              style={{ minWidth: 200 }}
              suffixIcon={<RobotOutlined />}
              options={[
                {
                  value: health?.chatModel ?? '__default__',
                  label: health?.chatModel ?? '服务端默认模型（未上报）',
                },
              ]}
            />
          </Tooltip>
          <Tooltip
            title={`上下文占用：已用 ${stats.chars} 字 / 输入预算 ${budgetChars} 字（按字符估算，非 token；超预算时后端会截断早期页面）`}
          >
            <Space size={6}>
              <Progress
                type="circle"
                size={20}
                percent={usedPct}
                showInfo={false}
                strokeColor={usedPct > 80 ? '#fa8c16' : '#1677ff'}
              />
              <span style={{ fontSize: 12, color: usedPct > 80 ? '#fa8c16' : '#8c8c8c' }}>
                {usedPct}%
              </span>
            </Space>
          </Tooltip>
        </div>
        <div style={{ flex: 1, minHeight: 0 }}>
          <AiChatPanel
            key={newNonce}
            scope={scope}
            layout="workbench"
            threadRequest={threadRequest}
            onConversationChange={handleConversationChange}
            onStats={handleStats}
          />
        </div>
        <AiDraftDrawer
          open={draftsOpen}
          projectId={scope.projectId}
          onClose={() => setDraftsOpen(false)}
          onChanged={() => {
            reloadDraftCount();
            setRefreshKey((k) => k + 1);
          }}
        />
      </div>
    </div>
  );
}

/* ==================== ⓪ 问答留痕（code-1.45） ==================== */

/**
 * 问答留痕：从抽屉升级为独立页签。
 *
 * 与「问答」页的差别只是视角：这里按**记录**看（时间 / 项目 / 问题 / 引用数 / 耗时）。
 * 详情复用对话里的 `MessageBubble`，所以引用照样能点开原文、能看溯源；
 * 并能一键回到它所在的那个会话线程继续追问（V20 会话 + V21 明细）。
 */
function AskLogsTab({ onOpenThread }: { onOpenThread: (conversationId: string) => void }) {
  const { projects } = useAiProjects();
  const preview = useAttachmentPreview();
  const [rows, setRows] = useState<AiAskLogItem[]>([]);
  const [loading, setLoading] = useState(false);
  const [projectId, setProjectId] = useState<number | null>(null);
  const [detail, setDetail] = useState<AiAskLogItem | null>(null);
  const [traceCitation, setTraceCitation] = useState<AiCitation | null>(null);
  const [traceOpen, setTraceOpen] = useState(false);
  const [openingKey, setOpeningKey] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      setRows(await aiApi.askLogs({ projectId, size: 100 }));
    } finally {
      setLoading(false);
    }
  }, [projectId]);

  useEffect(() => {
    void load();
  }, [load]);

  const openCitation = async (citation: AiCitation) => {
    const key = `${citation.docId || citation.filename || ''}-${citation.index}`;
    setOpeningKey(key);
    try {
      await preview.open({
        attachmentId: citation.attachmentId,
        docId: citation.docId,
        filename: citation.filename,
        pageNo: citation.pageNo,
      });
    } finally {
      setOpeningKey(null);
    }
  };

  const columns: ColumnsType<AiAskLogItem> = [
    {
      title: '提问时间',
      dataIndex: 'createTime',
      width: 150,
      render: (v: string | null) => fmtDateTime(v),
    },
    {
      title: '项目',
      dataIndex: 'projectId',
      width: 160,
      render: (v: number | null) => {
        const p = projects.find((x) => x.id === v);
        return p ? p.name : v ? `#${v}` : '未限定';
      },
    },
    { title: '问题', dataIndex: 'question', ellipsis: true },
    {
      title: '引用',
      dataIndex: 'citedCount',
      width: 70,
      render: (v: number | null) => (v ? `${v} 条` : '—'),
    },
    {
      title: '耗时',
      dataIndex: 'elapsedMs',
      width: 80,
      render: (v: number | null) => (v ? `${(v / 1000).toFixed(1)}s` : '—'),
    },
    {
      title: '操作',
      key: 'op',
      width: 150,
      render: (_, row) => {
        const conversationId = row.conversationId;
        return (
          <Space size={4}>
            <Button type="link" size="small" style={{ padding: 0 }} onClick={() => setDetail(row)}>
              详情
            </Button>
            {conversationId ? (
              <Button
                type="link"
                size="small"
                style={{ padding: 0 }}
                onClick={() => onOpenThread(conversationId)}
              >
                回到对话
              </Button>
            ) : null}
          </Space>
        );
      },
    },
  ];

  // 只有留存了明细才构造 answer —— null 表示"当时没存下来"，不能渲染成"没有引用"
  const detailMessage: AiChatMessage | null = detail
    ? {
        id: `log-${detail.id}`,
        role: 'ai',
        text: detail.answer || detail.answerDigest || '（该记录仅存摘要，无完整答案）',
        answer: Array.isArray(detail.citations)
          ? {
              answer: detail.answer || '',
              citations: detail.citations ?? [],
              toolTrace: detail.toolTrace ?? [],
              systemData: detail.systemData ?? [],
              degraded: detail.degraded === 1,
              notice: detail.notice ?? null,
              elapsedMs: detail.elapsedMs ?? null,
            }
          : undefined,
      }
    : null;

  const detailConversationId = detail?.conversationId ?? null;

  return (
    <Card size="small" styles={{ body: { padding: 0 } }}>
      <div style={{ padding: 12, display: 'flex', gap: 8, alignItems: 'center', flexWrap: 'wrap' }}>
        <Select
          allowClear
          placeholder="按项目筛选"
          style={{ width: 240 }}
          value={projectId}
          onChange={(v) => setProjectId(v ?? null)}
          options={projects.map((p) => ({ value: p.id, label: p.name }))}
        />
        <Button icon={<ReloadOutlined />} onClick={() => void load()} loading={loading}>
          刷新
        </Button>
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          只显示你自己的提问；留痕是审计数据，不提供删除。
        </Typography.Text>
      </div>

      <Table
        rowKey="id"
        size="small"
        columns={columns}
        dataSource={rows}
        loading={loading}
        pagination={{ pageSize: 20, showSizeChanger: false }}
        locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="还没有问答记录" /> }}
      />

      <Drawer title="问答详情" open={!!detail} onClose={() => setDetail(null)} width={760} destroyOnClose>
        {detail ? (
          <>
            <Descriptions size="small" column={2} styles={{ label: { width: 90 } }}>
              <Descriptions.Item label="提问时间">{fmtDateTime(detail.createTime)}</Descriptions.Item>
              <Descriptions.Item label="耗时">
                {detail.elapsedMs ? `${(detail.elapsedMs / 1000).toFixed(1)}s` : '—'}
              </Descriptions.Item>
              <Descriptions.Item label="引用条数">{detail.citedCount ?? 0}</Descriptions.Item>
              <Descriptions.Item label="会话">
                {detailConversationId ? (
                  <Button
                    type="link"
                    size="small"
                    style={{ padding: 0 }}
                    onClick={() => {
                      onOpenThread(detailConversationId);
                      setDetail(null);
                    }}
                  >
                    回到该轮所在的对话线程
                  </Button>
                ) : (
                  <Typography.Text type="secondary">该轮早于会话功能上线</Typography.Text>
                )}
              </Descriptions.Item>
            </Descriptions>

            <Typography.Paragraph strong style={{ marginTop: 8 }}>
              {detail.question}
            </Typography.Paragraph>

            {detailMessage ? (
              <MessageBubble
                msg={detailMessage}
                onCitationClick={openCitation}
                onCitationTrace={(c) => {
                  setTraceCitation(c);
                  setTraceOpen(true);
                }}
                openingKey={openingKey}
              />
            ) : null}

            {Array.isArray(detail.citations) ? null : (
              <Alert
                type="info"
                showIcon
                style={{ marginTop: 8 }}
                message="该轮未留存结构化明细"
                description="这是 V21 之前的记录，只存了答案全文；引用与工具轨迹当时没有落库，因此无法点击出处。"
              />
            )}
          </>
        ) : null}
      </Drawer>

      {preview.el}
      <CitationTraceDrawer citation={traceCitation} open={traceOpen} onClose={() => setTraceOpen(false)} />
    </Card>
  );
}

/* ==================== ① 文档库 ==================== */

function DocumentsTab({ canManage }: { canManage: boolean }) {
  const navigate = useNavigate();
  const { projects } = useAiProjects();
  /** 附件原文预览（文档库的"查看"与问答引用共用同一实现与同一份 docId→附件 映射缓存） */
  const preview = useAttachmentPreview();
  const [rows, setRows] = useState<AiDocument[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(10);
  const [keyword, setKeyword] = useState('');
  const [appliedKeyword, setAppliedKeyword] = useState('');
  const [projectId, setProjectId] = useState<number | null>(null);
  const [loading, setLoading] = useState(false);
  /** 加载失败原因：用于区分"真的没文档"和"没读到" */
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res = await aiApi.documents({
        page,
        size,
        keyword: appliedKeyword || undefined,
        projectId: projectId ?? undefined,
      });
      setRows(res.records || []);
      setTotal(res.total || 0);
      setError(null);
    } catch (e) {
      setRows([]);
      setTotal(0);
      setError((e as Error).message || '文档库读取失败');
    } finally {
      setLoading(false);
    }
  }, [page, size, appliedKeyword, projectId]);

  useEffect(() => {
    void load();
  }, [load]);

  const doDelete = (row: AiDocument) => {
    Modal.confirm({
      title: '删除入库文档',
      content: `确定删除「${row.filename}」在知识库中的切片与向量吗？主系统的附件本身不会被删除，删除后可用"重新解析"再次入库。`,
      okText: '删除',
      okButtonProps: { danger: true },
      cancelText: '取消',
      onOk: async () => {
        await aiApi.deleteDocument(row.docId);
        // 文档已在知识库侧删除：清掉 docId→附件 的映射缓存，避免之后还照旧去打开
        clearDocAttachmentCache();
        message.success('已从知识库删除');
        void load();
      },
    });
  };

  /** 查看解析结果：就地打开附件原文（与问答出处的预览同一实现） */
  const doPreview = (row: AiDocument) => {
    void preview.open({
      attachmentId: row.attachmentId,
      docId: row.docId,
      filename: row.filename,
    });
  };

  const columns: ColumnsType<AiDocument> = [
    {
      title: '文件名',
      dataIndex: 'filename',
      ellipsis: true,
      render: (v: string, row) => (
        <a onClick={() => doPreview(row)} title="查看解析结果（打开附件原文）">
          {v || '(未命名)'}
        </a>
      ),
    },
    {
      title: '来源项目',
      dataIndex: 'projectName',
      width: 180,
      ellipsis: true,
      render: (v: string | null | undefined, row) =>
        row.projectId ? (
          <a
            onClick={() =>
              navigate(
                row.attachmentId
                  ? // 带上附件 id：跳到项目页后会自动打开该附件预览（见 useAttachmentPreview）
                    buildAttachmentPreviewPath(row.projectId!, row.attachmentId, row.filename)
                  : `/projects/${row.projectId}?tab=attach`,
              )
            }
          >
            {v || `项目 #${row.projectId}`}
          </a>
        ) : (
          v || '-'
        ),
    },
    { title: '页数', dataIndex: 'pageCount', width: 80, align: 'right', render: (v?: number | null) => v ?? '-' },
    { title: '切片数', dataIndex: 'chunkCount', width: 90, align: 'right', render: (v?: number | null) => v ?? '-' },
    {
      title: '大小',
      dataIndex: 'sizeBytes',
      width: 100,
      align: 'right',
      render: (v?: number | null) => fmtFileSize(v),
    },
    {
      title: '解析时间',
      dataIndex: 'indexedAt',
      width: 150,
      render: (v?: string | null) => fmtDateTime(v),
    },
    {
      title: '状态',
      dataIndex: 'indexStatus',
      width: 120,
      render: (v: string | null | undefined, row) => {
        const meta = aiIndexStatusMeta(v);
        const tag = <Tag color={meta.color}>{meta.text}</Tag>;
        return row.error ? <Tooltip title={row.error}>{tag}</Tooltip> : tag;
      },
    },
    {
      title: '操作',
      key: 'op',
      width: 160,
      fixed: 'right',
      render: (_, row) => (
        <Space size={4}>
          <Button size="small" type="link" onClick={() => doPreview(row)}>
            查看
          </Button>
          {canManage ? (
            <Popconfirm
              title="删除该文档在知识库中的切片与向量？"
              okText="删除"
              cancelText="取消"
              onConfirm={() => doDelete(row)}
            >
              <Button size="small" type="link" danger icon={<DeleteOutlined />}>
                删除
              </Button>
            </Popconfirm>
          ) : null}
        </Space>
      ),
    },
  ];

  return (
    <div>
      <Card size="small" style={{ marginBottom: 12 }}>
        <Space wrap>
          <Input
            placeholder="文件名关键字"
            allowClear
            style={{ width: 220 }}
            value={keyword}
            onChange={(e) => setKeyword(e.target.value)}
            onPressEnter={() => {
              setAppliedKeyword(keyword);
              setPage(1);
            }}
          />
          <Select
            allowClear
            placeholder="来源项目"
            style={{ width: 220 }}
            value={projectId ?? undefined}
            onChange={(v) => {
              setProjectId(v ?? null);
              setPage(1);
            }}
            showSearch
            optionFilterProp="label"
            options={projects.map((p) => ({ value: p.id, label: p.name }))}
          />
          <Button
            type="primary"
            icon={<SearchOutlined />}
            onClick={() => {
              setAppliedKeyword(keyword);
              setPage(1);
            }}
          >
            搜 索
          </Button>
          <Button
            // 用 ReloadOutlined 而不是 ClearOutlined：与其它页面"重置"按钮保持同一图标语义
            icon={<ReloadOutlined />}
            onClick={() => {
              setKeyword('');
              setAppliedKeyword('');
              setProjectId(null);
              setPage(1);
            }}
          >
            重置
          </Button>
          <Button icon={<ReloadOutlined />} onClick={() => void load()}>
            刷新
          </Button>
        </Space>
      </Card>

      {error ? (
        <Alert
          type="error"
          showIcon
          style={{ marginBottom: 12 }}
          message="文档库读取失败"
          description={
            <>
              <div>{error}</div>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                若提示与 AI 服务相关，请到「服务自检」页确认服务状态；此处<b>不代表知识库里没有文档</b>。
              </Typography.Text>
            </>
          }
        />
      ) : null}

      <Card size="small" styles={{ body: { padding: 0 } }}>
        <Table<AiDocument>
          rowKey="docId"
          loading={loading}
          columns={columns}
          dataSource={rows}
          scroll={{ x: 1200 }}
          locale={{
            emptyText: loading ? (
              <span />
            ) : (
              <Empty description="知识库暂无文档（附件上传后自动解析入库，失败时可到任务队列重试）" />
            ),
          }}
          pagination={{
            current: page,
            pageSize: size,
            total,
            showSizeChanger: true,
            showTotal: (t) => `共 ${t} 条`,
            onChange: (p, s) => {
              setPage(p);
              setSize(s);
            },
          }}
        />
      </Card>

      {/* 附件原文预览（"查看"）：就地打开，不离开文档库 */}
      {preview.el}
    </div>
  );
}

/* ==================== ② 任务队列 ==================== */

function TasksTab({ canManage }: { canManage: boolean }) {
  const { projects } = useAiProjects();
  const [rows, setRows] = useState<AiTask[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(10);
  const [status, setStatus] = useState<string | undefined>(undefined);
  const [projectId, setProjectId] = useState<number | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res = await aiApi.tasks({
        page,
        size,
        status: status || undefined,
        projectId: projectId ?? undefined,
      });
      setRows(res.records || []);
      setTotal(res.total || 0);
      setError(null);
    } catch (e) {
      setRows([]);
      setTotal(0);
      setError((e as Error).message || '任务队列读取失败');
    } finally {
      setLoading(false);
    }
  }, [page, size, status, projectId]);

  useEffect(() => {
    void load();
  }, [load]);

  const doRetry = async (row: AiTask) => {
    try {
      await aiApi.retryTask(row.taskId);
      message.success('已提交重试');
      void load();
    } catch {
      /* 拦截器已提示失败原因 */
    }
  };

  const columns: ColumnsType<AiTask> = [
    { title: '文件名', dataIndex: 'filename', ellipsis: true, render: (v?: string | null) => v || '-' },
    {
      title: '来源项目',
      dataIndex: 'projectName',
      width: 180,
      ellipsis: true,
      render: (v: string | null | undefined, row: AiTask) =>
        v || (row.projectId ? `项目 #${row.projectId}` : '-'),
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 110,
      render: (v: string) => {
        const meta = aiTaskStatusMeta(v);
        return <Tag color={meta.color}>{meta.text}</Tag>;
      },
    },
    {
      title: '进度',
      dataIndex: 'progress',
      width: 150,
      // 进度只在「解析中」有意义：跑完就是 100%，失败类不给数字（诊断看"阶段"列）。
      // 后端已按状态归一（DONE/PARTIAL → 100，失败类 → null），这里再兜一层，
      // 避免旧缓存里的 88 又被直接渲染成 "88%"。
      render: (v: number | null | undefined, row) => {
        if (row.status === 'RUNNING') {
          return <Progress percent={v ?? 0} size="small" />;
        }
        if (row.status === 'DONE') {
          return '100%';
        }
        // 其余状态（含后端可能出现的 PARTIAL/CANCELLED/DEAD，前端 4 态契约里没有）：
        // 有值就显示、没有就 '-'。终态值已由后端归一（成功 100 / 失败 null），
        // 所以这里的 v 不会再是"停在 88 的中间值"。
        return v ? `${v}%` : '-';
      },
    },
    {
      title: '失败原因',
      dataIndex: 'error',
      ellipsis: true,
      render: (v?: string | null) =>
        v ? (
          <Tooltip title={v}>
            <Typography.Text type="danger" style={{ fontSize: 12 }}>
              {v}
            </Typography.Text>
          </Tooltip>
        ) : (
          '-'
        ),
    },
    { title: '创建时间', dataIndex: 'createdAt', width: 150, render: (v?: string | null) => fmtDateTime(v) },
    { title: '更新时间', dataIndex: 'updatedAt', width: 150, render: (v?: string | null) => fmtDateTime(v) },
    {
      title: '操作',
      key: 'op',
      width: 100,
      fixed: 'right',
      render: (_, row) =>
        canManage && row.status === 'FAILED' ? (
          <Button size="small" type="link" onClick={() => void doRetry(row)}>
            重试
          </Button>
        ) : (
          <span style={{ color: '#bfbfbf' }}>—</span>
        ),
    },
  ];

  return (
    <div>
      <Card size="small" style={{ marginBottom: 12 }}>
        <Space wrap>
          <Select
            allowClear
            placeholder="状态"
            style={{ width: 140 }}
            value={status}
            onChange={(v) => {
              setStatus(v);
              setPage(1);
            }}
            options={AI_TASK_STATUS_OPTIONS}
          />
          <Select
            allowClear
            placeholder="来源项目"
            style={{ width: 220 }}
            value={projectId ?? undefined}
            onChange={(v) => {
              setProjectId(v ?? null);
              setPage(1);
            }}
            showSearch
            optionFilterProp="label"
            options={projects.map((p) => ({ value: p.id, label: p.name }))}
          />
          <Button icon={<ReloadOutlined />} onClick={() => void load()}>
            刷新
          </Button>
        </Space>
      </Card>

      {error ? (
        <Alert
          type="error"
          showIcon
          style={{ marginBottom: 12 }}
          message="任务队列读取失败"
          description={error}
        />
      ) : null}

      <Card size="small" styles={{ body: { padding: 0 } }}>
        <Table<AiTask>
          rowKey="taskId"
          loading={loading}
          columns={columns}
          dataSource={rows}
          scroll={{ x: 1200 }}
          locale={{ emptyText: loading ? <span /> : <Empty description="暂无解析任务" /> }}
          pagination={{
            current: page,
            pageSize: size,
            total,
            showSizeChanger: true,
            showTotal: (t) => `共 ${t} 条`,
            onChange: (p, s) => {
              setPage(p);
              setSize(s);
            },
          }}
        />
      </Card>
    </div>
  );
}

/* ==================== ③ 服务自检 ==================== */

const MODEL_LABELS: { key: 'chat' | 'ocr' | 'embedding' | 'reranker'; label: string }[] = [
  { key: 'chat', label: '对话模型' },
  { key: 'ocr', label: 'OCR 识别' },
  { key: 'embedding', label: '向量化模型' },
  { key: 'reranker', label: '重排模型' },
];

/** 快速探活不探的三个模型（深度自检才探）：用来判断要不要提示"点深度自检" */
const MODEL_KEYS_DEEP_ONLY: ('chat' | 'embedding' | 'reranker')[] = ['chat', 'embedding', 'reranker'];

function HealthTab() {
  const [health, setHealth] = useState<AiHealth | null>(null);
  const [loading, setLoading] = useState(false);
  /**
   * 深度自检单独一个 loading：它会真的去 ping 平台模型（几秒到十几秒）。
   * 不复用卡片 loading——那会把已经显示出来的结论整块换成骨架屏，
   * 也没法在按钮上表达"正在探测"。
   */
  const [deepLoading, setDeepLoading] = useState(false);
  /** 当前结果是否来自深度自检（决定"未探测"提示与检测方式文案） */
  const [deepProbed, setDeepProbed] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async (deep = false) => {
    if (deep) {
      setDeepLoading(true);
    } else {
      setLoading(true);
    }
    try {
      // deep=true 时 api 层会放宽超时（见 AI_DEEP_HEALTH_TIMEOUT_MS）：
      // 探测本身要几秒到十几秒，不能被默认短超时掐断而误报成"服务不可用"
      setHealth(await aiApi.health(deep));
      setDeepProbed(deep);
      setError(null);
    } catch (e) {
      setHealth(null);
      setDeepProbed(false);
      setError((e as Error).message || '服务自检接口调用失败');
    } finally {
      setLoading(false);
      setDeepLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  /**
   * 三态：可用 / 不可用 / **未探测**。
   *
   * 后端在没探测那个模型时给 null——以前这里渲染成"未知"，看起来像"探了但看不出结论"，
   * 用户会以为系统坏了。实际语义是"这次没探"，必须和"不可用"区分开。
   */
  const okTag = (ok?: boolean | null) =>
    ok === true ? (
      <Tag color="success" icon={<CheckCircleOutlined />}>
        可用
      </Tag>
    ) : ok === false ? (
      <Tag color="error" icon={<CloseCircleOutlined />}>
        不可用
      </Tag>
    ) : (
      <Tag>未探测</Tag>
    );

  /** 有没有该探却没探的模型（快速探活下三个恒为 null，需要引导用户点深度自检） */
  const hasUnprobed =
    !!health && MODEL_KEYS_DEEP_ONLY.some((k) => health.models?.[k] === null || health.models?.[k] === undefined);

  return (
    <Card
      size="small"
      title="AI 服务自检"
      loading={loading}
      extra={
        <Space>
          <Button icon={<ReloadOutlined />} onClick={() => void load()}>
            重新检测
          </Button>
          <Button
            type="primary"
            icon={<ExperimentOutlined />}
            loading={deepLoading}
            onClick={() => void load(true)}
          >
            深度自检
          </Button>
        </Space>
      }
    >
      {error ? (
        <Alert
          type="error"
          showIcon
          message="无法获取服务状态"
          description={
            <>
              <div>{error}</div>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                此时附件解析与问答都不可用；附件中心会显示"AI 服务不可用"，而不是把失败当成"未找到"。
              </Typography.Text>
            </>
          }
        />
      ) : health ? (
        <>
          {health.available ? (
            <Alert
              type="success"
              showIcon
              style={{ marginBottom: 12 }}
              message="AI 服务可用"
              description={health.message || '知识库解析与问答均正常。'}
            />
          ) : (
            <Alert
              type="error"
              showIcon
              style={{ marginBottom: 12 }}
              message="AI 服务不可用"
              description={
                <>
                  <div>{health.message || '未提供原因'}</div>
                  <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    不可用期间：附件不会入库、问答会直接报错（不会返回"未找到"）。请检查 AI 服务与平台网关。
                  </Typography.Text>
                </>
              }
            />
          )}

          <Row gutter={[12, 12]}>
            <Col xs={24} lg={12}>
              <Descriptions size="small" column={1} bordered>
                <Descriptions.Item label="AI 服务"> {okTag(health.available)}</Descriptions.Item>
                <Descriptions.Item label="平台网关"> {okTag(health.platformReachable)}</Descriptions.Item>
                <Descriptions.Item label="向量后端">
                  <Tag color="geekblue">{aiVectorBackendText(health.vectorBackend)}</Tag>
                </Descriptions.Item>
                <Descriptions.Item label="服务地址">
                  <Typography.Text style={{ fontSize: 12 }}>{health.aiServiceBaseUrl || '-'}</Typography.Text>
                </Descriptions.Item>
                <Descriptions.Item label="检测时间">
                  {fmtDateTime(health.checkedAt)}（{deepProbed ? '深度自检' : '快速探活'}）
                </Descriptions.Item>
              </Descriptions>
            </Col>
            <Col xs={24} lg={12}>
              <Descriptions size="small" column={1} bordered>
                <Descriptions.Item label="文档数">{health.documentCount ?? '-'}</Descriptions.Item>
                <Descriptions.Item label="待处理任务数">{health.pendingTaskCount ?? '-'}</Descriptions.Item>
                {MODEL_LABELS.map((m) => (
                  <Descriptions.Item key={m.key} label={m.label}>
                    {okTag(health.models?.[m.key])}
                  </Descriptions.Item>
                ))}
              </Descriptions>
            </Col>
          </Row>

          {hasUnprobed ? (
            <Alert
              type="info"
              showIcon
              style={{ marginTop: 12 }}
              message="对话 / 向量化 / 重排模型：未探测"
              description={
                <Typography.Text style={{ fontSize: 12 }}>
                  默认只做 OCR 快速探活（打开页面就能出结论，不用等）。
                  点右上角「深度自检」可实际探测对话 / 向量化 / 重排模型——它会真的去 ping 平台模型，
                  需要几秒到十几秒。
                </Typography.Text>
              }
            />
          ) : null}

          <Typography.Paragraph type="secondary" style={{ fontSize: 12, marginTop: 12, marginBottom: 0 }}>
            判定口径：四个模型任一不可用都会让解析或问答能力不完整——OCR 不可用影响扫描件入库，
            向量/重排模型不可用会让检索降级（问答会显示"降级"提示），对话模型不可用则问答直接失败。
            「未探测」= 本次没探过（不是"探了不知道"，更不是不可用）。
          </Typography.Paragraph>
        </>
      ) : (
        <Empty description="暂无检测结果" />
      )}
    </Card>
  );
}
