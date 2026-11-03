import React from 'react';
import ReactDOM from 'react-dom/client';
import { BrowserRouter } from 'react-router-dom';
import { App as AntdApp, ConfigProvider } from 'antd';
import zhCN from 'antd/locale/zh_CN';
import dayjs from 'dayjs';
import 'dayjs/locale/zh-cn';
import App from './App';
import { AuthProvider } from '@/store/auth';
import { UploadTaskProvider } from '@/store/uploadTask';
import './index.css';

dayjs.locale('zh-cn');

ReactDOM.createRoot(document.getElementById('root')!).render(
  <React.StrictMode>
    <ConfigProvider
      locale={zhCN}
      theme={{
        token: {
          colorPrimary: '#2f5d8a',
          borderRadius: 6,
        },
      }}
    >
      {/* antd <App>：为 App.useApp()（AiChatPanel / useAttachmentPreview 等）提供
          message/notification/modal 上下文。缺了它 useApp 返回的方法是 undefined，
          调 message.info/warning 直接抛 "e.warning is not a function"（2026-11-03 修）。 */}
      <AntdApp>
        <AuthProvider>
          <BrowserRouter>
            {/* 全局上传任务（后台进度与历史记录），与页面/弹窗生命周期解耦 */}
            <UploadTaskProvider>
              <App />
            </UploadTaskProvider>
          </BrowserRouter>
        </AuthProvider>
      </AntdApp>
    </ConfigProvider>
  </React.StrictMode>,
);
