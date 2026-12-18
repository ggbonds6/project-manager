/**
 * 会话左栏（code-1.45）：项目分组 → 线程列表
 * ----------------------------------------------------------------
 * 为什么是左栏而不是抽屉：会话切换是高频动作，藏在抽屉里每次都要「打开 → 选中 → 关闭」三步，
 * 而且抽屉盖住对话，切之前看不到自己要进哪个上下文（用户 2026-11-05 的原话：
 * 「为什么要有抽屉，参照市面上常见的 agent 工具设计不行吗，左边是项目+子问答，右边是对话框」）。
 *
 * 数据只有一个来源：`GET /api/ai/conversations`（V20 起够用，V21 只补了 `projectName`）。
 * 分组在前端做——组数很少，不值得为"分组"再加一个后端接口。
 */
import { useCallback, useEffect, useMemo, useState } from 'react';
import { App, Button, Empty, Popconfirm, Tooltip } from 'antd';
import { DeleteOutlined, MenuFoldOutlined, MenuUnfoldOutlined, PlusOutlined, ReloadOutlined } from '@ant-design/icons';
import { aiApi } from '@/api/ai';
import { AiConversationItem } from '@/types/ai';
import { fmtDateTime } from '@/utils/format';

interface Props {
  /** 当前提问范围（项目）：限定时只列该项目的会话 */
  projectId: number | null;
  /** 当前打开的会话（高亮） */
  activeId: string | null;
  onSelect: (conversationId: string) => void;
  /** 新建对话：清空面板并进入新会话 */
  onNew: () => void;
  /** 外部触发刷新（例如刚完成一轮问答） */
  refreshKey?: number;
  /** 整栏折叠（留给对话区更多宽度；主流 agent 面板都有这个） */
  collapsed?: boolean;
  onToggleCollapse?: () => void;
}

/** 分组标题：项目已删除时不能显示"未知项目"（那是伪造事实），如实说明归属已失效 */
function groupNameOf(row: AiConversationItem): string {
  if (row.projectName) return row.projectName;
  return row.projectId ? '未归属项目（原项目已删除）' : '未限定范围';
}

