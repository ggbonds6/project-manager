const fs = require('fs');
const f = 'ITERATION.md';
let s = fs.readFileSync(f, 'utf8');
if (s.includes('| code-1.36 |')) { console.log('exists'); process.exit(0); }

let i = s.indexOf('| code-1.35 |');
let lineEnd = s.indexOf('\n', i);
const row = '\n| code-1.36 | 2026-11-04 | **L1 语义路由 + S1 扩 stats 统计口径（部署 v3.7.10/v1.2.11）** | 主系统新增 3 个统计口径：`contract_amount_total`（合同金额合计+合同数，按主键去重）、`payment_progress`（合同总额/已付/未付/执行率+未付节点）、`project_status_count`（按状态计数，含中文标签）；AI 侧补 kind 清单与判定规则「合计/总额/付了多少/执行率/在建数这类可精确计算的值先用 stats，不要用附件条文推算」。线上验证：三问全部返回准确值，且合同金额题**自动对照原文「与系统登记一致」**；39 题回归全绿 | 见下方明细 |';
s = s.slice(0, lineEnd) + row + s.slice(lineEnd);

const dAnchor = '- **提交**：`77eae46`\n';
let j = s.indexOf('### code-1.35');
let k = s.indexOf(dAnchor, j);
if (k < 0) throw new Error('anchor missing');
const detail = [
  '- **提交**：`77eae46`',
  '',
  '### code-1.36 — L1 语义路由 + S1 扩 stats 口径（2026-11-04）',
  '',
  '- **现状核查**：`query_business_data` 的工具描述其实已写明"项目/合同/付款/统计这类事实必须用它、不得推测"——',
  '  **L1 的语义路由基本已具备**，真正短板是 **stats 只有 3 个口径**（阶段附件数/类型分布/年度金额），',
  '  用户高频的"合同总额多少 / 付了多少 / 执行率 / 有几个在建"都查不到。',
  '- **S1 实现（主系统）**：`AiQueryEntity` 加 3 个 kind 常量与枚举值；`AiQueryService` 加 3 个实现：',
  '  - `contract_amount_total`：范围内可见合同（`contractLinkService.visibleContractIds`）金额合计 + 合同数，',
  '    **按合同主键去重**（一份合同覆盖多个项目时不重复计入）；',
  '  - `payment_progress`：合同总额、已付（`payment.paid_amount` 之和）、未付、**执行率**（已付÷合同金额×100，',
  '    合同为 0 时返回 null 不臆造）、付款节点数与未付节点数；',
  '  - `project_status_count`：按 `project.status` 计数并附中文标签（进行中/已完结/暂停/中止）；',
  '  - 每条都带 `caliber`（口径人话说明）、`data_time`、`scope`——模型必须原话转述。',
  '- **L1 实现（AI 侧）**：`Tools.BIZ_QUERY_SCHEMA` 的 kind 清单补齐三个新口径，并新增判定规则：',
  '  「问题涉及合计/总额/一共多少钱/付了多少/执行率/有几个项目在建这类**可由系统精确计算**的值时，',
  '  **先用 stats 对应 kind**，不要用附件条文自行累加或推算；附件只用来解释口径与条款依据」。',
  '- **线上验证（v3.7.10 + v1.2.11，两台已部署）**：',
  '',
  '  | 提问 | 回答 | 判定 |',
  '  | --- | --- | --- |',
  '  | 合同总额、已付款、资金执行率 | ¥37,256,300 / 0 元 / 0.0%，附 4 个未付节点与口径说明 | ✅ |',
  '  | 当前有几个进行中的项目 | 1 个（RUN），并列出该项目完整摘要 | ✅ |',
  '  | 合同金额合计 | ¥37,256,300（共 1 份合同），**并援引合同原文说明"与系统登记金额一致"** | ✅ |',
  '',
  '  第三问是这次改造的价值证明：**数据（stats）+ 附件（原文）在同一答案里互证**，正是用户要的"综合数据库与附件"。',
  '- **回归**：39 题全绿——recall@5 1.000、答案命中 1.000、拒答 1.000、陷阱 1.000、引用准确率 1.000，MRR 0.895。',
  '- **提交**：见下方哈希回填',
  ''
].join('\n');
s = s.slice(0, k + dAnchor.length) + detail + '\n' + s.slice(k + dAnchor.length);
fs.writeFileSync(f, s);
console.log('inserted');
