import { useCallback, useEffect, useMemo, useState } from 'react';
import { Alert, App, Button, Drawer, Empty, Input, Space, Spin, Tag, Typography } from 'antd';
import { CheckOutlined, CloseOutlined, FileTextOutlined, ReloadOutlined } from '@ant-design/icons';
import { aiApi } from '@/api/ai';
import type { AiDraftItem } from '@/types/ai';
import { fmtDateTime } from '@/utils/format';

/**
 * AI 草稿抽屉（V24）：起草 → Diff → 人工确认 → 落库。
 *
 * <h2>为什么是"抽屉 + Diff 卡片"而不是直接写库</h2>
 * 审计场景里最怕"AI 悄悄改了金额"。草稿把「改什么、改成什么、凭什么」摊开给人看，
 * 确认按钮才真正有意义；没有 diff 的确认框等于闭眼签字。
 *
 * <h2>交互取向（对齐主流 Agent 产品）</h2>
 * 左侧列表给"有哪些待办"，右侧详情给"这一条到底要改什么"；
 * 确认是**不可逆写操作**，所以额外一次弹窗确认，并鼓励先看依据。
 */

const ACTION_LABELS: Record<string, string> = {
  'payment.create': '新增付款记录',
  'payment.update': '修改付款记录',
  'phase.update': '推进阶段',
  'contract.create': '新建合同',
  'contract.update': '修改合同',
  'division.update': '更新分工',
  'project.update': '修改项目信息',
};

const STATUS_META: Record<string, { color: string; text: string }> = {
  DRAFT: { color: 'gold', text: '待确认' },
  CONFIRMED: { color: 'green', text: '已确认' },
  REJECTED: { color: 'default', text: '已拒绝' },
  EXPIRED: { color: 'default', text: '已过期' },
};

interface Props {
  open: boolean;
  projectId?: number | string | null;
  onClose: () => void;
  /** 数量变化（外部徽标用） */
  onChanged?: () => void;
}

