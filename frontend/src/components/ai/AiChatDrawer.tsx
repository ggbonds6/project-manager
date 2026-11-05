/**
 * 全局 AI 助手入口（悬浮按钮 → 跳转 `/ai`）
 * ----------------------------------------------------------------
 * 2026-11-05 改版（用户反馈「不应该用抽屉」）。原来点图标开**右侧抽屉**，三个问题：
 *  ① 抽屉把对话压在页面上，会话列表还得再开一层抽屉，与主流 agent 工具
 *     （左栏会话 + 右栏对话）差得远；
 *  ② 同一套对话在「抽屉」和「/ai」两处各有一层外壳，行为容易漂移；
 *  ③ 从**子项目**详情进来时范围只显示 id（子项目不在项目列表里）。
 *
 * 现在：点图标直接进 `/ai`（左栏会话 + 右栏对话的工作台），并把当前项目用
 * `?projectId=` 带过去，到那边自动选中。**对话实现仍只有一份**（`AiChatPanel`）。
 *
 * 图标：内联 SVG（自绘机器人）而不是字体图标——不引外部资源、不受图标库版本影响；
 * 渐变底 + 白色机器人比通用线条图标更容易一眼认出是「AI 助手」。
 */
import { Tooltip } from 'antd';
import { useLocation, useNavigate } from 'react-router-dom';
import { useAiScope } from '@/components/ai/AiScopePicker';
import { Role } from '@/types';

/** 是否可使用 AI 与知识库（菜单、悬浮入口共用一处判定） */
export function canUseAi(role?: Role | null): boolean {
  return role === 'ADMIN' || role === 'MANAGER';
}

export default function AiChatEntry() {
  const navigate = useNavigate();
  const location = useLocation();
  const scope = useAiScope();
  /** 优先用面板里选过的范围，其次用页面上下文（子项目详情页就是后者） */
  const target = scope.projectId ?? scope.pageProjectId;

  const open = () => {
    // 已经在 /ai 就不重复跳（否则会把正在进行的对话重置）
    if (location.pathname.startsWith('/ai')) return;
    navigate(target ? `/ai?projectId=${target}` : '/ai');
  };

  return (
    <Tooltip title="AI 助手（基于知识库附件原文回答）" placement="left">
      <button
        type="button"
        aria-label="AI 助手"
        onClick={open}
        style={{
          position: 'fixed',
          right: 24,
          bottom: 24,
          width: 56,
          height: 56,
          borderRadius: '50%',
          border: 'none',
          cursor: 'pointer',
          background: 'linear-gradient(135deg,#1d4ed8 0%,#2563eb 45%,#7c3aed 100%)',
          color: '#fff',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          boxShadow: '0 8px 20px rgba(37,99,235,.38), 0 2px 6px rgba(0,0,0,.12)',
          transition: 'transform .18s ease, box-shadow .18s ease',
          // 低于 antd Modal/Drawer(1000+) 与消息提示(2000+)，避免盖住预览弹窗
          zIndex: 900,
        }}
        onMouseEnter={(e) => {
          e.currentTarget.style.transform = 'translateY(-2px) scale(1.04)';
          e.currentTarget.style.boxShadow =
            '0 12px 26px rgba(37,99,235,.46), 0 3px 8px rgba(0,0,0,.14)';
        }}
        onMouseLeave={(e) => {
          e.currentTarget.style.transform = 'none';
          e.currentTarget.style.boxShadow =
            '0 8px 20px rgba(37,99,235,.38), 0 2px 6px rgba(0,0,0,.12)';
        }}
      >
        <svg width="30" height="30" viewBox="0 0 24 24" fill="none" aria-hidden="true">
          <path d="M12 3.1v2.1" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" />
          <circle cx="12" cy="2.5" r="1.35" fill="currentColor" />
          <rect x="3.7" y="5.6" width="16.6" height="12.6" rx="4.3" stroke="currentColor" strokeWidth="1.7" />
          <circle cx="9" cy="11.6" r="1.55" fill="currentColor" />
          <circle cx="15" cy="11.6" r="1.55" fill="currentColor" />
          <path
            d="M9.3 14.9c.85.75 1.85 1.12 2.7 1.12s1.85-.37 2.7-1.12"
            stroke="currentColor"
            strokeWidth="1.5"
            strokeLinecap="round"
          />
          <path d="M3.7 11.6H2.2M21.8 11.6h-1.5" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" />
        </svg>
      </button>
    </Tooltip>
  );
}
