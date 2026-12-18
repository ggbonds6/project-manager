#!/usr/bin/env node
/**
 * ============================================================
 * AI 附件解析「全流程」真机回归（Node 18+，**不新增任何 npm 依赖**）
 *
 * 与 `pipeline-demo.mjs` 的分工：
 *   - `pipeline-demo.mjs` 扮演 **AI 服务**，只把阶段/产物**写进**主系统（验证写入契约）；
 *   - 本脚本扮演**用户**，从真实上传开始，一路验到「问得出来、引得到原文」——
 *     中间的五阶段、向量入库、检索、引用全部由**真实 AI 服务**完成，脚本不伪造任何一步。
 *
 * 覆盖的链路（每一步都断言，不通过就退出码 1）：
 *   ① 上传附件（真实 `POST /api/attachments/upload`，后台异步落盘 → SUCCESS）
 *   ② AI 解析任务（`GET /api/ai/attachments/status` 轮询到 DONE，失败即报错原因）
 *   ③ 五阶段（`GET /api/ai/tasks/{id}/pipeline`：PARSE/CLEAN/CHUNK/EMBED/INDEX 均终态）
 *   ④ 切片产物（`/pipeline/artifacts/chunk_manifest` 有 chunk_key，非空）
 *   ⑤ 文档库可查（`GET /api/ai/documents?projectId=` 能看到该 docId）
 *   ⑥ 问答可答（`POST /api/ai/chat`：答案非空、含引用、引用回指**本附件**且页号 ≥ 1）
 *   ⑦ 作用域隔离（改用别的项目再问一次：引用里**不得**出现本附件）
 *
 * 用法（仓库根）：
 *   node scripts/ai-flow-e2e.mjs --base http://10.254.208.86:8180 \
 *        --file "ai-backend/work/samples/合成样本1-资金批复(电子版).pdf" \
 *        --project 66 --question "这笔资金的批复金额是多少？"
 *
 * 参数：
 *   --base <url>       主系统基址（默认 http://127.0.0.1:8180；也可 PM_BASE）
 *   --user <账号>      登录账号（默认 admin，也可 PM_USER）
 *   --pass <口令>      登录口令（默认 123456，也可 PM_PASS）
 *   --project <id>     挂载的项目 id（默认取项目列表第一个；也可 PM_PROJECT）
 *   --attachment <id>  **续跑**：跳过上传与入队，直接验这个已存在的附件（也可 PM_ATTACHMENT）。
 *                      用于"上传/解析已经成功了，只想复核后面的检索与引用"，
 *                      也避免每次重跑都堆一份重复附件
 *   --file <path>      要上传的本地文件（默认上面那份合成样本 1；只收 pdf 与图片——
 *                      **AI 服务目前只解析 pdf / 图片**，txt/csv 会在 PARSE 阶段报"不支持的格式"）
 *   --question <文本>  用来验证检索与引用的**问题**（默认取样本 1 的批复金额，见 DEFAULT_QUESTION）
 *   --expect <子串>    断言答案里必须出现的子串（可省略；省略时只断言"有答案、有引用"）
 *   --timeout <ms>     ①上传 + ②解析的总等待上限（默认 300000）
 *   --keep             跑完**保留**这次上传的附件（默认**清理**：删附件 → 级联删 AI 文档/索引/向量）。
 *                      默认清理是刻意的：验证脚本不能在正式库里堆测试数据（用户 2026-11-06 明确要求）。
 *   --dry              只校验参数与目标可达（GET /api/health），不写任何数据
 *   -h, --help         打印本说明
 *
 * 退出码：0 = 全流程通过；1 = 有失败（会打印失败点与该步的原始响应）。
 *
 * ⚠️ 这是**写操作**（非 dry）：会真的传一个附件、真的触发一次解析与两次问答。
 *    请对着测试/演示环境跑，别对着生产跑。
 * ⚠️ 日志不打印口令与 token。
 * ============================================================
 */

