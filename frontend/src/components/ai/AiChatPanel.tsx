/**
 * 问答面板（**唯一一份对话实现**：悬浮窗与 `/ai` 页的「问答助手」页签共用）
 * ----------------------------------------------------------------
 * 设计取舍（对应方案 §3.2、§8.3、§10）：
 *  - 只有"消息流 + 范围 + 出处 + 工具轨迹 + 降级提示 + 清空"，不做多会话/停止生成/反馈按钮
 *    （P2 才做，留个不能用的按钮比没有更糟）；
 *  - "未找到"是**后端正常回答的一种结果**，按普通答案渲染；只有请求失败（HTTP/业务码非 0）才进错误态。
 *    两者外观必须区分：方案 §6 与 §9 明确"AI 服务不可用不许降级成没找到"；
 *  - 引用可点击：直接复用主系统既有 `AttachmentPreviewModal` 打开附件原文，并用其 `pageNo`
 *    参数定位到引用页码（PDF 走 `#page=N`）。引用缺 attachmentId 时用文档列表接口映射一次
 *    （见 `api/ai.ts` 的 resolveCitationAttachment）；映射不到就按"附件已删除"提示，**不做成坏链接**。
 *  - 引用还带一个「溯源」入口（《RAG流水线设计与并发管理》§4.5.1）：展开"答案 [n] → 切片 chunk_key
 *    → 该附件的产物摘要 → 原文第 N 页"的每一跳，缺哪一跳就写明"该环节未上报"。
 *    它**不改动**上面那条点击语义（点标签仍然是打开原文），只是并排多一个入口。
 *  - **一份实现、两种布局**（`layout`，2026-11-05）：悬浮窗（520 宽）用 `panel`，
 *    会话/历史靠两个抽屉；`/ai` 的问答工作台用 `workbench`，会话列表移到左栏
 *    （`AiConversationSidebar`）、消息区限宽居中，不再显示那两个抽屉入口。
 *    布局只换外壳——消息渲染、引用点击、溯源、降级提示**全是同一条代码路径**，不许写第二份。
 */
import { useCallback, useEffect, useRef, useState } from 'react';
import { Alert, App, Button, Collapse, Drawer, Empty, Input, Popconfirm, Space, Spin, Tag, Tooltip, Typography } from 'antd';
import {
  ClearOutlined,
  DeleteOutlined,
  HistoryOutlined,
  MessageOutlined,
  ReloadOutlined,
  DatabaseOutlined,
  SendOutlined,
} from '@ant-design/icons';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { aiApi } from '@/api/ai';
import AiScopePicker, { AiScopeState } from '@/components/ai/AiScopePicker';
import CitationTraceDrawer from '@/components/ai/CitationTraceDrawer';
import { useAttachmentPreview } from '@/components/ai/useAttachmentPreview';
import { AiAskLogItem, AiChatAnswer, AiCitation, AiClarify, AiConversationItem, AiSystemDatum } from '@/types/ai';
import { fmtDateTime } from '@/utils/format';

/** 会话内的一条消息（不引状态管理库，符合 §10「对话流用 useState 局部状态」） */
export interface AiChatMessage {
  id: string;
  role: 'user' | 'ai';
  text: string;
  /** 仅 AI 消息：完整答案（含引用/轨迹/降级说明）；出错时为空 */
  answer?: AiChatAnswer;
  /** 仅 AI 消息：请求失败原因（与"未找到"是两回事） */
  error?: string;
  /**
   * 仅 AI 消息：模型需要澄清时的问题卡片（V24）。
   *
   * <p>为什么挂在消息上而不是全局 state：一条历史消息要能回看"当时问过什么"，
   * 而且同一会话里可能连续出现多次澄清，用全局状态会被后一次覆盖。
   */
  clarify?: AiClarify & { turnId: string };
  /** 该澄清是否已回答（回答后卡片置灰，不重复提交） */
  clarifyAnswered?: boolean;
}

/** 外部驱动面板打开某个会话：`nonce` 变化即触发一次（同一个 id 重复点击也能重新加载） */
export interface AiThreadRequest {
  conversationId: string;
  nonce: number;
}

interface Props {
  scope: AiScopeState;
  /** 切换该值会清空会话（例如换到另一个页面上下文） */
  scopeKey?: string;
  /** 面板高度（抽屉里算满，页面内给固定高度） */
  height?: number | string;
  /**
   * 布局变体：`panel`（默认，悬浮窗用，靠「会话 / 历史」两个抽屉）
   * 或 `workbench`（`/ai` 工作台用：会话在左栏、消息区限宽居中，两个抽屉入口不再显示）。
   * 只影响外壳，不影响消息渲染与引用/溯源逻辑。
   */
  layout?: 'panel' | 'workbench';
  /**
   * 上报当前对话规模（轮数 / 字符数），供外层渲染「上下文占用」。
   *
   * <p>为什么由内核上报而不是外层自己算：消息只存在内核里（工作台把内核当黑盒用），
   * 外层拿不到；与其把消息状态提升（会牵动发送/引用/恢复等一堆逻辑），不如留一个只读出口。
   */
  onStats?: (stats: { turns: number; chars: number }) => void;
  /** 外部驱动打开某会话（左栏点击）；不传表示不由外部接管 */
  threadRequest?: AiThreadRequest | null;
  /** 当前会话变化时通知外部（左栏据此高亮） */
  onConversationChange?: (conversationId: string | null) => void;
}

