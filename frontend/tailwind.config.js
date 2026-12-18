/**
 * Tailwind 配置（2026-11-06 引入）。
 *
 * 为什么关掉 preflight：本项目大量使用 antd，preflight 的全局 reset（button/input/heading 的
 * 默认样式清零）会把 antd 组件的视觉打乱。所以只取 "工具类"，不取 "基础重置"。
 *
 * 为什么 content 只扫 src：避免把 dist / node_modules 里的字符串算进来，导致产物膨胀。
 */
/** @type {import('tailwindcss').Config} */
export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  corePlugins: {
    preflight: false,
  },
  theme: {
    extend: {
      colors: {
        // 与系统主色（antd #1677ff）保持一致，避免两套蓝
        brand: {
          50: '#eff6ff',
          100: '#dbeafe',
          500: '#1677ff',
          600: '#0958d9',
        },
      },
      boxShadow: {
        bubble: '0 1px 2px rgba(16, 24, 40, 0.06)',
        composer: '0 2px 10px rgba(16, 24, 40, 0.08)',
      },
    },
  },
  plugins: [],
};
