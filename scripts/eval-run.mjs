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
const ONLY_ANSWER = argv.includes('--only-answer');
const TOPK = Number(arg('--topk', '5'));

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

/** answer_key → 关键 token：数字串、percent、文号、中文词组（≥3 字） */
function keyTokens(answerKey) {
  if (!answerKey) return [];
  const raw = String(answerKey);
  const tokens = new Set();
  for (const m of raw.matchAll(/\d[\d,.]*\s*%?|\d+\s*个?工作日|〔\d{4}〕\d+号/g)) {
    tokens.add(m[0].replace(/\s+/g, ''));
  }
  for (const m of raw.matchAll(/[\u4e00-\u9fa5]{3,}/g)) {
    tokens.add(m[0]);
  }
  return [...tokens].slice(0, 8);
}

const norm = (s) => (s ?? '').replace(/[\s，。、；：（）()\[\]【】"'']/g, '');

function answerHit(answer, answerKey) {
  const tokens = keyTokens(answerKey);
  if (!tokens.length) return { hit: false, ratio: 0, tokens };
  const a = norm(answer);
  const hit = tokens.filter((t) => a.includes(norm(t)));
  return { hit: hit.length / tokens.length >= 0.6, ratio: hit.length / tokens.length, tokens, hitTokens: hit };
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

async function main() {
  const token = await login();
  console.log(`登录成功：${MAIN} ｜ AI=${AI} ｜ 题数=${spec.cases.length} ｜ topK=${TOPK}`);

  const rows = [];
  let searchN = 0, searchHit = 0, mrrSum = 0;
  let answerN = 0, answerHitN = 0;
  let refusalN = 0, refusalOkN = 0;
  let trapN = 0, trapOkN = 0;
  let citeN = 0, citeOkN = 0;
  const enabled = spec.cases.filter((c) => c.enabled !== false);

  for (const c of enabled) {
    const row = { id: c.id, type: c.type, question: c.question };
    try {
      if (c.type === 'biz_query') {
        // 结构化题：只看问答侧（是否给出数字/不编造）
        if (!ONLY_SEARCH) {
          const res = await chat(token, c.question);
          const hit = answerHit(res.answer || '', c.answer_key);
          row.answerRet = hit;
          row.answer = (res.answer || '').slice(0, 120);
          answerN++;
          if (hit.hit) answerHitN++;
          row.pass = hit.hit;
        }
      } else {
        if (!ONLY_ANSWER) {
          const s = await search(token, c.question);
          row.hits = (s.hits || []).map((h) => ({ page: h.page_no, doc: h.doc_id, score: Number(h.score?.toFixed?.(3) ?? h.score) }));
          const ph = pageHit(c.expected_pages, s.hits || []);
          row.rank = ph.rank;
          if (c.expected_pages?.length) {
            searchN++;
            if (ph.hit) searchHit++;
            if (ph.rank > 0) mrrSum += 1 / ph.rank;
          }
          row.pass = ph.hit;
        }
        if (!ONLY_SEARCH) {
          await sleep(300);
          const res = await chat(token, c.question);
          const answer = res.answer || '';
          row.answer = answer.slice(0, 140);
          const cites = (res.citations || []).map((x) => x.pageNo ?? x.page_no).filter((x) => x != null);
          if (c.type === 'refusal') {
            refusalN++;
            const ok = refusalOk(answer);
            if (ok) refusalOkN++;
            row.pass = ok;
            row.note = ok ? '正确拒答' : '未明确拒答（可能编造）';
          } else if (c.type === 'trap') {
            trapN++;
            const a = norm(answer);
            const ok = /履约保函/.test(a) && (/10%/.test(a) || /3725630/.test(a.replace(/,/g, '')));
            if (ok) trapOkN++;
            row.pass = ok;
            row.note = ok ? '陷阱题答对（指出履约保函）' : '陷阱题未答对';
          } else {
            const hit = answerHit(answer, c.answer_key);
            row.answerRet = hit;
            answerN++;
            if (hit.hit) answerHitN++;
            row.pass = (row.pass ?? true) && hit.hit;
          }
          if (c.expected_pages?.length && cites.length) {
            citeN++;
            if (cites.some((p) => c.expected_pages.includes(p))) citeOkN++;
          }
        }
      }
    } catch (e) {
      row.pass = false;
      row.error = String(e.message || e).slice(0, 160);
    }
    rows.push(row);
    const mark = row.pass === true ? '✅' : row.pass === false ? '❌' : '·';
    console.log(`${mark} #${c.id} [${c.type}] ${c.question.slice(0, 40)}  ${row.rank ? 'rank=' + row.rank : ''} ${row.error ? 'ERR:' + row.error : ''}`);
    await sleep(150);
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
  console.log(`失败题号        ${rows.filter((r) => r.pass === false).map((r) => '#' + r.id).join(',') || '无'}`);

  fs.mkdirSync(RESULT_DIR, { recursive: true });
  const stamp = new Date().toISOString().replace(/[:.]/g, '-').slice(0, 19);
  const outFile = path.join(RESULT_DIR, `run-${stamp}.json`);
  fs.writeFileSync(outFile, JSON.stringify({
    at: new Date().toISOString(), main: MAIN, ai: AI, topK: TOPK,
    metrics: { recall_at_k: recall, mrr: mrr, answer_rate: ansRate, refusal_rate: refusalRate, trap_rate: trapRate, citation_rate: citeRate },
    thresholds: th, rows,
  }, null, 2));
  console.log(`\n结果已落盘：${path.relative(ROOT, outFile)}`);
}

main().catch((e) => {
  console.error('[FAIL]', e.message || e);
  process.exit(1);
});