export default function AiDraftDrawer({ open, projectId, onClose, onChanged }: Props) {
  const { message, modal } = App.useApp();
  const [rows, setRows] = useState<AiDraftItem[]>([]);
  const [loading, setLoading] = useState(false);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [rejectReason, setRejectReason] = useState('');

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const list = await aiApi.draftList(projectId, 'DRAFT');
      setRows(list);
      setSelectedId((prev) => (prev && list.some((r) => r.draftId === prev) ? prev : list[0]?.draftId ?? null));
    } catch {
      // 抽屉加载失败不该打断对话：空列表 + 可刷新
      setRows([]);
    } finally {
      setLoading(false);
    }
  }, [projectId]);

  useEffect(() => {
    if (open) {
      void load();
    }
  }, [open, load]);

  const selected = useMemo(
    () => rows.find((r) => r.draftId === selectedId) ?? null,
    [rows, selectedId],
  );

  const confirm = async (d: AiDraftItem) => {
    const ok = await new Promise<boolean>((resolve) => {
      modal.confirm({
        title: '确认写入正式数据？',
        content: `将执行「${ACTION_LABELS[d.action] ?? d.action}」，写入后需到对应页签修改。`,
        okText: '确认写入',
        cancelText: '再看看',
        onOk: () => resolve(true),
        onCancel: () => resolve(false),
      });
    });
    if (!ok) {
      return;
    }
    setBusy(true);
    try {
      const r = await aiApi.draftConfirm(d.draftId);
      message.success(r.resultId ? `已写入，业务 id ${r.resultId}` : '已写入');
      await load();
      onChanged?.();
    } catch (e) {
      message.error(e instanceof Error ? e.message : '确认失败');
    } finally {
      setBusy(false);
    }
  };

  const reject = async (d: AiDraftItem) => {
    setBusy(true);
    try {
      await aiApi.draftReject(d.draftId, rejectReason.trim() || undefined);
      message.success('已拒绝该草稿');
      setRejectReason('');
      await load();
      onChanged?.();
    } catch (e) {
      message.error(e instanceof Error ? e.message : '拒绝失败');
    } finally {
      setBusy(false);
    }
  };

  return (
    <Drawer
      title={
        <Space size={8}>
          <FileTextOutlined />
          <span>AI 待确认草稿</span>
          <Tag color="gold">{rows.length}</Tag>
        </Space>
      }
      width={760}
      open={open}
      onClose={onClose}
      extra={<Button size="small" icon={<ReloadOutlined />} onClick={() => void load()} loading={loading} />}
      styles={{ body: { padding: 0 } }}
    >
      <div className="flex h-full">
        {/* 左：待办列表 */}
        <div className="w-[260px] shrink-0 overflow-auto border-r border-slate-200 bg-slate-50 p-2">
          {loading ? (
            <div className="p-6 text-center">
              <Spin size="small" />
            </div>
          ) : rows.length === 0 ? (
            <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="没有待确认草稿" style={{ marginTop: 40 }} />
          ) : (
            rows.map((r) => {
              const active = r.draftId === selectedId;
              return (
                <div
                  key={r.draftId}
                  onClick={() => setSelectedId(r.draftId)}
                  className={`mb-1 cursor-pointer rounded-lg px-3 py-2 transition-colors ${
                    active ? 'bg-white shadow-sm ring-1 ring-slate-200' : 'hover:bg-slate-200/60'
                  }`}
                >
                  <div className="text-[13px] font-medium text-slate-900">
                    {ACTION_LABELS[r.action] ?? r.action}
                  </div>
                  <div className="mt-0.5 truncate text-[12px] text-slate-500">
                    {(r.fields || []).slice(0, 2).map((f) => `${f.label} ${f.after}`).join(' · ') || '—'}
                  </div>
                  <div className="text-[11px] text-slate-400">{fmtDateTime(r.createTime)}</div>
                </div>
              );
            })
          )}
        </div>

        {/* 右：Diff 详情 */}
        <div className="min-w-0 flex-1 overflow-auto p-4">
          {!selected ? (
            <Empty description="选择左侧一条草稿查看变更" />
          ) : (
            <>
              <Space size={8} style={{ marginBottom: 10 }}>
                <Typography.Text strong>{ACTION_LABELS[selected.action] ?? selected.action}</Typography.Text>
                <Tag color={STATUS_META[selected.status]?.color ?? 'default'}>
                  {STATUS_META[selected.status]?.text ?? selected.status}
                </Tag>
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  {fmtDateTime(selected.createTime)}
                </Typography.Text>
              </Space>

              <Alert
                type="info"
                showIcon
                style={{ marginBottom: 10 }}
                message="AI 只负责起草，确认后才写入正式数据"
                description="请先核对字段与依据；金额、日期写错需要到对应页签再改一次。"
              />

              {/* 字段 diff：新增=绿色标记，修改=前后对照 */}
              <div className="overflow-hidden rounded-lg border border-slate-200">
                <table className="w-full text-[13px]">
                  <thead className="bg-slate-50 text-slate-500">
                    <tr>
                      <th className="px-3 py-2 text-left font-medium">字段</th>
                      <th className="px-3 py-2 text-left font-medium">变更前</th>
                      <th className="px-3 py-2 text-left font-medium">变更后</th>
                    </tr>
                  </thead>
                  <tbody>
                    {(selected.fields || []).map((f) => (
                      <tr key={f.key} className="border-t border-slate-100">
                        <td className="px-3 py-2 text-slate-500">{f.label}</td>
                        <td className="px-3 py-2 text-slate-400">{f.before || '—'}</td>
                        <td className="px-3 py-2 font-medium text-slate-900">{f.after || '—'}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>

              {selected.evidence && Object.keys(selected.evidence).length > 0 ? (
                <div className="mt-3 rounded-lg bg-slate-50 p-3 text-[12px] leading-6 text-slate-600">
                  <div className="mb-1 font-medium text-slate-700">依据</div>
                  {Object.entries(selected.evidence).map(([k, v]) => (
                    <div key={k}>
                      {k}：{String(v)}
                    </div>
                  ))}
                </div>
              ) : null}

              <div className="mt-4 flex items-center gap-2">
                <Button
                  type="primary"
                  icon={<CheckOutlined />}
                  loading={busy}
                  onClick={() => void confirm(selected)}
                >
                  确认写入
                </Button>
                <Input
                  size="small"
                  placeholder="拒绝原因（可选）"
                  value={rejectReason}
                  onChange={(e) => setRejectReason(e.target.value)}
                  style={{ maxWidth: 260 }}
                />
                <Button danger icon={<CloseOutlined />} loading={busy} onClick={() => void reject(selected)}>
                  拒绝
                </Button>
              </div>
            </>
          )}
        </div>
      </div>
    </Drawer>
  );
}