const WELCOME: AiChatMessage = {
  id: 'welcome',
  role: 'ai',
  text: [
    '你好，我可以基于**知识库里的附件原文**回答问题，并在答案里给出处（文件名 + 页码）。',
    '',
    '- 问题里的金额、页数等以原文为准；查不到我会直接说**未找到**，不会猜。',
    '- 顶部可选择提问范围（默认跟随当前项目页），范围之外的文档我不会读到。',
    '- 点击答案下方的出处标签，可直接打开附件原文并跳到对应页码。',
    '- 出处旁边的「溯源」会展开这条引用的完整链路（切片键 → 附件与页码 → 产物摘要 → 原文页），取不到的环节会写明"该环节未上报"。',
  ].join('\n'),
};

export default function AiChatPanel({
  scope,
  scopeKey,
  height,
  layout = 'panel',
  threadRequest,
  onStats,
  onConversationChange,
}: Props) {
  const isWorkbench = layout === 'workbench';
  // 用 App.useApp() 而不是静态 message：与主系统其它组件一致，且能拿到 ConfigProvider 主题
  const { message } = App.useApp();
  /** 附件原文预览（与 /ai 文档库共用同一份实现） */
  const preview = useAttachmentPreview();

  const [messages, setMessages] = useState<AiChatMessage[]>([WELCOME]);
  const [input, setInput] = useState('');
  const [sending, setSending] = useState(false);
  /** 会话 id 由后端返回，继续提问时带上（P0 后端可忽略，但不影响契约） */
  const [conversationId, setConversationId] = useState<string | null>(null);
  /**
   * 会话粘性（2026-11-06）：conversationId 原先只活在组件内存里，关掉悬浮窗/刷新页面就丢了，
   * 用户看到的就是"每次对话都是新的、没有上下文"。这里按"范围"把它存进 localStorage，
   * 重新打开同一范围时自动接上上一轮（消息也从服务端拉回来，不是空面板）。
   */
  const convStorageKey = `pm.ai.conv.${scopeKey ?? 'all'}`;
  /** 正在解析附件 id 的引用 key（防止连点重复触发映射请求） */
  const [openingKey, setOpeningKey] = useState<string | null>(null);
  /** 溯源抽屉：当前要溯源的那条引用（null = 关闭） */
  const [traceCitation, setTraceCitation] = useState<AiCitation | null>(null);
  const [traceOpen, setTraceOpen] = useState(false);
  /** 问答历史（V17）：抽屉开关与数据 */
  const [historyOpen, setHistoryOpen] = useState(false);
  const [historyLoading, setHistoryLoading] = useState(false);
  const [historyRows, setHistoryRows] = useState<AiAskLogItem[]>([]);
  /** 会话列表（V20）：抽屉开关与数据 */
  const [convOpen, setConvOpen] = useState(false);
  const [convLoading, setConvLoading] = useState(false);
  const [convRows, setConvRows] = useState<AiConversationItem[]>([]);
  const listRef = useRef<HTMLDivElement | null>(null);

  /**
   * 载入会话线程（V20 会话 + V21 明细）：把每一轮还原成一对消息。
   *
   * ⚠️ 关键在「带上当时的结构化明细」：旧实现（2026-11-04）只回放纯文本，所以历史里的答案
   * 既看不到引用、也点不开出处——这正是用户反馈的「内容和实际问答对不上、出处不能跳转」。
   * 现在把 `citations / toolTrace / systemData` 一起还原，历史与实时走**同一条渲染路径**
   * （引用点击、溯源入口一行都不用改）。
   *
   * `citations === null` 表示该轮**没有留存**明细（V21 之前的存量，或当时序列化失败）：
   * 此时不构造明细，气泡按纯文本渲染——不能伪装成"这一轮没有引用"，那是另一种事实。
   *
   * @return 该会话的轮数
   */
  const openThread = useCallback(async (targetConversationId: string) => {
    setConvLoading(true);
    try {
      const rows = await aiApi.conversationMessages(targetConversationId);
      const restored: AiChatMessage[] = [WELCOME];
      for (const row of rows) {
        restored.push({ id: `cu-${row.id}`, role: 'user', text: row.question });
        const hasDetail = Array.isArray(row.citations);
        restored.push({
          id: `ca-${row.id}`,
          role: 'ai',
          text: row.answer || row.answerDigest || '（该记录仅存摘要，无完整答案）',
          answer: hasDetail
            ? {
                answer: row.answer || '',
                citations: row.citations ?? [],
                toolTrace: row.toolTrace ?? [],
                systemData: row.systemData ?? [],
                degraded: row.degraded === 1,
                notice: row.notice ?? null,
                elapsedMs: row.elapsedMs ?? null,
              }
            : undefined,
        });
      }
      setMessages(restored);
      setConversationId(targetConversationId);
      return rows.length;
    } finally {
      setConvLoading(false);
    }
  }, []);

  // 外部驱动（左栏点击）：nonce 变化才加载一次，同一个会话连点也不会重复请求
  const lastThreadNonceRef = useRef(0);
  useEffect(() => {
    if (!threadRequest || threadRequest.nonce === lastThreadNonceRef.current) return;
    lastThreadNonceRef.current = threadRequest.nonce;
    void openThread(threadRequest.conversationId);
  }, [threadRequest, openThread]);

  // 首次挂载：接上该范围上次的会话（只尝试一次；失败就当没有，不影响新对话）
  const restoredRef = useRef(false);
  useEffect(() => {
    if (restoredRef.current) {
      return;
    }
    restoredRef.current = true;
    const saved = localStorage.getItem(convStorageKey);
    if (saved) {
      void openThread(saved).catch(() => localStorage.removeItem(convStorageKey));
    }
  }, [convStorageKey, openThread]);

  // 会话 id 变化即落盘（只存非空；清空动作里显式删）
  useEffect(() => {
    if (conversationId) {
      localStorage.setItem(convStorageKey, conversationId);
    }
  }, [conversationId, convStorageKey]);

  // 会话变化通知外部（左栏据此高亮当前线程）
  useEffect(() => {
    onConversationChange?.(conversationId);
  }, [conversationId, onConversationChange]);

  // 上下文切换（如从项目 A 页到项目 B 页、或用户手工改了范围）：清空会话，
  // 避免上一轮的引用与本轮范围不符——引用必须与"当前范围"这句承诺一致，否则会误导用户。
  const prevScopeRef = useRef(scopeKey);
  useEffect(() => {
    if (prevScopeRef.current === scopeKey) return;
    prevScopeRef.current = scopeKey;
    setMessages([WELCOME]);
    setConversationId(null);
    setInput('');
    // 静默清空会让用户以为"对话丢了"，明确告知原因
    localStorage.removeItem(convStorageKey);
    void message.info('提问范围已变化，已清空当前会话避免引用与范围不一致');
  }, [scopeKey, message]);

  // 上报对话规模（上下文占用）——只在消息变化时算，避免每次渲染都 setState
  useEffect(() => {
    if (!onStats) {
      return;
    }
    const chars = messages.reduce((sum, m) => sum + (m.text ? m.text.length : 0), 0);
    const turns = messages.filter((m) => m.role === 'user').length;
    onStats({ turns, chars });
  }, [messages, onStats]);

  // 新消息后滚到底部（对话流最常见的可用性细节）
  useEffect(() => {
    const el = listRef.current;
    if (el) el.scrollTop = el.scrollHeight;
  }, [messages, sending]);

  const send = useCallback(async () => {
    const q = input.trim();
    if (!q || sending) return;
    const userMsg: AiChatMessage = { id: `u-${Date.now()}`, role: 'user', text: q };
    setMessages((prev) => [...prev, userMsg]);
    setInput('');
    setSending(true);
    try {
      // 范围就是 projectId：传 null 表示"全部可访问范围"，由后端解析权限（§9 #9）
      const res = await aiApi.chat({
        question: q,
        projectId: scope.projectId,
        conversationId,
      });
      if (res.conversationId) setConversationId(res.conversationId);
      // 反问：这一轮模型没有给答案，而是给出结构化问题。
      // 消息正文留空（不渲染那段 JSON），由 clarify 卡片负责交互。
      const needInput = res.status === 'NEED_INPUT' && res.clarify && res.turnId;
      setMessages((prev) => [
        ...prev,
        {
          id: `a-${Date.now()}`,
          role: 'ai',
          text: needInput ? '' : res.answer || '',
          answer: res,
          clarify: needInput
            ? { ...(res.clarify as AiClarify), turnId: res.turnId as string }
            : undefined,
        },
      ]);
    } catch (e) {
      // 请求失败 = 服务/网络/权限问题，明确区别于"未找到"
      setMessages((prev) => [
        ...prev,
        {
          id: `e-${Date.now()}`,
          role: 'ai',
          text: '',
          error: (e as Error).message || 'AI 服务调用失败',
        },
      ]);
    } finally {
      setSending(false);
    }
  }, [input, sending, scope.projectId, conversationId]);

  /**
   * 点击引用出处 → 打开附件原文并定位到引用页码。
   *
   * 复用的是主系统既有的 `AttachmentPreviewModal`（PDF/图片/Office/文本各有渲染分支），
   * 因此只需要一个最小可用的 AttachmentItem：id + 文件名（fileExt 由文件名推出）。
   * fileSize 未知不影响渲染——该字段只用于"大文件先提示"那一步。
   *
   * attachmentId 的取得顺序：引用里直接给 → 文档列表接口按 docId/文件名映射一次（带缓存，见 useAttachmentPreview）。
   * 两者都拿不到（文档已删除等）时，**不打开也不跳转**，明确提示附件已删除。
   */
  const openCitation = useCallback(
    async (citation: AiCitation) => {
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
    },
    [preview],
  );

  /**
   * 回答澄清（V24）：把选项/自由输入交回，继续同一轮。
   *
   * <p>先落一条用户消息（用户要看到自己选了什么），再把卡片的 answered 置真，
   * 避免重复点击；失败时保留卡片可重试。
   */
  const answerClarify = useCallback(
    async (msgId: string, turnId: string, payload: { optionKey?: string; answerText?: string; label: string }) => {
      setMessages((prev) =>
        prev.map((m) => (m.id === msgId ? { ...m, clarifyAnswered: true } : m)),
      );
      setMessages((prev) => [
        ...prev,
        { id: `u-${Date.now()}`, role: 'user', text: payload.label },
      ]);
      setSending(true);
      try {
        const res = await aiApi.resumeChat({
          turnId,
          conversationId,
          optionKey: payload.optionKey,
          answerText: payload.answerText,
        });
        if (res.conversationId) setConversationId(res.conversationId);
        const needInput = res.status === 'NEED_INPUT' && res.clarify && res.turnId;
        setMessages((prev) => [
          ...prev,
          {
            id: `a-${Date.now()}`,
            role: 'ai',
            text: needInput ? '' : res.answer || '',
            answer: res,
            clarify: needInput
              ? { ...(res.clarify as AiClarify), turnId: res.turnId as string }
              : undefined,
          },
        ]);
      } catch (e) {
        setMessages((prev) => [
          ...prev,
          {
            id: `e-${Date.now()}`,
            role: 'ai',
            text: '',
            error: e instanceof Error ? e.message : '提交澄清失败',
          },
        ]);
      } finally {
        setSending(false);
      }
    },
    [conversationId],
  );

  const clear = () => {
    setMessages([WELCOME]);
    setConversationId(null);
    // 显式删掉"当前会话"，否则下次打开又会接回来（清空的意义就没了）
    localStorage.removeItem(convStorageKey);
  };

  /**
   * 历史记录 → 回到它所在的对话线程（2026-11-05 改）。
   *
   * 旧实现把单轮问答插进当前对话流并**开一个新会话**——看起来"载入了"，实际与该轮的上下文、
   * 引用链路全断了（用户反馈「内容和实际问答对不上、出处不能跳转」的直接原因）。
   * 现在：该轮有 `conversationId` 就打开整个线程（带 V21 明细，引用照样可点、可溯源）；
   * V20 之前的存量记录没有会话归属，才退回"单轮插入 + 新会话"，并如实说明原因。
   */
  const restoreHistory = async (row: AiAskLogItem) => {
    setHistoryOpen(false);
    if (row.conversationId) {
      const turns = await openThread(row.conversationId);
      void message.info(`已载入该轮所在的会话（${turns} 轮），可继续追问`);
      return;
    }
    setMessages((prev) => [
      ...prev,
      { id: `hu-${row.id}`, role: 'user' as const, text: row.question },
      {
        id: `ha-${row.id}`,
        role: 'ai' as const,
        text: row.answer || row.answerDigest || '（该记录仅存摘要，无完整答案）',
      },
    ]);
    setConversationId(null);
    void message.info('该轮早于会话功能上线（无可跳转的线程），已作为单轮载入');
  };

  /** 拉取问答历史（V17）：随作用域联动——限定了项目就只看该项目的提问 */
  const loadHistory = useCallback(async () => {
    setHistoryLoading(true);
    try {
      const rows = await aiApi.askLogs({ projectId: scope.projectId, size: 30 });
      setHistoryRows(rows);
    } finally {
      setHistoryLoading(false);
    }
  }, [scope.projectId]);

  const openHistory = () => {
    setHistoryOpen(true);
    void loadHistory();
  };

  // ── 会话列表（V20）：列出 / 载入 / 删除 ─────────────────────────
  const loadConversations = useCallback(async () => {
    setConvLoading(true);
    try {
      const rows = await aiApi.conversations({ projectId: scope.projectId, size: 30 });
      setConvRows(rows);
    } finally {
      setConvLoading(false);
    }
  }, [scope.projectId]);

  const openConversations = () => {
    setConvOpen(true);
    void loadConversations();
  };

  /**
   * 载入某个会话（会话抽屉入口）：与左栏点击走**同一个** `openThread`，
   * 回放带上 V21 明细（历史里的引用同样能点开原文、能看溯源）。
   */
  const loadConversation = async (item: AiConversationItem) => {
    const turns = await openThread(item.conversationId);
    setConvOpen(false);
    void message.info(`已载入会话（${turns} 轮），继续追问会带上之前的内容`);
  };

  /** 删除会话：审计留痕保留，只从列表与"继续追问"里移除 */
  const removeConversation = async (item: AiConversationItem) => {
    setConvLoading(true);
    try {
      await aiApi.deleteConversation(item.conversationId);
      if (conversationId === item.conversationId) {
        // 删的就是当前正在聊的会话：本地也一并清掉，避免"看似还在续聊、实际已断档"
        setMessages([WELCOME]);
        setConversationId(null);
      }
      await loadConversations();
      void message.success('会话已删除（问答留痕保留在历史里）');
    } finally {
      setConvLoading(false);
    }
  };

  /**
   * 溯源入口：打开"这一条引用是怎么来的"抽屉。
   * 与 `openCitation` 是**两个动作**——一个去原文（现状语义不变），一个看链路（新增），
   * 因此抽屉不预取原文、也不影响引用标签本身的点击行为。
   */
  const openTrace = useCallback((citation: AiCitation) => {
    setTraceCitation(citation);
    setTraceOpen(true);
  }, []);

  // 高度：抽屉里给满高；页面内默认 60vh；工作台交给外层容器（flex 撑满）
  const bodyHeight = height ?? (isWorkbench ? '100%' : '60vh');

  return (
    <div style={{ display: 'flex', flexDirection: 'column', height: bodyHeight }}>
      {/* 顶部：范围必须显式可见（安全相关） */}
      <div
        style={{
          padding: '8px 12px',
          borderBottom: '1px solid #f0f0f0',
          display: 'flex',
          justifyContent: 'space-between',
          alignItems: 'center',
          flexWrap: 'wrap',
          gap: 8,
        }}
      >
        <AiScopePicker scope={scope} compact />
        <Space size={4}>
          {/* 工作台布局下会话列表在左栏，这两个抽屉入口不再重复出现 */}
          {isWorkbench ? null : (
            <>
              <Button size="small" icon={<MessageOutlined />} onClick={openConversations}>
                会话
              </Button>
              <Button size="small" icon={<HistoryOutlined />} onClick={openHistory}>
                历史
              </Button>
            </>
          )}
          <Button size="small" icon={<ClearOutlined />} onClick={clear} disabled={sending}>
            清空会话
          </Button>
        </Space>
      </div>

      {/* 消息流 */}
      <div
        ref={listRef}
        style={{
          flex: 1,
          overflow: 'auto',
          padding: isWorkbench ? '24px 20px 32px' : 12,
          background: isWorkbench ? '#fff' : '#fafbfc',
          scrollBehavior: 'smooth',
        }}
      >
        {/* 工作台里消息区限宽居中：满屏宽的一行字在实际 27 寸屏上没法读 */}
        <div style={{ maxWidth: isWorkbench ? 860 : undefined, margin: '0 auto' }}>
          {messages.length === 0 ? <Empty description="还没有对话" /> : null}
          {messages.map((m) => (
            <MessageBubble
              key={m.id}
              msg={m}
              onCitationClick={openCitation}
              onCitationTrace={openTrace}
              openingKey={openingKey}
              onClarifyAnswer={(msgId, turnId, payload) => void answerClarify(msgId, turnId, payload)}
            />
          ))}
          {sending ? (
            <div style={{ padding: '8px 4px', color: '#8c8c8c', fontSize: 12 }}>
              <Spin size="small" /> 正在检索知识库并生成回答…
            </div>
          ) : null}
        </div>
      </div>

      {/* 输入区：工作台用"圆角输入框 + 圆形发送钮"（与主流 agent 工具一致）；悬浮窗保持紧凑 */}
      <div
        style={{
          padding: isWorkbench ? '12px 20px 14px' : 8,
          borderTop: isWorkbench ? 'none' : '1px solid #f0f0f0',
          background: '#fff',
        }}
      >
        <div style={{ maxWidth: isWorkbench ? 860 : undefined, margin: '0 auto' }}>
          {isWorkbench ? (
            <div
              style={{
                display: 'flex',
                alignItems: 'flex-end',
                gap: 8,
                border: '1px solid #e5e7eb',
                borderRadius: 16,
                padding: '8px 8px 8px 14px',
                background: '#fff',
                boxShadow: '0 2px 10px rgba(15,23,42,.05)',
                transition: 'border-color .15s ease, box-shadow .15s ease',
              }}
              onFocusCapture={(e) => {
                e.currentTarget.style.borderColor = '#93c5fd';
                e.currentTarget.style.boxShadow = '0 0 0 3px rgba(59,130,246,.12)';
              }}
              onBlurCapture={(e) => {
                e.currentTarget.style.borderColor = '#e5e7eb';
                e.currentTarget.style.boxShadow = '0 2px 10px rgba(15,23,42,.05)';
              }}
            >
              <Input.TextArea
                value={input}
                onChange={(e) => setInput(e.target.value)}
                placeholder="就当前范围提问，例如：这个项目的合同金额和付款节点是什么？"
                autoSize={{ minRows: 1, maxRows: 6 }}
                variant="borderless"
                style={{ padding: 0, fontSize: 14 }}
                onPressEnter={(e) => {
                  if (!e.shiftKey) {
                    e.preventDefault();
                    void send();
                  }
                }}
                disabled={sending}
              />
              <Button
                type="primary"
                shape="circle"
                size="large"
                icon={<SendOutlined />}
                onClick={() => void send()}
                loading={sending}
                disabled={!input.trim()}
                style={{ flex: '0 0 auto' }}
              />
            </div>
          ) : (
            <Space.Compact style={{ width: '100%' }}>
              <Input.TextArea
                value={input}
                onChange={(e) => setInput(e.target.value)}
                placeholder="就当前范围提问，例如：这个项目的合同金额和付款节点是什么？"
                autoSize={{ minRows: 1, maxRows: 4 }}
                onPressEnter={(e) => {
                  // Enter 发送，Shift+Enter 换行（与主流问答窗一致）
                  if (!e.shiftKey) {
                    e.preventDefault();
                    void send();
                  }
                }}
                disabled={sending}
              />
              <Button
                type="primary"
                icon={<SendOutlined />}
                onClick={() => void send()}
                loading={sending}
                disabled={!input.trim()}
              >
                发送
              </Button>
            </Space.Compact>
          )}
          <div
            style={{
              fontSize: 12,
              color: '#8c8c8c',
              marginTop: isWorkbench ? 8 : 4,
              textAlign: isWorkbench ? 'center' : 'left',
            }}
          >
            答案只来自知识库原文与系统数据；查不到会明确说"未找到"。
          </div>
        </div>
      </div>

      {/* 引用预览：就地打开，不跳页、不打断当前范围与对话 */}
      {preview.el}

      {/* 溯源抽屉：答案 [n] → 切片 → 产物摘要 → 原文页（§4.5.1 的每一跳） */}
      <CitationTraceDrawer
        citation={traceCitation}
        open={traceOpen}
        onClose={() => setTraceOpen(false)}
      />

      {/* 会话列表（V20）：载入历史会话继续追问 / 删除；history 由后端按 conversation_id 组装 */}
      <Drawer
        title="历史会话"
        open={convOpen}
        onClose={() => setConvOpen(false)}
        width={480}
        destroyOnClose
        extra={
          <Button size="small" icon={<ReloadOutlined />} onClick={() => void loadConversations()}>
            刷新
          </Button>
        }
      >
        {convLoading ? (
          <div style={{ textAlign: 'center', padding: 24 }}>
            <Spin />
          </div>
        ) : convRows.length === 0 ? (
          <Empty description="还没有会话（提问后自动生成）" />
        ) : (
          <div>
            {convRows.map((item) => (
              <div
                key={item.conversationId}
                style={{
                  padding: '10px 4px',
                  borderBottom: '1px solid #f0f0f0',
                  display: 'flex',
                  justifyContent: 'space-between',
                  alignItems: 'center',
                  gap: 8,
                }}
              >
                <div
                  style={{ flex: 1, cursor: 'pointer', minWidth: 0 }}
                  onClick={() => void loadConversation(item)}
                >
                  <div style={{ fontWeight: 500, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                    {item.question || '（无标题会话）'}
                  </div>
                  <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    {fmtDateTime(item.lastTime)}
                    {` ｜ ${item.turns} 轮`}
                    {item.projectId ? ` ｜ 项目 #${item.projectId}` : ' ｜ 全部范围'}
                    {conversationId === item.conversationId ? ' ｜ 当前会话' : ''}
                  </Typography.Text>
                </div>
                <Popconfirm
                  title="删除这个会话？"
                  description="问答留痕保留在「历史」里，只是不能再续聊。"
                  onConfirm={() => void removeConversation(item)}
                >
                  <Button size="small" type="text" danger icon={<DeleteOutlined />} />
                </Popconfirm>
              </div>
            ))}
          </div>
        )}
      </Drawer>

      {/* 问答历史（V17）：当前用户自己的最近提问，点击展开完整答案 */}
      <Drawer
        title="问答历史"
        open={historyOpen}
        onClose={() => setHistoryOpen(false)}
        width={480}
        destroyOnClose
        extra={
          <Button size="small" icon={<ReloadOutlined />} onClick={() => void loadHistory()}>
            刷新
          </Button>
        }
      >
        {historyLoading ? (
          <div style={{ textAlign: 'center', padding: 24 }}>
            <Spin />
          </div>
        ) : historyRows.length === 0 ? (
          <Empty description="还没有提问记录" />
        ) : (
          <Collapse
            ghost
            items={historyRows.map((row) => ({
              key: row.id,
              label: (
                <div>
                  <div style={{ fontWeight: 500 }}>{row.question}</div>
                  <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    {fmtDateTime(row.createTime)}
                    {row.projectId ? ` ｜ 项目 #${row.projectId}` : ' ｜ 全部范围'}
                    {row.citedCount ? ` ｜ ${row.citedCount} 条引用` : ''}
                    {row.degraded ? ' ｜ 已降级' : ''}
                  </Typography.Text>
                </div>
              ),
              children: (
                <div>
                  {row.answer ? (
                    <div className="ai-md">
                      <div className="md-body"><ReactMarkdown remarkPlugins={[remarkGfm]}>{row.answer}</ReactMarkdown></div>
                    </div>
                  ) : (
                    <Typography.Text type="secondary">
                      {(row.answerDigest || '（无答案内容）') + '（早期记录仅存摘要）'}
                    </Typography.Text>
                  )}
                  {row.notice ? (
                    <Alert style={{ marginTop: 8 }} type={row.degraded ? 'warning' : 'info'} showIcon message={row.notice} />
                  ) : null}
                  {row.answer ? (
                    <Button
                      size="small"
                      type="link"
                      style={{ padding: 0, marginTop: 8 }}
                      onClick={() => void restoreHistory(row)}
                    >
                      载入到对话，继续追问 →
                    </Button>
                  ) : null}
                </div>
              ),
            }))}
          />
        )}
      </Drawer>
    </div>
  );
}

/* ==================== 单条消息 ==================== */

/**
 * 工具名 → 中文可读文案（§11.3：AI 侧只有一个受控查询工具 `query_business_data`）。
 *
 * 为什么不直接展示 `t.name`：那是给开发看的英文标识（`query_business_data`），
 * 用户看不懂，且会与 markdown 里的 `[1]` 引用挤在一起造成误解。
 * 未收录的名字**原样回落到 name**，不吞信息（与 `aiIndexStatusMeta` 同一取舍：
 * 后端将来新增工具时页面至少还能看到原始标识）。
 */
const AI_TOOL_NAME_TEXT: Record<string, string> = {
  query_business_data: '查询系统数据',
  search_documents: '检索文档',
  read_page: '读取原文页',
  calculate: '计算',
};

/**
 * 反问卡片（V24）：模型需要澄清时渲染的选项式问题。
 *
 * <p>为什么做成"选项 + 可自由输入"而不是纯文本追问：付款节点、合同归属这类问题的候选是**可枚举的**，
 * 点一下比打字快得多，也避免用户答成模型看不懂的措辞；但保留自由输入，防止候选不全时卡死。
 */
function ClarifyCard({
  msg,
  onAnswer,
}: {
  msg: AiChatMessage;
  onAnswer?: (msgId: string, turnId: string, payload: { optionKey?: string; answerText?: string; label: string }) => void;
}) {
  const clarify = msg.clarify!;
  const [free, setFree] = useState('');
  const answered = !!msg.clarifyAnswered;
  return (
    <div className="mt-1 rounded-xl border border-brand-100 bg-brand-50/50 p-3">
      <div className="text-[13px] font-medium text-slate-900">{clarify.question}</div>
      {clarify.reason ? (
        <div className="mt-1 text-[12px] leading-5 text-slate-500">依据：{clarify.reason}</div>
      ) : null}
      {clarify.options?.length ? (
        <div className="mt-2 flex flex-wrap gap-2">
          {clarify.options.map((o) => (
            <Button
              key={o.key}
              size="small"
              disabled={answered}
              onClick={() => onAnswer?.(msg.id, clarify.turnId, { optionKey: o.key, label: o.label })}
            >
              {o.label}
            </Button>
          ))}
        </div>
      ) : null}
      {clarify.allowFreeText !== false ? (
        <div className="mt-2 flex gap-2">
          <Input
            size="small"
            placeholder="或直接输入你的回答"
            value={free}
            disabled={answered}
            onChange={(e) => setFree(e.target.value)}
            onPressEnter={() => {
              const text = free.trim();
              if (text) onAnswer?.(msg.id, clarify.turnId, { answerText: text, label: text });
            }}
          />
          <Button
            size="small"
            type="primary"
            disabled={answered || !free.trim()}
            onClick={() => {
              const text = free.trim();
              if (text) onAnswer?.(msg.id, clarify.turnId, { answerText: text, label: text });
            }}
          >
            提交
          </Button>
        </div>
      ) : null}
      {answered ? (
        <div className="mt-2 text-[12px] text-slate-400">已提交，正在继续…</div>
      ) : null}
    </div>
  );
}

export function aiToolNameText(name?: string | null): string {
  if (!name) return '未知工具';
  return AI_TOOL_NAME_TEXT[name] || name;
}

/**
 * 系统数据一条值：`value` + `unit`。
 * 契约里 `unit` 有的场景会跟着行数据一起给（如 `个`/`万元`），为 `null` 时不要渲染空串占位。
 */
function systemDatumValue(d: AiSystemDatum): string {
  const value = d.value === null || d.value === undefined || d.value === '' ? '-' : String(d.value);
  return d.unit ? `${value} ${d.unit}` : value;
}

/**
 * 「系统数据」区块（§11 受控查询结果，与「文档依据」严格分开）。
 *
 * 审计硬要求：**口径（caliber）与数据时间（dataTime）必须与数字同时可见**，
 * 否则一个孤零零的数字无法对账（§11.4：「模型必须能原话转述」）。
 * 因此二者不做折叠、不做 tooltip 隐藏，直接排在每条数据下方。
 *
 * 视觉上与「出处（citations）」的区别：本块是**灰底 + 数据库图标 + 独立小标题**，
 * 出处是白底蓝色 Tag —— 用户一眼能分清"这个数字来自系统表"还是"这句话来自某份文档第 N 页"。
 */
function SystemDataBlock({ data }: { data: AiSystemDatum[] }) {
  return (
    <div
      style={{
        marginTop: 10,
        padding: '8px 10px',
        background: '#f6f8fa',
        border: '1px solid #e6ebf0',
        borderLeft: '3px solid #2f5d8a',
        borderRadius: 6,
      }}
    >
      <div style={{ fontSize: 12, fontWeight: 600, color: '#2f5d8a', marginBottom: 4 }}>
        <DatabaseOutlined /> 来自系统数据
      </div>
      {data.map((d, i) => (
        // key 用下标而不只是 label：同一块数据里 label 允许重复，用 label 会触发 React 重复 key 警告
        <div
          key={`${d.label}-${i}`}
          style={{
            padding: '3px 0',
            borderTop: i === 0 ? 'none' : '1px dashed #e6ebf0',
          }}
        >
          <div style={{ fontSize: 13, color: '#1f2329' }}>
            <span style={{ color: '#595959' }}>{d.label}：</span>
            <b>{systemDatumValue(d)}</b>
          </div>
          {/* 口径与数据时间：审计要求，必须同时显示，不折叠不省略 */}
          <div style={{ fontSize: 12, color: '#8c8c8c', lineHeight: 1.6 }}>
            <span>口径：{d.caliber || '未提供'}</span>
            <span style={{ margin: '0 6px' }}>·</span>
            <span>数据时间：{d.dataTime || '未提供'}</span>
            {d.scope ? (
              <>
                <span style={{ margin: '0 6px' }}>·</span>
                <span>范围：{d.scope}</span>
              </>
            ) : null}
          </div>
        </div>
      ))}
    </div>
  );
}

/**
 * 单条消息气泡。
 *
 * <p>**导出**是有意的：`/ai` 的「问答留痕」页要把一条历史记录渲染成同样的气泡，
 * 而"引用可点击、可溯源"的语义必须与对话里一模一样——复制一份实现迟早会走样
 * （历史上就出现过"历史里出处点不开"）。所以留痕页复用这个组件，不另写渲染。
 */
export function MessageBubble({
  msg,
  onCitationClick,
  onCitationTrace,
  openingKey,
  onClarifyAnswer,
}: {
  msg: AiChatMessage;
  onCitationClick: (c: AiCitation) => void;
  /** 溯源入口：看"这条引用是怎么来的"（点标签仍是打开原文，两者互不影响） */
  onCitationTrace: (c: AiCitation) => void;
  openingKey: string | null;
  /** 回答澄清（V24）：把选项/自由输入交回，继续同一轮 */
  onClarifyAnswer?: (
    msgId: string,
    turnId: string,
    payload: { optionKey?: string; answerText?: string; label: string },
  ) => void;
}) {
  const isUser = msg.role === 'user';
  return (
    // 版式对齐主流 Agent 面板（2026-11-06）：用户右侧浅色气泡，AI 侧**不用气泡**、
    // 只有头像 + 正文，靠留白区分——一张白卡片套文字在长答案下会显得很挤。
    <div className={`mb-6 flex gap-3 ${isUser ? 'justify-end' : 'justify-start'}`}>
      {!isUser ? (
        <div className="mt-1 flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-brand-50 text-[11px] font-semibold text-brand-600 ring-1 ring-brand-100">
          AI
        </div>
      ) : null}
      <div
        className={
          isUser
            ? 'max-w-[80%] whitespace-pre-wrap break-words rounded-2xl bg-slate-100 px-4 py-2.5 text-[14px] leading-7 text-slate-900'
            : 'min-w-0 max-w-[92%] flex-1 break-words text-[14px] leading-7 text-slate-900'
        }
      >
        {msg.error ? (
          <Alert
            type="error"
            showIcon
            message="AI 服务调用失败"
            description={
              <>
                <div>{msg.error}</div>
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  这是服务/网络/权限问题，<b>不代表知识库里没有资料</b>；可在「AI 与知识库 → 服务自检」查看服务状态。
                </Typography.Text>
              </>
            }
          />
        ) : isUser ? (
          <span style={{ whiteSpace: 'pre-wrap' }}>{msg.text}</span>
        ) : msg.clarify ? (
          <ClarifyCard msg={msg} onAnswer={onClarifyAnswer} />
        ) : (
          <>
            {/* markdown 渲染复用既有依赖 react-markdown（§10 不新增依赖） */}
            <div className="pm-md-body">
              <div style={{ display: 'flex', justifyContent: 'flex-end', marginBottom: 2 }}>
                <Typography.Text copyable={{ text: msg.text }} style={{ fontSize: 12 }}>
                  复制
                </Typography.Text>
              </div>
              <div className="md-body"><ReactMarkdown remarkPlugins={[remarkGfm]}>{msg.text}</ReactMarkdown></div>
            </div>

            {msg.answer?.degraded ? (
              <Alert
                type="warning"
                showIcon
                style={{ marginTop: 8 }}
                message="本次回答处于降级状态"
                description={msg.answer.notice || '检索能力不完整，结论仅供参考，请以原文为准。'}
              />
            ) : msg.answer?.notice ? (
              <Alert type="info" showIcon style={{ marginTop: 8 }} message={msg.answer.notice} />
            ) : null}

            {msg.answer?.systemData?.length ? (
              <SystemDataBlock data={msg.answer.systemData} />
            ) : null}

            {msg.answer?.citations?.length ? (
              <div style={{ marginTop: 8 }}>
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  出处（点标签打开附件原文并跳到对应页；点「溯源」看这一条是怎么来的）：
                </Typography.Text>
                <div style={{ marginTop: 4, display: 'flex', flexWrap: 'wrap', gap: 6 }}>
                  {msg.answer.citations.map((c) => {
                    const clickable = !!(c.attachmentId || c.docId || c.filename);
                    const key = `${c.docId || c.filename || ''}-${c.index}`;
                    const label = `${c.filename || c.docId || '未知文档'}${
                      c.pageNo ? ` 第 ${c.pageNo} 页` : ''
                    }`;
                    return (
                      // Tag 与「溯源」并排：Tag 的既有语义（打开原文）不动，溯源是新增的第二个入口
                      <Space key={key} size={2}>
                        {clickable ? (
                          <Tag
                            color="blue"
                            style={{ cursor: 'pointer', marginInlineEnd: 0 }}
                            title={c.snippet || '点击打开附件原文'}
                            onClick={() => onCitationClick(c)}
                          >
                            [{c.index}] {label}
                            {openingKey === key ? ' 打开中…' : ''}
                            {typeof c.score === 'number' ? ` · ${c.score.toFixed(2)}` : ''}
                          </Tag>
                        ) : (
                          // 拿不到任何可定位信息：如实说明，不做成可点的坏链接
                          <Tag style={{ marginInlineEnd: 0 }}>
                            [{c.index}] {label}（附件已删除）
                          </Tag>
                        )}
                        <Tooltip title="看这一条引用的溯源链：切片键 → 所属附件与页码 → 产物摘要 → 原文页（缺哪一层都会写明「该环节未上报」）">
                          <Button
                            type="link"
                            size="small"
                            style={{ padding: 0, height: 'auto', fontSize: 12 }}
                            onClick={() => onCitationTrace(c)}
                          >
                            溯源
                          </Button>
                        </Tooltip>
                      </Space>
                    );
                  })}
                </div>
              </div>
            ) : null}

            {msg.answer?.toolTrace?.length ? (
              <Collapse
                ghost
                size="small"
                style={{ marginTop: 4 }}
                items={[
                  {
                    key: 'trace',
                    label: (
                      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                        依据与检索过程（{msg.answer.toolTrace.length} 步
                        {typeof msg.answer.elapsedMs === 'number'
                          ? ` · 耗时 ${(msg.answer.elapsedMs / 1000).toFixed(1)}s`
                          : ''}
                        ）
                      </Typography.Text>
                    ),
                    children: (
                      <div style={{ fontSize: 12, color: '#595959' }}>
                        {msg.answer.toolTrace.map((t, i) => (
                          <div key={`${t.name}-${i}`} style={{ marginBottom: 2 }}>
                            {/* 工具名转中文（如 query_business_data → 查询系统数据），未收录的原样回落 */}
                            <Tag>{aiToolNameText(t.name)}</Tag>
                            {/* summary 由后端给中文摘要；取不到时回落到原始工具名（不看不懂的空白） */}
                            {t.summary || t.name}
                            {/* 命中数只对检索类工具有意义；受控查询返回的是行/聚合值，后端不给 hitCount */}
                            {typeof t.hitCount === 'number' ? ` · 命中 ${t.hitCount} 条` : ''}
                            {typeof t.elapsedMs === 'number' ? ` · ${t.elapsedMs}ms` : ''}
                          </div>
                        ))}
                      </div>
                    ),
                  },
                ]}
              />
            ) : null}
          </>
        )}
      </div>
    </div>
  );
}

