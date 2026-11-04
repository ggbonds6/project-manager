#!/usr/bin/env node
/**
 * RAG 评估跑批（2026-11-04 新增）
 * ----------------------------------------------------------------
 * 用法：
 *   node scripts/eval-run.mjs                        # 检索 + 问答全跑（默认 86 主系统 / 87 AI）
 *   node scripts/eval-run.mjs --only-search          # 只跑检索侧（快，用于切分/清洗对照）
 *   node scripts/eval-run.mjs --only-answer          # 只跑问答侧
 *   node scripts/eval-run.mjs --main http://10.254.208.86:8180 --ai http://10.254.208.87:8100
 *
 * 指标口径：
 *   recall@5   正确页码的切片是否出现在检索 top5（跨页题命中任一页即可）  门槛 0.8
 *   MRR@10     首个正确页切片的排名倒数均值                              门槛 0.7
 *   答案命中   答案是否覆盖 answer_key 的关键 token（≥60%）——faithfulness 的轻量代理
 *   拒答正确   refusal 题答案必须明确"未提及/未约定"；命中答案要点即算错
 *   陷阱正确   trap 题必须指出"无质保金条款"并给出履约保函 10%
 *   引用准确   引用页码是否落在 expected_pages（有引用的题才计入）
 *
 * 依赖：Node 18+（内建 fetch）。不写任何业务数据（chat 只读）。
 */
import fs from 'node:fs';
import path from 'node:path';

const ROOT = path.resolve(path.dirname(new URL(import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, '$1')), '..');
const EVAL_FILE = path.join(ROOT, 'ai-backend', 'eval', 'smoke-30.json');
const RESULT_DIR = path.join(ROOT, 'ai-backend', 'eval', 'results');

const argv = process.argv.slice(2);
const arg = (name, def) => {
  const i = argv.indexOf(name);
  return i >= 0 && argv[i + 1] ? argv[i + 1] : def;
};
const MAIN = arg('--main', 'http://10.254.208.86:8180');
const AI = arg('--ai', 'http://10.254.208.87:8100');
const ACCOUNT = arg('--account', 'admin');
const PASSWORD = arg('--password', '123456');
const ONLY_SEARCH = argv.includes('--only-search');
const REJUDGE = arg('--rejudge', '');
const ONLY_IDS = (arg('--ids', '') || '').split(',').map((x) => Number(x.trim())).filter((x) => x > 0);   // 传入已有 results 文件路径 → 离线重判
const ONLY_ANSWER = argv.includes('--only-answer');
const TOPK = Number(arg('--topk', '5'));
const CONCURRENCY = Math.max(1, Number(arg('--concurrency', '4')));

