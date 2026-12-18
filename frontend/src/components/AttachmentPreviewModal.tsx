import { useEffect, useRef, useState } from 'react';
import type { CSSProperties } from 'react';
import { Button, Modal, Space, Spin, Tag, Tooltip, Typography, message } from 'antd';
import { DownloadOutlined, FullscreenExitOutlined, FullscreenOutlined } from '@ant-design/icons';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { attachmentUrl } from '@/api/project';
import { fmtFileSize } from '@/utils/format';
import { fileExtTag } from '@/config/tagDict';
import AttachmentAvailabilityTag, {
  LOCAL_ATTACHMENT_UNREADABLE_TIP,
} from '@/components/AttachmentAvailabilityTag';
import { AttachmentItem } from '@/types';

const IMG_EXTS = new Set(['png', 'jpg', 'jpeg', 'gif', 'webp', 'bmp']);
const PDF_EXTS = new Set(['pdf']);
const TEXT_EXTS = new Set(['txt', 'log', 'json', 'xml', 'html']);
const MD_EXTS = new Set(['md']);
const DOCX_EXTS = new Set(['docx']);
const XLSX_EXTS = new Set(['xls', 'xlsx']);
const DOC_EXTS = new Set(['doc']); // 旧版 Word：内容嗅探（实为 docx 才渲染，真·doc 提示下载）
const OFD_EXTS = new Set(['ofd']); // OFD 版式：@sharp9/ofdjs 首页 Canvas 试渲染

/**
 * 超过该大小先提示「预览可能较慢」，让用户选择下载还是继续在线预览。
 * 原因：预览需要把文件完整取到浏览器（pdf/图片也要等），大文件在网络慢时表现为长时间空白。
 */
const LARGE_FILE_WARN_BYTES = 10 * 1024 * 1024;

const DOCX_BASE_CSS = `.pm-office-body{font-family:'Microsoft YaHei','PingFang SC',sans-serif;color:#1f2329;}
.pm-office-body table{border-collapse:collapse;margin:10px 0;width:100%;}
.pm-office-body td,.pm-office-body th{border:1px solid #d0d4da;padding:4px 8px;font-size:13px;}
.pm-office-body p{margin:6px 0;line-height:1.7;}
.pm-office-body img{max-width:100%;}`;

interface Props {
  item: AttachmentItem | null;
  onClose: () => void;
  /**
   * 定位到第 N 页（1 起）。目前只在 PDF 分支生效——浏览器内置 PDF 阅读器认 URL 的 `#page=N`。
   *
   * 为什么加这个参数：AI 问答的出处引用必须能"跳到附件第 N 页"（方案 §3.2 的信任基础），
   * 而引用只拿得到 attachmentId + 文件名 + 页码，没有主系统附件列表里的元数据。
   * 该参数为**纯增量**：不传时所有分支的行为与改动前完全一致。
   * 其它格式（图片/Office/文本）没有页的概念，忽略之。
   */
  pageNo?: number | null;
}

/**
 * 附件在线预览：
 *  - 图片/pdf：内嵌（加载中显示等待态）
 *  - 文本类：txt/log/json/xml/html 原文；md 用 react-markdown 渲染
 *  - docx：docx-preview 解析渲染（懒加载）
 *  - xls/xlsx：SheetJS(xlsx) 解析为表格 HTML（懒加载）
 *  - doc/ppt/pptx/ofd/压缩包等：当前无稳定纯前端方案 → 提示"暂不支持在线预览，请下载后查看"
 * 支持全屏（Esc / 按钮退出）、PDF 定位到指定页（AI 引用来跳转）。
 */