import fs from 'node:fs';
import path from 'node:path';

const INGEST_STAGES = ['PARSE', 'CLEAN', 'CHUNK', 'EMBED', 'INDEX'];
const STAGE_NAMES = {
  PARSE: '识别（解析 OCR/文本层）',
  CLEAN: '清洗（规则）',
  CHUNK: '切片',
  EMBED: '向量化',
  INDEX: '入库（索引）',
};
const TERMINAL_OK = new Set(['DONE', 'SUCCESS', 'SKIPPED']);
/**
 * 附件索引状态的**终态**是 `READY` 而不是 `DONE`。
 *
 * <p>`AiAttachmentStatusVO` 的注释写得很清楚：`NOT_PARSED / PARSING / READY / FAILED`。
 * 这里第一版照任务状态（QUEUED/RUNNING/DONE）写成了 `DONE`，结果真机上空转到 300s 超时——
 * 明明已经 `READY + docId` 了。**两个枚举不是一回事**：任务级 DONE 指"这次运行成功"，
 * 附件级 READY 指"现在可检索"，用户侧看到的是后者。
 */
const STATUS_INDEX_DONE = 'READY';
const STATUS_INDEX_TERMINAL = new Set(['READY', 'FAILED']);
const DEFAULT_FILE = 'ai-backend/work/samples/合成样本1-资金批复(电子版).pdf';
const DEFAULT_QUESTION = '这份资金批复的批复金额是多少？请给出原文出处。';

// ── 终端输出 ────────────────────────────────────────────────
const C = {
  ok: (s) => `\x1b[32m${s}\x1b[0m`,
  bad: (s) => `\x1b[31m${s}\x1b[0m`,
  dim: (s) => `\x1b[2m${s}\x1b[0m`,
  bold: (s) => `\x1b[1m${s}\x1b[0m`,
};
const rows = [];
function row(step, verdict, note) {
  rows.push({ step, verdict, note });
  const mark = verdict === 'PASS' ? C.ok('✓ PASS') : verdict === 'SKIP' ? C.dim('– SKIP') : C.bad('✗ FAIL');
  console.log(`  ${mark}  ${step}${note ? C.dim('  ' + note) : ''}`);
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// ── 参数 ────────────────────────────────────────────────────
function usage() {
  const src = fs.readFileSync(new URL(import.meta.url), 'utf8');
  const head = src.split(' * ============================================================')[0];
  console.log(head.replace(/^\/\*\*?/, '').replace(/^ \* ?/gm, ''));
}

function parseArgs(argv) {
  const out = {
    base: process.env.PM_BASE || 'http://127.0.0.1:8180',
    user: process.env.PM_USER || 'admin',
    pass: process.env.PM_PASS || '123456',
    project: process.env.PM_PROJECT ? Number(process.env.PM_PROJECT) : null,
    attachment: process.env.PM_ATTACHMENT ? Number(process.env.PM_ATTACHMENT) : null,
    file: DEFAULT_FILE,
    question: DEFAULT_QUESTION,
    expect: '',
    timeout: 300000,
    keep: false,
    dry: false,
  };
  for (let i = 0; i < argv.length; i += 1) {
    const a = argv[i];
    const next = () => {
      i += 1;
      if (i >= argv.length) throw new Error(`${a} 需要一个值`);
      return argv[i];
    };
    switch (a) {
      case '--base': out.base = next().replace(/\/+$/, ''); break;
      case '--user': out.user = next(); break;
      case '--pass': out.pass = next(); break;
      case '--project': out.project = Number(next()); break;
      case '--attachment': out.attachment = Number(next()); break;
      case '--file': out.file = next(); break;
      case '--question': out.question = next(); break;
      case '--expect': out.expect = next(); break;
      case '--timeout': out.timeout = Number(next()); break;
      case '--keep': out.keep = true; break;
      case '--dry': out.dry = true; break;
      case '-h': case '--help': usage(); process.exit(0); break;
      default: throw new Error(`未知参数：${a}（用 --help 看用法）`);
    }
  }
  return out;
}

// ── HTTP ────────────────────────────────────────────────────
let TOKEN = '';
async function api(method, p, { body, form, timeout = 30000, raw = false } = {}) {
  const headers = { Accept: 'application/json' };
  if (TOKEN) headers.Authorization = `Bearer ${TOKEN}`;
  let payload;
  if (form) {
    payload = form;
  } else if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
    payload = JSON.stringify(body);
  }
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), timeout);
  let resp;
  try {
    resp = await fetch(ARGS.base + p, { method, headers, body: payload, signal: ctrl.signal });
  } catch (e) {
    throw new Error(`${method} ${p} 请求失败：${e.name === 'AbortError' ? `超时 ${timeout}ms` : e.message}`);
  } finally {
    clearTimeout(timer);
  }
  const text = await resp.text();
  let json;
  try {
    json = JSON.parse(text);
  } catch {
    throw new Error(`${method} ${p} → HTTP ${resp.status}，非 JSON 响应：${text.slice(0, 200)}`);
  }
  if (raw) return { status: resp.status, json };
  if (!json || json.code !== 0) {
    throw new Error(`${method} ${p} → HTTP ${resp.status} code=${json?.code} ${json?.message}`);
  }
  return json.data;
}