export default function AiConversationSidebar({
  projectId,
  activeId,
  onSelect,
  onNew,
  refreshKey,
  collapsed = false,
  onToggleCollapse,
}: Props) {
  const { message } = App.useApp();
  const [rows, setRows] = useState<AiConversationItem[]>([]);
  const [loading, setLoading] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      setRows(await aiApi.conversations({ projectId, size: 100 }));
    } catch {
      // 左栏加载失败不该打断正在进行的对话：降级为空列表，顶部刷新按钮可重试
      setRows([]);
    } finally {
      setLoading(false);
    }
  }, [projectId]);

  useEffect(() => {
    void load();
  }, [load, refreshKey]);

  /** 折叠的分组名（默认全展开）：项目多时用户会想把不关心的收起来 */
  const [collapsedGroups, setCollapsedGroups] = useState<Record<string, boolean>>({});
  const toggleGroup = (name: string) =>
    setCollapsedGroups((prev) => ({ ...prev, [name]: !prev[name] }));

  const groups = useMemo(() => {
    const map = new Map<string, AiConversationItem[]>();
    for (const row of rows) {
      const key = groupNameOf(row);
      const list = map.get(key);
      if (list) list.push(row);
      else map.set(key, [row]);
    }
    return [...map.entries()];
  }, [rows]);

  const remove = async (item: AiConversationItem) => {
    await aiApi.deleteConversation(item.conversationId);
    void message.success('会话已删除（问答留痕保留在「问答留痕」页）');
    if (activeId === item.conversationId) onNew();
    await load();
  };

  // 折叠态：只留一条 48px 的窄轨（展开 / 新建），不占对话宽度
  if (collapsed) {
    return (
      <aside
        style={{
          width: 48,
          flex: '0 0 48px',
          borderRight: '1px solid #f0f0f0',
          background: '#fafafa',
          display: 'flex',
          flexDirection: 'column',
          alignItems: 'center',
          gap: 8,
          paddingTop: 10,
          height: '100%',
        }}
      >
        <Tooltip title="展开会话列表" placement="right">
          <Button type="text" icon={<MenuUnfoldOutlined />} onClick={onToggleCollapse} />
        </Tooltip>
        <Tooltip title="新建对话" placement="right">
          <Button type="text" icon={<PlusOutlined />} onClick={onNew} />
        </Tooltip>
      </aside>
    );
  }

  return (
    <aside className="flex h-full min-h-0 w-[264px] shrink-0 flex-col border-r border-slate-200 bg-slate-50">

      <div style={{ padding: 10, borderBottom: '1px solid #f0f0f0', display: 'flex', gap: 6 }}>
        <Button type="primary" icon={<PlusOutlined />} block onClick={onNew}>
          新建对话
        </Button>
        <Tooltip title="刷新会话列表">
          <Button icon={<ReloadOutlined />} onClick={() => void load()} loading={loading} />
        </Tooltip>
        <Tooltip title="收起会话列表">
          <Button icon={<MenuFoldOutlined />} onClick={onToggleCollapse} />
        </Tooltip>
      </div>

      <div style={{ flex: 1, overflow: 'auto', padding: '4px 0 12px' }}>
        {!loading && rows.length === 0 ? (
          <Empty
            image={Empty.PRESENTED_IMAGE_SIMPLE}
            description="还没有会话"
            style={{ marginTop: 32 }}
          />
        ) : null}

        {groups.map(([name, items]) => (
          <div key={name}>
            <div
              onClick={() => toggleGroup(name)}
              className="cursor-pointer select-none truncate px-4 pb-1 pt-2.5 text-[12px] text-slate-500 hover:text-slate-700"
              title={name}
            >
              <span style={{ marginRight: 4 }}>{collapsedGroups[name] ? '▸' : '▾'}</span>
              {name}
              <span style={{ marginLeft: 4, color: '#bfbfbf' }}>({items.length})</span>
            </div>
            {(collapsedGroups[name] ? [] : items).map((item) => {
              const active = item.conversationId === activeId;
              return (
                <div
                  key={item.conversationId}
                  onClick={() => onSelect(item.conversationId)}
                  className={`mx-2 mb-0.5 flex cursor-pointer items-start gap-2 rounded-lg px-2.5 py-1.5 transition-colors ${
                    active ? 'bg-white text-brand-600 shadow-sm ring-1 ring-slate-200' : 'hover:bg-slate-200/60'
                  }`}
                >
                  <div style={{ flex: 1, minWidth: 0 }}>
                    <div
                      style={{
                        fontSize: 13,
                        lineHeight: '18px',
                        overflow: 'hidden',
                        textOverflow: 'ellipsis',
                        whiteSpace: 'nowrap',
                        color: active ? '#0958d9' : undefined,
                      }}
                      title={item.question ?? ''}
                    >
                      {item.question || '（无标题）'}
                    </div>
                    <div style={{ fontSize: 11, color: '#8c8c8c' }}>
                      {item.turns} 轮 · {fmtDateTime(item.lastTime)}
                    </div>
                  </div>
                  {/* 阻止冒泡，否则点删除会先触发"切换会话" */}
                  <span onClick={(e) => e.stopPropagation()}>
                    <Popconfirm
                      title="删除这个会话？"
                      description="问答留痕会保留在「问答留痕」页，只是不再出现在会话列表"
                      okText="删除"
                      cancelText="取消"
                      onConfirm={() => void remove(item)}
                    >
                      <Button type="text" size="small" icon={<DeleteOutlined />} />
                    </Popconfirm>
                  </span>
                </div>
              );
            })}
          </div>
        ))}
      </div>
    </aside>
  );
}