export default function AttachmentPreviewModal({ item, onClose, pageNo }: Props) {
  const [text, setText] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [pdfLoaded, setPdfLoaded] = useState(false);
  const [full, setFull] = useState(false);
  /** 大文件已被用户确认「仍要预览」 */
  const [forcePreview, setForcePreview] = useState(false);
  const officeRef = useRef<HTMLDivElement | null>(null);

  const ext = (item?.fileExt || '').toLowerCase();
  const extTag = fileExtTag(ext);
  /**
   * 该附件在当前存储里读不到（`available === false` 由列表的批量探测标注）。
   *
   * 这时**一个请求都不发**：预览体换成一整块说明，避免用户每点一次就吃一次 404
   * （服务端会回「附件文件缺失」并弹 toast）。`undefined`（未知）按可读处理，行为与改动前一致。
   */
  const unreadable = item?.available === false;

  const authToken = () => localStorage.getItem('pm_token') || '';

  const renderFallback = (msg: string) => {
    if (officeRef.current) {
      officeRef.current.innerHTML =
        `<div style="padding:24px;text-align:center;color:#999">${msg}</div>`;
    }
  };

  // OFD：@sharp9/ofdjs → 渲染首页到 Canvas（多页暂取第 1 页，失败回落下载提示）
  const doOfd = async () => {
    setBusy(true);
    try {
      const resp = await fetch(attachmentUrl(item!.id), {
        headers: { Authorization: `Bearer ${authToken()}` },
      });
      if (!resp.ok) throw new Error('HTTP ' + resp.status);
      const buf = await resp.arrayBuffer();
      const jszipMod: any = await import('jszip');
      (window as any).JSZip = jszipMod.default;
      const ofdMod: any = await import('@sharp9/ofdjs');
      const ofd = await ofdMod.readOfd(new Uint8Array(buf));
      const pageCount = typeof ofdMod.getPageCount === 'function' ? ofdMod.getPageCount(ofd) : 1;
      const dims = await ofdMod.getPageDimensions(ofd, 0);
      const dpi = 96;
      const canvas = document.createElement('canvas');
      canvas.width = Math.max(1, Math.round((dims.width * dpi) / 25.4));
      canvas.height = Math.max(1, Math.round((dims.height * dpi) / 25.4));
      canvas.style.maxWidth = '100%';
      canvas.style.height = 'auto';
      await ofdMod.renderPageToCanvas(ofd, 0, canvas, { dpi });
      const host = officeRef.current;
      if (host) {
        host.innerHTML = '';
        if (pageCount > 1) {
          const tip = document.createElement('div');
          tip.style.cssText = 'font-size:12px;color:#8c8c8c;margin-bottom:6px';
          tip.textContent = `共 ${pageCount} 页，当前预览第 1 页（首页试渲染）`;
          host.appendChild(tip);
        }
        host.appendChild(canvas);
      }
    } catch (e) {
      console.warn('ofd preview failed:', e);
      renderFallback('OFD 预览解析失败（该库为试集成），请下载后用 OFD 阅读器查看。');
    } finally {
      setBusy(false);
    }
  };

  // 旧版 .doc：若实际是 docx(zip 头 PK..) 则用 docx-preview；真·doc 提示下载
  const doDocLegacy = async () => {
    setBusy(true);
    try {
      const resp = await fetch(attachmentUrl(item!.id), {
        headers: { Authorization: `Bearer ${authToken()}` },
      });
      if (!resp.ok) throw new Error('HTTP ' + resp.status);
      const buf = new Uint8Array(await resp.arrayBuffer());
      const isZip = buf.length > 2 && buf[0] === 0x50 && buf[1] === 0x4b;
      if (!isZip) throw new Error('LEGACY_DOC');
      const docx: any = await import('docx-preview');
      await docx.renderAsync(buf, officeRef.current!, null, {
        className: 'pm-docx',
        inWrapper: true,
        ignoreWidth: true,
        ignoreHeight: true,
      });
    } catch (e: any) {
      if (e?.message === 'LEGACY_DOC') {
        renderFallback('旧版 Word(.doc) 暂不支持在线预览，请下载后用本机 Word 打开。');
      } else {
        console.warn('doc preview failed:', e);
        renderFallback('Word 解析失败，请下载后用本机软件打开。');
      }
    } finally {
      setBusy(false);
    }
  };

  // 解析类预览（docx/xlsx/md/text）在附件切换时执行
  useEffect(() => {
    // 换附件时先退出全屏：新附件若沿用上一份的全屏态，用户会看到"一闪"。
    // （setState 是异步的，这里先置 false，渲染时就不会先按全屏算高度。）
    setFull(false);
    setPdfLoaded(false);
    setText(null);
    setForcePreview(false);
    if (!item) return;
    if (unreadable) {
      // 不可读的附件：不发任何取字节的请求（这份文件在当前存储里根本不存在）
      setBusy(false);
      if (officeRef.current) officeRef.current.innerHTML = '';
      return;
    }
    setBusy(true);
    if (officeRef.current) officeRef.current.innerHTML = '';

    const doOffice = async (kind: 'docx' | 'xlsx') => {
      setBusy(true);
      try {
        const resp = await fetch(attachmentUrl(item.id), {
          headers: { Authorization: `Bearer ${authToken()}` },
        });
        if (!resp.ok) throw new Error('HTTP ' + resp.status);
        const buf = await resp.arrayBuffer();
        if (kind === 'docx') {
          const docx = await import('docx-preview');
          await docx.renderAsync(new Uint8Array(buf), officeRef.current!, null, {
            className: 'pm-docx',
            inWrapper: true,
            ignoreWidth: true,
            ignoreHeight: true,
          });
        } else {
          const XLSX = await import('xlsx');
          const wb = XLSX.read(new Uint8Array(buf), { type: 'array' });
          const first = wb.SheetNames[0];
          const html = first
            ? XLSX.utils.sheet_to_html(wb.Sheets[first], { editable: false })
            : '<div style="padding:16px;color:#999">表格无数据</div>';
          if (officeRef.current) officeRef.current.innerHTML = html;
        }
      } catch (e) {
        message.error('预览解析失败：' + (e as Error).message);
        if (officeRef.current) {
          officeRef.current.innerHTML =
            '<div style="padding:24px;color:#999">解析失败，请下载后用本机软件打开。</div>';
        }
      } finally {
        setBusy(false);
      }
    };

    if (TEXT_EXTS.has(ext) || MD_EXTS.has(ext)) {
      setBusy(true);
      fetch(attachmentUrl(item.id, 'inline'), {
        headers: { Authorization: `Bearer ${authToken()}` },
      })
        .then((r) => {
          if (!r.ok) throw new Error('HTTP ' + r.status);
          return r.text();
        })
        .then(setText)
        .catch(() => setText('（读取失败，请下载查看）'))
        .finally(() => setBusy(false));
    } else if (DOCX_EXTS.has(ext)) {
      doOffice('docx');
    } else if (XLSX_EXTS.has(ext)) {
      doOffice('xlsx');
    } else if (OFD_EXTS.has(ext)) {
      doOfd();
    } else if (DOC_EXTS.has(ext)) {
      doDocLegacy();
    }
  }, [item, ext, unreadable]);

  // 全屏时 Esc 退出
  useEffect(() => {
    if (!full) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setFull(false);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [full]);

  const isImage = IMG_EXTS.has(ext);
  const isPdf = PDF_EXTS.has(ext);
  const isOfficeParsed =
    DOCX_EXTS.has(ext) || XLSX_EXTS.has(ext) || DOC_EXTS.has(ext) || OFD_EXTS.has(ext);

  const renderViewer = () => {
    if (!item) return null;
    // 不可读（文件不在当前存储）：不发请求，直接给一整块说明。
    // 放在所有预览分支之前，图片/PDF/Office 的取字节逻辑就都不会被触发。
    if (unreadable) {
      return (
        <div style={{ textAlign: 'center', padding: '48px 24px' }}>
          <Typography.Paragraph style={{ marginBottom: 8 }}>
            {/* 标签与列表里是同一个组件、同一句文案 */}
            <AttachmentAvailabilityTag available={item.available} />
          </Typography.Paragraph>
          <Typography.Paragraph type="secondary" style={{ maxWidth: 620, margin: '0 auto' }}>
            {LOCAL_ATTACHMENT_UNREADABLE_TIP}
          </Typography.Paragraph>
        </div>
      );
    }
    // 高度随全屏切换（由调用处传入），但**视图结构不随全屏变化** —— 见文件末尾的说明：
    // 浏览器内置 PDF 阅读器/图片/Office 预览一旦被卸载重挂就会重新发一次请求。
    const maxH = full ? 'calc(100vh - 140px)' : '65vh';

    // 大文件先让用户选：直接下载，还是继续在线预览。
    // 避免用户对着长时间空白等待，却不知道是文件大还是服务出问题了。
    const sizeBytes = item.fileSize ?? 0;
    const canPreview =
      isImage || isPdf || MD_EXTS.has(ext) || TEXT_EXTS.has(ext) || isOfficeParsed;
    if (canPreview && sizeBytes > LARGE_FILE_WARN_BYTES && !forcePreview) {
      return (
        <div style={{ textAlign: 'center', padding: '48px 24px' }}>
          <Typography.Paragraph>
            该文件较大（<b>{fmtFileSize(sizeBytes)}</b>），在线预览需先完整加载到浏览器，可能较慢。
          </Typography.Paragraph>
          <Typography.Paragraph type="secondary" style={{ fontSize: 12 }}>
            建议直接下载后用本机软件打开；如确需在线查看，可点击「仍要预览」。
          </Typography.Paragraph>
          <Space>
            <Button
              type="primary"
              icon={<DownloadOutlined />}
              href={attachmentUrl(item.id)}
              download={item.fileName}
            >
              下载文件
            </Button>
            <Button onClick={() => setForcePreview(true)}>仍要预览</Button>
          </Space>
        </div>
      );
    }
    const box: CSSProperties = {
      position: 'relative',
      maxHeight: maxH,
      minHeight: 240,
      overflow: 'auto',
    };
    if (isImage) {
      return (
        <div style={{ textAlign: 'center', position: 'relative', minHeight: 240 }}>
          {busy && (
            <div style={{ paddingTop: 80 }}>
              <Spin
                tip={`图片加载中${item.fileSize ? `（${fmtFileSize(item.fileSize)}）` : ''}…`}
              />
            </div>
          )}
          <img
            src={attachmentUrl(item.id, 'inline')}
            alt={item.fileName}
            onLoad={() => setBusy(false)}
            onError={() => setBusy(false)}
            style={{
              display: busy ? 'none' : 'block',
              maxWidth: '100%',
              maxHeight: maxH,
              margin: '0 auto',
              objectFit: 'contain',
            }}
          />
        </div>
      );
    }
    if (isPdf) {
      // `#page=N` 只对浏览器内置 PDF 阅读器有意义；不带页码时 URL 与改动前一致
      const pdfSrc =
        attachmentUrl(item.id, 'inline') + (pageNo && pageNo > 0 ? `#page=${pageNo}` : '');
      return (
        <div style={box}>
          {!pdfLoaded && (
            <div style={{ textAlign: 'center', padding: 80 }}>
              <Spin
                tip={`PDF 加载中${item.fileSize ? `（${fmtFileSize(item.fileSize)}）` : ''}…大文件可能需要等待`}
              />
            </div>
          )}
          <iframe
            // key 带上页码：同一附件切换页码时（AI 引用不同页）强制 iframe 重新加载，
            // 否则浏览器会沿用已有文档、忽略新的 hash
            key={`${item.id}-${pageNo || 0}`}
            src={pdfSrc}
            title={item.fileName}
            onLoad={() => setPdfLoaded(true)}
            onError={() => setPdfLoaded(true)}
            style={{
              width: '100%',
              height: maxH,
              border: 'none',
              display: pdfLoaded ? 'block' : 'none',
            }}
          />
        </div>
      );
    }
    if (MD_EXTS.has(ext)) {
      return busy ? (
        <div style={{ textAlign: 'center', padding: 80 }}>
          <Spin />
        </div>
      ) : (
        <div
          className="pm-md-body"
          style={{ background: '#fafafa', padding: '12px 18px', maxHeight: maxH, overflow: 'auto' }}
        >
          <div className="md-body"><ReactMarkdown remarkPlugins={[remarkGfm]}>{text || ''}</ReactMarkdown></div>
        </div>
      );
    }
    if (TEXT_EXTS.has(ext)) {
      return busy ? (
        <div style={{ textAlign: 'center', padding: 80 }}>
          <Spin />
        </div>
      ) : (
        <pre
          style={{
            textAlign: 'left',
            whiteSpace: 'pre-wrap',
            wordBreak: 'break-all',
            background: '#fafafa',
            padding: 12,
            borderRadius: 6,
            maxHeight: maxH,
            overflow: 'auto',
            margin: 0,
          }}
        >
          {text}
        </pre>
      );
    }
    if (isOfficeParsed) {
      return (
        <div style={box}>
          {busy && (
            <div style={{ textAlign: 'center', padding: 80 }}>
              <Spin
                tip={`${
                  DOCX_EXTS.has(ext) || DOC_EXTS.has(ext)
                    ? 'Word 解析中'
                    : OFD_EXTS.has(ext)
                      ? 'OFD 解析中'
                      : 'Excel 解析中'
                }${item.fileSize ? `（${fmtFileSize(item.fileSize)}）` : ''}…大文件可能需要等待`}
              />
            </div>
          )}
          <style>{DOCX_BASE_CSS}</style>
          <div
            ref={officeRef}
            className="pm-office-body"
            style={{ opacity: busy ? 0 : 1, minHeight: 240 }}
          />
        </div>
      );
    }
    // ppt/pptx 等 —— 无稳定纯前端预览方案，明确提示下载
    return (
      <div style={{ textAlign: 'center', padding: 48 }}>
        <Typography.Paragraph type="secondary">
          当前文件类型暂不支持在线预览，请下载后查看。
        </Typography.Paragraph>
        <Button type="primary" icon={<DownloadOutlined />} href={attachmentUrl(item.id)} download={item.fileName}>
          下载文件
        </Button>
      </div>
    );
  };

  if (!item) return null;

  const headerTitle = (
    <Space size={8}>
      <Tag color={extTag.color} style={{ marginInlineEnd: 0 }}>
        {extTag.text}
      </Tag>
      <span>{item.fileName}</span>
      <Typography.Text type="secondary" style={{ fontWeight: 400, fontSize: 12 }}>
        {fmtFileSize(item.fileSize)}
      </Typography.Text>
      <AttachmentAvailabilityTag available={item.available} />
    </Space>
  );

  const fullHeader = (
    <Space size={10}>
      <Tag color={extTag.color} style={{ marginInlineEnd: 0 }}>
        {extTag.text}
      </Tag>
      <b style={{ fontSize: 15 }}>{item.fileName}</b>
      <Typography.Text type="secondary">{fmtFileSize(item.fileSize)}</Typography.Text>
      <AttachmentAvailabilityTag available={item.available} />
    </Space>
  );

  /**
   * 下载按钮：不可读时**不发请求**（`<a href>` 一点就是一次注定 404 的下载），
   * 改成提示同一句话；可读时与改动前完全一致。
   */
  const downloadButton = unreadable ? (
    <Tooltip title={LOCAL_ATTACHMENT_UNREADABLE_TIP}>
      <Button
        type="primary"
        icon={<DownloadOutlined />}
        onClick={() => message.warning(LOCAL_ATTACHMENT_UNREADABLE_TIP)}
      >
        下载
      </Button>
    </Tooltip>
  ) : (
    <Button type="primary" icon={<DownloadOutlined />} href={attachmentUrl(item.id)} download={item.fileName}>
      下载
    </Button>
  );

  const footer = (
    <Space>
      {downloadButton}
      {/* 全屏/退出全屏只切 `full` 这一个 state，预览元素本身保持挂载（不重新下载） */}
      {full ? (
        <Button icon={<FullscreenExitOutlined />} onClick={() => setFull(false)}>
          退出全屏 (Esc)
        </Button>
      ) : (
        <Button icon={<FullscreenOutlined />} onClick={() => setFull(true)}>
          全屏查看
        </Button>
      )}
    </Space>
  );

  /**
   * 预览体的挂载策略（本次改动的核心）：
   *
   * `previewHost` 在"弹窗态"与"全屏态"下是**同一棵 React 子树、同一位置、判断分支不变**，
   * 只有外层容器的 style 在变。因此：
   *  - `iframe`（PDF）/ `img`（图片）/ `officeRef`（docx、xlsx、ofd）的 DOM 元素都是**同一个节点**，
   *    React 不会卸载重建，浏览器也就不会重新发起一次附件下载；
   *  - 需要重新取数据的只有两种情况，且都由**元素自身**决定：
   *    1) 切换附件（`item` 变了）→ key 变的 `iframe` 重载、`img` 的 src 变；
   *    2) 同一附件换引用页码（`pageNo` 变了）→ `iframe` 的 key 带上页码，仍然会重载（这个语义必须保留，
   *       否则浏览器会沿用已有文档、忽略新的 `#page=N`）。
   * 换句话说：全屏/退出全屏/其它 state 变化都不会触发重新下载。
   */
  const previewHost = <div style={{ margin: full ? 12 : 0 }}>{renderViewer()}</div>;

  return (
    <>
      <Modal
        title={headerTitle}
        open
        onCancel={onClose}
        width={900}
        footer={footer}
        // 明确抬到 antd Drawer(1000) 之上：AI 悬浮问答窗里点引用会在这个 Drawer 内部再弹预览，
        // 不给数值就依赖挂载顺序，偶发会出现"预览被抽屉盖住"的情况。
        zIndex={1300}
      >
        {previewHost}
      </Modal>
      {/* 全屏：同一个预览体用一个覆盖层"罩住"，而不是换一条渲染分支 */}
      {full ? (
        <div
          style={{
            position: 'fixed',
            inset: 0,
            zIndex: 3000,
            background: '#fafafa',
            display: 'flex',
            flexDirection: 'column',
          }}
        >
          <div
            style={{
              height: 52,
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'space-between',
              padding: '0 16px',
              background: '#fff',
              borderBottom: '1px solid #f0f0f0',
              gap: 12,
              flexShrink: 0,
            }}
          >
            {fullHeader}
            <Space>
              {/* 与弹窗态共用同一个按钮：不可读时同样不发请求 */}
              {downloadButton}
              <Button icon={<FullscreenExitOutlined />} onClick={() => setFull(false)}>
                退出全屏 (Esc)
              </Button>
            </Space>
          </div>
        </div>
      ) : null}
    </>
  );
}