const spec = JSON.parse(fs.readFileSync(EVAL_FILE, 'utf8'));
if (spec.status !== 'confirmed') {
  console.warn(`[warn] 测试集状态是 ${spec.status}（非 confirmed）——结果仅供参考`);
}
const DOC_IDS = (spec.scope?.docs ?? []).map((d) => d.doc_id);
const PROJECT_ID = spec.scope?.project_id ?? null;

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function login() {
  const res = await fetch(`${MAIN}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ account: ACCOUNT, password: PASSWORD }),
  });
  const body = await res.json();
  const token = body?.data?.token;
  if (!token) throw new Error(`登录失败：${JSON.stringify(body).slice(0, 200)}`);
  return token;
}

async function search(token, query) {
  const res = await fetch(`${AI}/admin/search`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ query, docIds: DOC_IDS, topK: TOPK }),
  });
  const body = await res.json();
  if (!body || body.code !== 0) throw new Error(`search 失败：${JSON.stringify(body).slice(0, 200)}`);
  return body.data;
}

async function chat(token, question) {
  const res = await fetch(`${MAIN}/api/ai/chat`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: JSON.stringify({ question, projectId: PROJECT_ID }),
  });
  const body = await res.json();
  if (!body || body.code !== 0) throw new Error(`chat 失败：${JSON.stringify(body).slice(0, 200)}`);
  return body.data;
}

/**
 * answer_key → 判分要素（2026-11-04 校准）。
 *
 * 为什么改：原实现要求"中文长串精确子串命中 60%"，模型改写表述（如"一式捌份"答成
 * "一式捌（8）份"、"40%"答成"百分之四十"）就会被误判为错——实测 5 道"失败题"人工复核 **5/5 全对**。
 * 新口径：**以数字/期间/编号为主判据**（这些模型不会改写），中文只作辅助证据。
 */
const CN_DIGIT = { 零: '0', 一: '1', 壹: '1', 二: '2', 贰: '2', 两: '2', 三: '3', 叁: '3', 四: '4', 肆: '4',
  五: '5', 伍: '5', 六: '6', 陆: '6', 七: '7', 柒: '7', 八: '8', 捌: '8', 九: '9', 玖: '9', 十: '10', 拾: '10' };

function keyTokens(answerKey) {
  const raw = String(answerKey || '');
  const nums = new Set();
  // 阿拉伯数字 / 金额 / 百分比 / 期间 / 文号
  for (const m of raw.matchAll(/\d[\d,.]*\s*%?|\d+(?:\.\d+)?\s*(?:个)?工作日|\d+\s*(?:天|个月|年|日)/g)) {
    nums.add(m[0].replace(/\s+/g, ''));
  }
  for (const m of raw.matchAll(/〔\d{4}〕\d+号/g)) nums.add(m[0]);
  // 中文数字（捌/肆/贰 这类大写金额写法）→ 阿拉伯数字
  for (const [cn, ar] of Object.entries(CN_DIGIT)) {
    if (raw.includes(cn) && /(份|期|年|天|个工作日|%|日)/.test(raw)) nums.add(ar);
  }
  // "万分之一" → 0.01%
  if (/万分之一/.test(raw)) nums.add('0.01%');
  // 中文实体（2 字滑窗，去重，最多 12 个）
  const cn = new Set();
  for (const m of raw.matchAll(/[\u4e00-\u9fa5]{2,}/g)) {
    const t = m[0];
    for (let i = 0; i + 2 <= t.length; i++) cn.add(t.slice(i, i + 2));
  }
  return { nums: [...nums], cn: [...cn].slice(0, 12) };
}


const norm = (s) => (s ?? '').replace(/[\s，。、；：（）()\[\]【】"'']/g, '');

function answerHit(answer, answerKey) {
  const { nums, cn } = keyTokens(answerKey);
  const a = norm(answer);
  const numHit = nums.filter((t) => a.includes(norm(t)) || (t === '0.01%' && /万分之一/.test(answer)));
  const cnHit = cn.filter((t) => a.includes(norm(t)));
  const numRatio = nums.length ? numHit.length / nums.length : null;
  const cnRatio = cn.length ? cnHit.length / cn.length : null;
  // 判据：有数字 → 数字覆盖率 ≥0.8（模型不会改写数字）；纯定性题 → 中文 2 字实体命中 ≥40%
  const hit = nums.length ? numRatio >= 0.8 : (cnRatio !== null && cnRatio >= 0.4);
  return { hit, numRatio, cnRatio, nums, numHit, cnHit };
}

function refusalOk(answer) {
  const a = norm(answer);
  return /未提及|未约定|没有|无此|未明确|未包含|无法|未找到/.test(a);
}

function pageHit(pages, hits) {
  if (!pages?.length) return { rank: 0, hit: false };
  for (let i = 0; i < hits.length; i++) {
    if (pages.includes(hits[i].page_no)) return { rank: i + 1, hit: true };
  }
  return { rank: 0, hit: false };
}

/** 并发池：limit 个 worker 同时消费 items（顺序无关，结果按 index 回填）。 */
async function pool(items, limit, fn) {
  const out = new Array(items.length);
  let cursor = 0;
  const workers = Array.from({ length: Math.min(limit, items.length) }, async () => {
    for (;;) {
      const i = cursor++;
      if (i >= items.length) return;
      out[i] = await fn(items[i], i);
    }
  });
  await Promise.all(workers);
  return out;
}


/** 离线重判：读已有 run-*.json，用当前判分口径重算（不调用任何接口）。 */
function rejudge(file) {
  const run = JSON.parse(fs.readFileSync(file, 'utf8'));
  let enabled = spec.cases.filter((c) => c.enabled !== false);
  if (ONLY_IDS.length) enabled = enabled.filter((c) => ONLY_IDS.includes(c.id));
  let answerN = 0, answerHitN = 0, refusalN = 0, refusalOkN = 0, trapN = 0, trapOkN = 0;
  let searchN = 0, searchHit = 0, mrrSum = 0, citeN = 0, citeOkN = 0;
  const failed = [];
  for (const c of enabled) {
    const row = (run.rows || []).filter(Boolean).find((r) => r.id === c.id);
    if (!row) continue;
    if (c.expected_pages?.length && row.rank !== undefined) {
      searchN++;
      if (row.rank > 0) { searchHit++; mrrSum += 1 / row.rank; }
    }
    if (c.expected_pages?.length && row.cites?.length) {
      citeN++;
      if (row.cites.some((p) => c.expected_pages.includes(p))) citeOkN++;
    }
    const answer = row.answer || '';
    if (c.type === 'refusal') {
      refusalN++;
      const ok = refusalOk(answer);
      if (ok) refusalOkN++; else failed.push('#' + c.id);
    } else if (c.type === 'trap') {
      trapN++;
      const a = norm(answer);
      const ok = /履约保函/.test(a) && (/10%/.test(a) || /3725630/.test(a.replace(/,/g, '')));
      if (ok) trapOkN++; else failed.push('#' + c.id);
    } else if (answer) {
      answerN++;
      const hit = answerHit(answer, c.answer_key);
      if (hit.hit) answerHitN++; else { failed.push('#' + c.id); row.rejudge = hit; }
    }
  }
  const th = spec.thresholds || {};
  const fmt = (v) => (v == null ? '—' : v.toFixed(3));
  console.log('================ 重判结果（' + file + '） ================');
  console.log(`recall@${TOPK}      ${fmt(searchN ? searchHit / searchN : null)}   门槛 ${th.recall_at_5 ?? 0.8}`);
  console.log(`MRR@10         ${fmt(searchN ? mrrSum / searchN : null)}   门槛 ${th.mrr_at_10 ?? 0.7}`);
  console.log(`答案命中(代理)  ${fmt(answerN ? answerHitN / answerN : null)}   门槛 ${th.faithfulness ?? 0.9}`);
  console.log(`拒答正确率      ${fmt(refusalN ? refusalOkN / refusalN : null)}   门槛 ${th.refusal_accuracy ?? 0.8}`);
  console.log(`陷阱题正确率    ${fmt(trapN ? trapOkN / trapN : null)}`);
  console.log(`引用准确率      ${fmt(citeN ? citeOkN / citeN : null)}   门槛 ${th.citation_accuracy ?? 0.9}`);
  console.log('未命中题号      ' + (failed.join(',') || '无'));
}

async function main() {
  const token = await login();
  let enabled = spec.cases.filter((c) => c.enabled !== false);
  if (ONLY_IDS.length) enabled = enabled.filter((c) => ONLY_IDS.includes(c.id));
  console.log(`登录成功：${MAIN} ｜ AI=${AI} ｜ 题数=${enabled.length} ｜ topK=${TOPK} ｜ 并发=${CONCURRENCY}`);
  const t0 = Date.now();
  const rows = new Array(enabled.length);

  // ── 阶段 1：检索侧（毫秒级；并发跑） ──────────────────────────────
  if (!ONLY_ANSWER) {
    let done = 0;
    const searchable = enabled.filter((c) => c.type !== 'biz_query');
    await pool(searchable, CONCURRENCY, async (c) => {
      const idx = enabled.indexOf(c);
      const row = { id: c.id, type: c.type, question: c.question };
      try {
        const r = await search(token, c.question);
        row.hits = (r.hits || []).map((h) => ({ page: h.page_no, doc: h.doc_id, score: Number(h.score?.toFixed?.(3) ?? h.score) }));
        const ph = pageHit(c.expected_pages, r.hits || []);
        row.rank = ph.rank;
        row.retrievalNote = r.note;
      } catch (e) {
        row.error = String(e.message || e).slice(0, 140);
      }
      rows[idx] = row;
      done++;
      process.stdout.write(`  [检索 ${done}/${searchable.length}] #${c.id} ${row.error ? 'ERR' : 'rank=' + (row.rank || '-')}\n`);
    });
    console.log(`检索完成：${((Date.now() - t0) / 1000).toFixed(1)}s`);
  }

  // ── 阶段 2：问答侧（每条一次 LLM 生成；并发受 chat 并发上限约束） ──
  if (!ONLY_SEARCH) {
    let done = 0;
    await pool(enabled, Math.min(CONCURRENCY, 4), async (c) => {
      const idx = enabled.indexOf(c);
      const row = rows[idx] || { id: c.id, type: c.type, question: c.question };
      try {
        const res = await chat(token, c.question);
        const answer = res.answer || '';
        row.answer = answer;   // 存全文：判分要看完整答案，控制台才截断显示
        const cites = (res.citations || []).map((x) => x.pageNo ?? x.page_no).filter((x) => x != null);
        row.cites = cites;
        if (c.type === 'refusal') {
          row.pass = refusalOk(answer);
          row.note = row.pass ? '正确拒答' : '未明确拒答（可能编造）';
        } else if (c.type === 'trap') {
          const a = norm(answer);
          row.pass = /履约保函/.test(a) && (/10%/.test(a) || /3725630/.test(a.replace(/,/g, '')));
          row.note = row.pass ? '陷阱题答对（指出履约保函）' : '陷阱题未答对';
        } else {
          const hit = answerHit(answer, c.answer_key);
          row.answerRet = hit;
          row.answerHit = hit.hit;
          row.pass = hit.hit;
        }
        if (c.expected_pages?.length && cites.length) {
          row.citeHit = cites.some((p) => c.expected_pages.includes(p));
        }
      } catch (e) {
        row.pass = false;
        row.error = String(e.message || e).slice(0, 140);
      }
      rows[idx] = row;
      done++;
      process.stdout.write(`  [问答 ${done}/${enabled.length}] #${c.id} ${row.pass ? '✅' : '❌'}\n`);
    });
  }

  // ── 汇总 ─────────────────────────────────────────────────────────
  let searchN = 0, searchHit = 0, mrrSum = 0;
  let answerN = 0, answerHitN = 0, refusalN = 0, refusalOkN = 0, trapN = 0, trapOkN = 0;
  let citeN = 0, citeOkN = 0;
  for (const row of rows) {
    if (!row) continue;
    if (row.expectedPagesChecked !== false && row.rank !== undefined && row.id) {
      const c = enabled.find((x) => x.id === row.id);
      if (c?.expected_pages?.length) {
        searchN++;
        if (row.rank > 0) { searchHit++; mrrSum += 1 / row.rank; }
      }
    }
    const c = enabled.find((x) => x.id === row.id);
    if (c?.type === 'refusal') { refusalN++; if (row.pass) refusalOkN++; }
    else if (c?.type === 'trap') { trapN++; if (row.pass) trapOkN++; }
    else if (c?.type !== 'biz_query' || ONLY_SEARCH) {
      if (row.answerHit !== undefined) { answerN++; if (row.answerHit) answerHitN++; }
    }
    if (row.citeHit !== undefined) { citeN++; if (row.citeHit) citeOkN++; }
  }
  // biz_query 题也计入答案命中
  for (const c of enabled.filter((x) => x.type === 'biz_query')) {
    const row = rows[enabled.indexOf(c)];
    if (row?.answerHit !== undefined) { answerN++; if (row.answerHit) answerHitN++; }
  }

  const recall = searchN ? searchHit / searchN : null;
  const mrr = searchN ? mrrSum / searchN : null;
  const ansRate = answerN ? answerHitN / answerN : null;
  const refusalRate = refusalN ? refusalOkN / refusalN : null;
  const trapRate = trapN ? trapOkN / trapN : null;
  const citeRate = citeN ? citeOkN / citeN : null;
  const th = spec.thresholds || {};
  const fmt = (v) => (v == null ? '—' : v.toFixed(3));

  console.log('\n================ 汇总 ================');
  console.log(`recall@${TOPK}      ${fmt(recall)}   门槛 ${th.recall_at_5 ?? 0.8}   ${recall != null ? (recall >= (th.recall_at_5 ?? 0.8) ? 'PASS' : 'FAIL') : ''}`);
  console.log(`MRR@10         ${fmt(mrr)}   门槛 ${th.mrr_at_10 ?? 0.7}`);
  console.log(`答案命中(代理)  ${fmt(ansRate)}   门槛 ${th.faithfulness ?? 0.9}`);
  console.log(`拒答正确率      ${fmt(refusalRate)}   门槛 ${th.refusal_accuracy ?? 0.8}`);
  console.log(`陷阱题正确率    ${fmt(trapRate)}`);
  console.log(`引用准确率      ${fmt(citeRate)}   门槛 ${th.citation_accuracy ?? 0.9}`);
  console.log(`耗             ${((Date.now() - t0) / 1000).toFixed(1)}s`);
  console.log(`失败题号        ${rows.filter((r) => r && r.pass === false).map((r) => '#' + r.id).join(',') || '无'}`);

  fs.mkdirSync(RESULT_DIR, { recursive: true });
  const stamp = new Date().toISOString().replace(/[:.]/g, '-').slice(0, 19);
  const outFile = path.join(RESULT_DIR, `run-${stamp}.json`);
  fs.writeFileSync(outFile, JSON.stringify({
    at: new Date().toISOString(), main: MAIN, ai: AI, topK: TOPK, concurrency: CONCURRENCY,
    metrics: { recall_at_k: recall, mrr, answer_rate: ansRate, refusal_rate: refusalRate, trap_rate: trapRate, citation_rate: citeRate },
    thresholds: th, rows,
  }, null, 2));
  console.log(`\n结果已落盘：${path.relative(ROOT, outFile)}`);
}

if (REJUDGE) { try { rejudge(REJUDGE); } catch (e) { console.error('[FAIL]', e.message); process.exit(1); } } else
main().catch((e) => {
  console.error('[FAIL]', e.message || e);
  process.exit(1);
});
