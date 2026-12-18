import { useState } from 'react';
import { Button, Modal, Select, Space, Typography, Upload, message } from 'antd';
import { UploadOutlined } from '@ant-design/icons';
import { useUploadTasks } from '@/store/uploadTask';
import { useDict } from '@/hooks/useOptions';
import { attachmentApi } from '@/api/project';
import { fmtDateTime, fmtFileSize } from '@/utils/format';

interface Props {
  open: boolean;
  projectId: number | string;
  /** 默认归属（阶段/项目/付款记录） */
  bizType: string;
  bizId: number;
  scopeLabel?: string;
  /** 固定附件类别：设置后不再让用户选择文档类别（如付款凭证上传） */
  fixedAttachType?: string;
  onCancel: () => void;
  onDone: () => void;
}

/** 单文件上限（与后端 spring.servlet.multipart.max-file-size 保持一致） */
const MAX_UPLOAD_BYTES = 500 * 1024 * 1024;
const MAX_UPLOAD_TEXT = '500MB';

/**
 * 入口网关上限（2026-11-06 实测）：经 `app.lhim.com` 访问时，外层网关对单个请求体限制约 100MB
 * （100MB 通过 / 110MB 返回 413），而直连 `http://10.254.208.86:8180` 可以到后端上限 500MB。
 *
 * 为什么要在前端按入口分辨：超限时网关直接 413，请求**根本到不了后端**（任务表与日志都没有痕迹），
 * 用户只会看到"上传失败"，白等一轮上传。提前拦住并告诉他换直连地址，比事后排查便宜得多。
 */
const GATEWAY_MAX_BYTES = 100 * 1024 * 1024;
const VIA_GATEWAY =
  typeof window !== 'undefined' && /(^|\.)lhim\.com$/i.test(window.location.hostname);

/**
 * 上传附件：**只负责选文件与文档类别**。
 *
 * 选定后立即交给后台（{@link useUploadTasks}），本窗口随即关闭——
 * 用户不需要一直开着窗口等上传完成；进度与历史记录统一在「上传记录」入口查看。
 */
/**
 * 浏览器端算文件 SHA-1（十六进制）。
 *
 * <p>为什么用 SHA-1 而不是 SHA-256：服务端指纹列（V25）存的是 SHA-1（流式计算，与 AI 侧
 * `content_hash` 口径一致）；两边必须同算法才能比对。这里只用于"是否同一份文件"的判定，
 * 不承担安全职责。大文件会短暂占用同等内存，100MB 量级可接受。
 */
async function sha1HexOf(file: File): Promise<string | null> {
  try {
    const buf = await file.arrayBuffer();
    const digest = await crypto.subtle.digest('SHA-1', buf);
    return Array.from(new Uint8Array(digest))
      .map((b) => b.toString(16).padStart(2, '0'))
      .join('');
  } catch {
    // 非安全上下文（http 且非 localhost）没有 crypto.subtle：直接放弃预检，走正常上传
    return null;
  }
}

export default function AttachmentUploadModal({
  open,
  projectId,
  bizType,
  bizId,
  scopeLabel,
  fixedAttachType,
  onCancel,
  onDone,
}: Props) {
  const { options: attachTypes } = useDict('ATTACH_TYPE');
  const [attachType, setAttachType] = useState<string | undefined>(fixedAttachType);
  const { startUpload } = useUploadTasks();

  const doUpload = async (file: File) => {
    // 前端先拦一道，避免大文件白传一趟才被拒绝。
    // 注意两个上限不同：入口网关 ~100MB，后端 500MB（直连时才用得上）。
    const limit = VIA_GATEWAY ? GATEWAY_MAX_BYTES : MAX_UPLOAD_BYTES;
    if (file.size > limit) {
      message.error(
        VIA_GATEWAY
          ? `文件过大（${fmtFileSize(file.size)}）：当前入口网关单文件上限约 100MB。`
            + '请改用内网直连地址 http://10.254.208.86:8180 上传，或压缩/拆分后重试'
          : `文件过大（${fmtFileSize(file.size)}），单文件上限 ${MAX_UPLOAD_TEXT}，请压缩或拆分后重试`,
      );
      return;
    }
    // 上传前查重（V25）：先算指纹问一句，命中就不必把整个文件传上来
    let forceNew = false;
    const sha1 = await sha1HexOf(file);
    if (sha1) {
      try {
        const hit = await attachmentApi.checkDuplicate(projectId, sha1);
        if (hit) {
          const reuse = await new Promise<boolean>((resolve) => {
            Modal.confirm({
              title: '该项目已存在同一份文件',
              content: `「${hit.fileName}」已于 ${hit.uploadTime ? fmtDateTime(hit.uploadTime) : '此前'} 上传。`
                + '选择「复用已有」不会新建附件、也不会重复解析；选择「仍然上传」会再存一份。',
              okText: '复用已有',
              cancelText: '仍然上传',
              onOk: () => resolve(true),
              onCancel: () => resolve(false),
            });
          });
          if (reuse) {
            message.success(`已复用已有附件「${hit.fileName}」，无需重复上传`);
            onDone();
            onCancel();
            return;
          }
          forceNew = true;
        }
      } catch {
        // 预检失败不影响正常上传（宁可多传一次，也不要因为查重接口故障传不了文件）
      }
    }

    // 不 await：交给后台跑，弹窗立刻关闭；失败由请求层统一提示
    void startUpload({
      projectId,
      bizType,
      bizId,
      attachType: fixedAttachType ?? attachType,
      file,
      dedupe: forceNew ? 'new' : 'reuse',
    })
      .then((t) => {
        if (t.reused) {
          message.success('该文件已存在，已复用，无需重复上传');
          onDone();
        }
      })
      .catch(() => {
        /* 拦截器已提示 */
      });
    message.success('已开始后台上传，可在「上传记录」中查看进度');
    onDone();
    onCancel();
  };

  const beforeUpload = (file: File) => {
    doUpload(file);
    return false;
  };

  return (
    <Modal
      title={`上传附件${scopeLabel ? `（${scopeLabel}）` : ''}`}
      open={open}
      onCancel={onCancel}
      footer={null}
      destroyOnClose
      width={480}
    >
      <Space direction="vertical" style={{ width: '100%' }}>
        {!fixedAttachType && (
          <div>
            <Typography.Text type="secondary">文档类别：</Typography.Text>
            <Select
              style={{ width: 260 }}
              allowClear
              placeholder="选择文档类别"
              value={attachType}
              onChange={setAttachType}
              options={attachTypes.map((d) => ({ value: d.code, label: d.name }))}
            />
          </div>
        )}
        <Upload
          accept=".pdf,.doc,.docx,.xls,.xlsx,.ppt,.pptx,.txt,.csv,.png,.jpg,.jpeg,.gif,.webp,.zip,.rar,.7z"
          beforeUpload={beforeUpload}
          showUploadList={false}
        >
          <Button type="primary" icon={<UploadOutlined />}>
            选择文件并上传
          </Button>
        </Upload>
        {fixedAttachType && (
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            将按“{attachTypes.find((d) => d.code === fixedAttachType)?.name || fixedAttachType}”类别上传
          </Typography.Text>
        )}
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          支持 pdf/word/excel/图片/压缩包，单文件 ≤ {MAX_UPLOAD_TEXT}。
          <br />
          选择后立即开始上传，<b>本窗口可直接关闭</b>——进度请到「上传记录」查看。
        </Typography.Text>
      </Space>
    </Modal>
  );
}