// ── 轮询 ────────────────────────────────────────────────────
async function poll(label, fn, { timeout, interval = 2000 }) {
  const deadline = Date.now() + timeout;
  let last = null;
  for (;;) {
    last = await fn();
    if (last && last.done) return last.value;
    if (Date.now() > deadline) {
      throw new Error(`${label} 超时（${Math.round(timeout / 1000)}s），最后状态：${JSON.stringify(last && last.value)}`);
    }
    process.stdout.write(C.dim('.'));
    await sleep(interval);
  }
}

// ── 主流程 ──────────────────────────────────────────────────
let ARGS;

async function main() {
  ARGS = parseArgs(process.argv.slice(2));
  console.log(C.bold('\nAI 附件解析全流程回归'));
  console.log(`  目标：${ARGS.base}${ARGS.dry ? '（--dry：只探活，不写数据）' : ''}`);
  console.log(`  文件：${ARGS.file}`);
  if (!fs.existsSync(ARGS.file)) throw new Error(`文件不存在：${ARGS.file}`);
  const size = fs.statSync(ARGS.file).size;
  console.log(`  大小：${(size / 1024).toFixed(1)} KB`);

  // 0) 探活
  const health = await api('GET', '/api/health', { timeout: 10000 });
  const db = health?.db ?? health?.checks?.db;
  console.log(`  健康：db=${db}`);
  if (ARGS.dry) {
    console.log(C.ok('\n✓ --dry 通过：参数合法、目标可达，未写任何数据。\n'));
    return 0;
  }

  // 1) 登录
  const login = await api('POST', '/api/auth/login', {
    body: { account: ARGS.user, password: ARGS.pass },
  });
  TOKEN = login.token;
  if (!TOKEN) throw new Error('登录未返回 token');
  row('登录', 'PASS', `账号 ${ARGS.user}`);

  // 2) 选项目
  let projectId = ARGS.project;
  if (!projectId) {
    const page = await api('GET', '/api/projects?page=1&size=1');
    projectId = page?.records?.[0]?.id;
    if (!projectId) throw new Error('项目列表为空，请先灌演示数据或用 --project 指定');
  }
  const project = await api('GET', `/api/projects/${projectId}`);
  row('选项目', 'PASS', `#${projectId} ${project.name}`);
  console.log('');

  // 3) 上传（--attachment 时跳过：续跑已有的那份）
  const fileName = path.basename(ARGS.file);
  const ext = path.extname(fileName).toLowerCase();
  let attachmentId = ARGS.attachment;
  if (attachmentId) {
    row('① 上传', 'SKIP', `--attachment ${attachmentId}：跳过上传，直接续跑`);
  } else {
    if (!['.pdf', '.png', '.jpg', '.jpeg', '.bmp', '.tif', '.tiff', '.webp'].includes(ext)) {
      throw new Error(`AI 服务只能解析 pdf / 图片，收到 ${ext}`);
    }
    const buf = fs.readFileSync(ARGS.file);
    const form = new FormData();
    form.append('file', new Blob([buf], { type: 'application/octet-stream' }), fileName);
    form.append('projectId', String(projectId));
    form.append('bizType', 'PROJECT');
    form.append('bizId', String(projectId));
    form.append('attachType', 'AI_E2E');
    const uploadTask = await api('POST', '/api/attachments/upload', { form, timeout: 120000 });
    row('① 上传受理', 'PASS', `uploadTask=${uploadTask.id} status=${uploadTask.status}`);

    // 后台异步落盘：轮询 upload-tasks/{id} 到 SUCCESS
    const uploadDone = await poll('上传任务', async () => {
      const t = await api('GET', `/api/attachments/upload-tasks/${uploadTask.id}`);
      return { done: t.status === 'SUCCESS' || t.status === 'FAILED', value: t };
    }, { timeout: 60000, interval: 1000 });
    process.stdout.write('\n');
    if (uploadDone.status !== 'SUCCESS' || !uploadDone.attachmentId) {
      row('① 上传落盘', 'FAIL', `status=${uploadDone.status} error=${uploadDone.errorMsg}`);
      return finish();
    }
    attachmentId = uploadDone.attachmentId;
    row('① 上传落盘', 'PASS', `attachmentId=${attachmentId} ${uploadDone.fileName}`);
  }

  // 4) AI 解析任务（AI_AUTO_PARSE=true 时上传成功即自动入队；否则手动触发）
  let status = null;
  try {
    const st = await api('GET', `/api/ai/attachments/status?attachmentIds=${attachmentId}`);
    status = st?.[0] ?? null;
  } catch (e) {
    status = null;
  }
  const parsed = status && status.indexStatus && status.indexStatus !== 'NOT_PARSED';
  if (!parsed) {
    await api('POST', `/api/ai/attachments/${attachmentId}/parse`);
    row('② 解析入队', 'PASS', '尚未解析，已手动触发');
  } else {
    row('② 解析入队', 'PASS', `已在处理/已完成（${status.indexStatus}）`);
  }

  const t0 = Date.now();
  const aiStatus = await poll('解析任务', async () => {
    const st = await api('GET', `/api/ai/attachments/status?attachmentIds=${attachmentId}`);
    const s = st?.[0] ?? {};
    return { done: STATUS_INDEX_TERMINAL.has(s.indexStatus), value: s };
  }, { timeout: ARGS.timeout, interval: 3000 });
  process.stdout.write('\n');
  const cost = ((Date.now() - t0) / 1000).toFixed(1);
  if (aiStatus.indexStatus !== STATUS_INDEX_DONE || !aiStatus.docId) {
    row('② 解析完成', 'FAIL', `status=${aiStatus.indexStatus} error=${aiStatus.error}（耗时 ${cost}s）`);
    return finish();
  }
  row('② 解析完成', 'PASS', `docId=${aiStatus.docId} 耗时 ${cost}s`);

  // 5) 任务详情 → 拿 taskId 看五阶段
  const tasks = await api('GET', `/api/ai/tasks?projectId=${projectId}&size=50`);
  const task = (tasks.records || []).find((t) => t.attachmentId === attachmentId);
  if (!task) {
    row('③ 五阶段', 'FAIL', '任务列表里找不到该附件的解析任务');
    return finish();
  }
  const pipeline = await api('GET', `/api/ai/tasks/${task.taskId}/pipeline`);
  const stageMap = new Map((pipeline.stages || []).map((s) => [s.stageKey, s]));
  const stageBad = [];
  const stageLine = INGEST_STAGES.map((k) => {
    const s = stageMap.get(k);
    if (!s) { stageBad.push(`${k}:缺失`); return `${k}:缺失`; }
    // CLEAN 允许 SKIPPED（清洗默认关闭时无动作，属正常）
    if (!TERMINAL_OK.has(s.status)) stageBad.push(`${k}:${s.status}`);
    const extra = k === 'CHUNK' && s.itemCount != null ? `(${s.itemCount})` : '';
    return `${k}:${s.status}${extra}`;
  }).join(' → ');
  row('③ 五阶段', stageBad.length ? 'FAIL' : 'PASS', stageLine);

  // 6) 切片产物
  let chunkContent = '';
  try {
    const art = await api('GET', `/api/ai/tasks/${task.taskId}/pipeline/artifacts/chunk_manifest`);
    chunkContent = typeof art.content === 'string' ? art.content : JSON.stringify(art.content ?? '');
  } catch (e) {
    chunkContent = '';
  }
  if (chunkContent.trim().length === 0) {
    row('④ 切片产物', 'FAIL', 'chunk_manifest 为空');
  } else {
    const keys = (chunkContent.match(/chunk[_-]?key/gi) || []).length;
    row('④ 切片产物', 'PASS', `${chunkContent.length} 字符，出现 chunk_key 标记 ${keys} 次`);
  }

  // 7) 文档库可查
  const docs = await api('GET', `/api/ai/documents?projectId=${projectId}&size=50`);
  const doc = (docs.records || []).find((d) => d.docId === aiStatus.docId);
  if (!doc) {
    row('⑤ 文档库', 'FAIL', `文档库里查不到 docId=${aiStatus.docId}`);
  } else {
    const chunkInfo = doc.chunkCount != null ? `chunkCount=${doc.chunkCount}` : Object.keys(doc).slice(0, 6).join(',');
    row('⑤ 文档库', 'PASS', `${doc.filename || fileName} ${chunkInfo}`);
  }

  // 8) 问答 + 引用
  const chat = await api('POST', '/api/ai/chat', {
    body: { question: ARGS.question, projectId },
    timeout: 240000,
  });
  const answer = (chat.answer || '').trim();
  const citations = chat.citations || [];
  const hit = citations.find((c) => c.attachmentId === attachmentId);
  const citeLine = citations.map((c) => `[${c.index}]${c.filename}#P${c.pageNo ?? '?'}`).join(' ');
  if (!answer) {
    row('⑥ 问答', 'FAIL', `答案为空（notice=${chat.notice || '-'}）`);
  } else {
    row('⑥ 问答', 'PASS', `答案 ${answer.length} 字，耗时 ${chat.elapsedMs ?? '-'}ms${chat.degraded ? '（降级：' + chat.notice + '）' : ''}`);
    console.log(C.dim('      答：' + answer.replace(/\s+/g, ' ').slice(0, 220) + (answer.length > 220 ? '…' : '')));
  }
  if (citations.length === 0) {
    row('⑥ 引用', 'FAIL', '没有引用（检索没命中）');
  } else if (!hit) {
    row('⑥ 引用', 'FAIL', `引用没回指本次附件（attachmentId=${attachmentId}）：${citeLine}`);
  } else if (!hit.pageNo || hit.pageNo < 1) {
    row('⑥ 引用', 'FAIL', `引用页号非法：${JSON.stringify(hit)}`);
  } else {
    row('⑥ 引用', 'PASS', `回指本附件 #${hit.attachmentId} 第 ${hit.pageNo} 页；${citeLine}`);
    if (hit.snippet) console.log(C.dim('      原文：' + hit.snippet.replace(/\s+/g, ' ').slice(0, 180)));
  }
  if (ARGS.expect) {
    const ok = answer.includes(ARGS.expect)
      || citations.some((c) => (c.snippet || '').includes(ARGS.expect));
    row('⑥ 期望内容', ok ? 'PASS' : 'FAIL', `答案/引用中含「${ARGS.expect}」= ${ok}`);
  }

  // 9) 作用域隔离：换一个**更严的**口径再问一次
  //    项目维度（换项目问）能过，不代表附件维度也过——同项目里两份文档串了才是真事故。
  //    所以这里优先测附件维度：限定 attachmentIds=[本文档]，引用里不许出现任何别的文档。
  const allDocs = await api('GET', '/api/ai/documents?size=50');
  const otherDoc = (allDocs.records || []).find((d) => d.docId !== aiStatus.docId);
  if (otherDoc) {
    const chat2 = await api('POST', '/api/ai/chat', {
      body: { question: ARGS.question, attachmentIds: [attachmentId] },
      timeout: 240000,
    });
    const leaked = (chat2.citations || []).filter(
      (c) => c.docId !== aiStatus.docId || (c.attachmentId && c.attachmentId !== attachmentId),
    );
    row('⑦ 作用域隔离（附件）', leaked.length ? 'FAIL' : 'PASS',
      `限定本附件后引用 ${(chat2.citations || []).length} 条，${leaked.length
        ? '串到别处：' + leaked.map((c) => `${c.filename}#P${c.pageNo}`).join(' ')
        : `未出现「${String(otherDoc.filename).slice(0, 20)}」等同项目其他文档`}`);
  } else {
    const others = (await api('GET', '/api/projects?page=1&size=50')).records || [];
    const other = others.find((p) => p.id !== projectId);
    if (!other) {
      row('⑦ 作用域隔离', 'SKIP', '同项目只有这一份已解析文档、也没有第二个项目，无法构造对照');
    } else {
      const chat2 = await api('POST', '/api/ai/chat', {
        body: { question: ARGS.question, projectId: other.id },
        timeout: 240000,
      });
      const leaked = (chat2.citations || []).some((c) => c.attachmentId === attachmentId || c.docId === aiStatus.docId);
      row('⑦ 作用域隔离（项目）', leaked ? 'FAIL' : 'PASS',
        `项目 #${other.id} 引用 ${(chat2.citations || []).length} 条，${leaked ? '泄题了' : '无越界'}`);
    }
  }

  // 10) 清理（**默认清理**：脚本不允许在库里留测试数据；--keep 才保留）
  //     删附件会级联删 AI 文档 → OpenSearch 切片 + 向量 + doc-meta 一并清，缓存由前端自行失效。
  if (ARGS.attachment) {
    row('清理', 'SKIP', `--attachment 续跑模式，不删除既有附件 #${attachmentId}`);
  } else if (ARGS.keep) {
    row('清理', 'SKIP', `--keep：保留附件 #${attachmentId}（默认会自动删）`);
  } else {
    const del = await api('DELETE', `/api/attachments/${attachmentId}`, { raw: true });
    const ok = del.status === 200 && del.json && del.json.code === 0;
    row('清理', ok ? 'PASS' : 'FAIL',
      ok ? `已删除附件 #${attachmentId}（级联清 AI 文档/索引/向量）` : `删除失败：${JSON.stringify(del.json)}`);
  }

  return finish();
}

function finish() {
  const bad = rows.filter((r) => r.verdict === 'FAIL');
  console.log('');
  if (bad.length === 0) {
    console.log(C.ok(`✓ 全流程通过（${rows.filter((r) => r.verdict === 'PASS').length} 项断言）`) + '\n');
    return 0;
  }
  console.log(C.bad(`✗ ${bad.length} 项失败：`) + '\n' + bad.map((b) => `  - ${b.step}：${b.note}`).join('\n') + '\n');
  return 1;
}

main()
  .then((code) => process.exit(code ?? 0))
  .catch((e) => {
    console.log('');
    console.log(C.bad('✗ 中断：' + (e?.message || e)));
    console.log('');
    process.exit(1);
  });
