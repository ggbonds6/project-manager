# 脚本与操作清单（唯一入口）

> **本文件是仓库里所有脚本的唯一索引。** 先看 §1 场景速查，再按需查后面分组明细。
> 维护约定见 §7：**新增/删除脚本必须同步本文件**，否则视为未完成。

---

## 0. 环境与通用约定

### 0.1 脚本分布（为什么不在一个目录）

| 目录 | 职责 | 谁执行 |
| --- | --- | --- |
| `scripts/` | 开发机工具：发版打包、演示数据、数据库手工查改；另含随发布包下发的**服务器唯一入口** `pm.sh`（本机不跑） | 开发机（仓库根） |
| `deploy/windows/` | **源码模式**启动/停止前后端（本地开发） | 开发机 |
| `deploy/docker/` | **镜像模式**部署资产（Dockerfile + compose） | 开发机构建、服务器运行 |
| `ai-backend/scripts/` | AI 能力服务的质量门与端到端验收 | 开发机（AI 模块根） |
| `local/`（**已 gitignore**） | 两个**本机启动助手**（`start-project-local.cmd` / `stop-project-local.cmd`，双击可用）。⚠️ **密钥类一律放仓库外**：数据库导出与口令清单在 `E:\env\pm-local\export\` | 本机 |
| 根目录 `start-dev.cmd` / `stop-dev.cmd` | 一键启动/停止的**通用入口**（转发到 `deploy/windows/`） | 开发机（双击即用） |

> 生产服务器上**只有 `pm.sh` + 两个运行目录**（部署根 `pm/`：`main/` = 主系统、`ai/` = AI 能力服务，
> 各自只要 `docker-compose.yml` + `.env`）——服务器不存源码，也不需要本目录其他任何脚本。详见 §4.1。

### 0.2 Shell 要求（**先看这条，否则会白折腾**）

| 扩展名 | 需要什么 | 本机现状（实测） |
| --- | --- | --- |
| `.cmd` / `.bat` | Windows 原生，双击或 cmd 直接跑 | ✅ 可用 |
| `.ps1` | Windows 原生（PowerShell）。**5.1 与 7 都能跑**：本机默认壳是 Windows PowerShell 5.1，`pwsh` 7 也已装 | ✅ 可用，但**本机默认策略会拦**——见下方"执行策略" |
| `.sh` | **Git Bash 或 WSL**（本项目的 `.sh` 是 bash 脚本） | ⚠️ **本机没有 Git Bash**（PATH 上的 `bash` 只是 WSL 桩）。开发机脚本**已全部改为 `.ps1`**；**仓库里只剩 `scripts/pm.sh` 一个 `.sh`——主系统与 AI 能力服务共用的服务器唯一入口**，它随发布包放到服务器部署根目录 `pm/` 下、只在 Linux 服务器运行，本机不需要跑它（想在 Windows 上查它的语法，用**容器里的 bash**：`docker run --rm -v "$PWD:/w" -w /w eclipse-temurin:17-jre bash -n scripts/pm.sh`） |
| `.mjs` | Node.js 18+ | ✅ 可用（用 `node xxx.mjs`；PowerShell 里若 `npm` 被策略拦，用 `npm.cmd`） |

**结论（本机 Windows 开发）**：
- 能用：全部 `.cmd`、`.ps1`（5.1 或 7）、`.mjs`；开发机脚本**已经没有 `.sh`**（唯一例外见上表）；
- 写 `.ps1` 时**避开 pwsh 7 独有语法**（`??`、三元 `? :`、`-Parallel`、`Invoke-RestMethod -Form`），否则 5.1 下会失败；
  唯一必须用 `pwsh -File`（7）跑的是 `ai-backend/scripts/verify-e2e.ps1`（它用了 `-Form`）；
- `scripts/*.ps1` 文件是 **UTF-8 带 BOM**：5.1 对无 BOM 的 UTF-8 脚本会按 ANSI(GBK) 解析，中文直接变乱码。
  ⚠️ **BOM 是刻意的，不要"顺手"改成无 BOM**：实测（PS 5.1 与 7 各跑一遍）无 BOM 时中文字面量在**解析期**就坏掉
  （`'中文：已就绪'` → `'涓枃锛氬凡灏辩华'`），加 BOM 后 5.1 与 7 都正确 —— 也就是
  **「无 BOM + 中文 + 5.1 可跑」三者不可兼得**；真要取掉 BOM，只能同时放弃 5.1 或删掉脚本里的中文。
  新建 `.ps1` 请照抄现有文件的编码（编辑器里选「UTF-8 with BOM / 带 BOM 的 UTF-8」）。
- **执行策略（第一次跑 `.ps1` 必踩）**：常见报错 `无法加载文件 …\.ps1，因为在此系统上禁止运行脚本`（`PSSecurityException`）。
  根因：本机 **5 个作用域（MachinePolicy/UserPolicy/Process/CurrentUser/LocalMachine）全是 `Undefined`**，
  Windows 客户端在此情况下**默认即 `Restricted`**（`Get-ExecutionPolicy` 会告诉你 `Restricted`）——不是脚本有问题。
  两种修法，任选一种：
  1. **一次性持久修（推荐，只影响当前用户）**：`Set-ExecutionPolicy -Scope CurrentUser RemoteSigned`
     —— 本仓库脚本**没有 Zone.Identifier 网络锁定标记**（直接 git clone / 本地文件），`RemoteSigned` 下可正常执行；
     想还原就 `Set-ExecutionPolicy -Scope CurrentUser Undefined`。
  2. **免副作用（不改机器策略，每次带上）**：`powershell -ExecutionPolicy Bypass -File scripts\make-release.ps1 <版本>`
     —— 已实测 PS 5.1 与 7 都能加载；`.cmd` 里也可以这么调。
- ⚠️ **写 `.ps1` 的硬约定：用 .NET API 处理相对路径前，必须同步"进程当前目录"**。
  PowerShell 有**两套**当前目录：`$PWD`（`Set-Location` 改的是它，cmdlet 与外部程序按它解析）与
  .NET 的 `[System.IO.Directory]::GetCurrentDirectory()`（`[System.IO.File]::Create/ReadAllText` 等**按它解析**），
  **`Set-Location` 不会同步后者**。踩过的坑：`make-release.ps1` 从"主目录启动的 PowerShell 里 `cd` 进仓库"调用时，
  `New-Item` 按 `$PWD` 在仓库下建好了 `dist\…`，而 `[System.IO.File]::Create($tarGz)` 去 `C:\Users\<你>\dist\…` 找 →
  报 `未能找到路径 …\dist\… 的一部分`。**修法（脚本开头三行，三个脚本已统一）**：
  ```powershell
  $repoRoot = Split-Path -Parent $PSScriptRoot
  Set-Location -LiteralPath $repoRoot
  [System.IO.Directory]::SetCurrentDirectory($repoRoot)   # ★ 关键这一行
  ```
  好处不只是修 bug：脚本从此**可以从任何目录调用**，不再要求"必须先 cd 到仓库根"。

### 0.3 四条硬约定（已写入团队协作记忆）

1. 🚫 **不主动重建镜像**：`dev-reload.ps1` / `make-release.ps1` 耗时且会重启容器 —— **需要时先问**。
2. 🚫 **不为前端改动起浏览器**（也不要为此装浏览器自动化）：前端做到「类型检查 + 构建 + 数据/接口核对」即收尾，
   交互效果由用户刷新页面确认。
3. 🚫 **`demo-reset.sql` 只允许用于开发机/演示环境**：它**物理删除**演示数据（含附件元数据），生产环境走保留策略。
4. 🚫 **本地不要上传附件**（`app.storage.type=local` 时）。库是**共享**的（开发机连的就是生产崖山库），
   而 `local` 存储的附件字节**只写在你这台机器的磁盘上** ⇒ 你在本地传的附件，到服务器上必然"附件文件缺失"
   （历史事故：**412 条孤儿附件**，服务器点预览/下载一律 404「附件文件缺失」）。
   - **只验证 CRUD / 文档 / 脚本**：别在界面里传附件。要看附件效果，用 `seed-attachments.mjs` 在**目标环境**
     灌（它造的是元数据 + 可预览样例），或干脆只在独立库上传。
   - **确实要本地真跑上传**（验证大文件、后台上传进度、预览矩阵）：**必须用独立库**——
     `YASHAN_DB` / 连接参数指向你自己的一套 schema（别连 `PM`），用完把 `UPLOAD_DIR`（默认 `backend/uploads`）
     和库里那批附件一起清掉（`demo-reset.sql` + 删目录）。
   - **判断口诀**：**"共享库 + local 存储 ⇒ 别传附件；要传就换独立库"**。
   - 已落地的护栏：附件中心/阶段卡片/合同与付款附件的列表会批量探测"当前存储里读不读得到"，
     读不到的标 **「本地附件·当前存储不可读」**，点预览/下载只给说明、不发请求
     （接口 `GET /api/attachments/availability`，见 `docs/附件与预览方案.md` §6）。

---

## 1. 场景速查（最常用的一张表）

> 下表的 `.\scripts\*.ps1` 都是**本机 Windows 原生用法**（Windows PowerShell 5.1 或 `pwsh` 7 都能跑），**不需要 Git Bash**；
> 若执行策略为 Restricted，改用 `powershell -ExecutionPolicy Bypass -File scripts\xxx.ps1`。
> 只有服务器上的 `pm.sh`（主系统 + AI 能力服务共用入口）仍用 bash（它只在 Linux 服务器运行）。

| 我要做什么 | 命令 | Shell | 说明 |
| --- | --- | --- | --- |
| 起本地开发环境（前后端源码模式） | `start-dev.cmd`（或 `deploy\windows\start-dev.cmd`） | cmd | 后端 :8180（脚本用 `SERVER_PORT` 覆盖；容器内部仍是 8080）、前端 :5173（`--host` 支持局域网） |
| 停本地开发环境 | `stop-dev.cmd` | cmd | 按端口停 8180/5173；**不碰外部崖山库** |
| 起 AI 能力服务（本地） | `cd ai-backend && mvn -B -DskipTests package`<br>`java -jar target/pm-ai-backend-1.0.0-SNAPSHOT.jar` | cmd | 默认 :8100；本地调试常用 `--server.port=8101` 避开占用；凭据放 `ai-backend/.env` |
| AI 服务质量门（编译 + 单测） | `cd ai-backend && scripts\check.cmd`（或 `mvn -B test`） | cmd | 当前基线 **129 用例**（v1.1.0 起） |
| AI 服务端到端验收（真实平台网关） | `pwsh -File ai-backend\scripts\verify-e2e.ps1` | pwsh 7 | 自动起服务→自检→平台 OCR→抽取→上传任务→问答，并打印 Python 基线对比 |
| 灌演示数据 | `node scripts/seed-demo.mjs` → `node scripts/seed-attachments.mjs` | Node | 默认打 `http://127.0.0.1:8088`（Docker 前端端口） |
| **改完文档后做体检**（建议每次提交前） | `node scripts/check-docs.mjs` | Node | 查五类问题：表格内空行断表、单元格裸竖线、本地链接失效、ITERATION 总表与明细不一致、**明细段跑出「各迭代明细」或与总表顺序不一致** |
| **AI 问答冒烟评测**（结构化问答验收量尺） | `node scripts/eval-ai.mjs --set eval/smoke-30.json --dry`（真值核对加 `--list-truth`；真实问答再去掉 `--dry` 并给 `--token`/`PM_TOKEN`） | Node | 默认 `--dry` 只做数据集体检、**不发请求**（质量门）；`--list-truth` 只连主系统**页面接口**算并打印每题真值（**不需要 AI 服务**，用于自证"真值==页面所见"），`--write-truth` 另写 `eval/truth-snapshot.json` 供漂移检测；非 dry 逐题打 `/api/ai/chat`，按页面接口现场算出的真值判定，输出数字一致率/引用命中率/工具选择正确率/拒答正确率/平均耗时（给 `--scope-token` 时另报"两条路径口径一致率"）+ `eval/report-<时间戳>.json`；详见 [`eval/README.md`](../eval/README.md) |
| **AI 附件解析全流程真机回归** | `node scripts/ai-flow-e2e.mjs --base http://<主机>:8180 --project 66 --file "ai-backend/work/samples/合成样本3-支付报销单(扫描件表格).pdf" --question "..."` | Node | 真实上传 → 五阶段 → 切片 → 文档库 → 问答 → 引用回指**本附件** → 附件维度不串；`--attachment <id>` 可直接续跑已解析的附件（不重复上传）；**默认跑完自动删附件**（级联清 AI 文档/索引/向量），`--keep` 才保留。⚠️ 写操作、只对测试/演示环境跑（见 §2.5） |
| 从干净基线灌演示数据 | `.\scripts\db-sql.ps1 scripts/demo-reset.sql` → 上面两步 | PowerShell | 物理清空后重灌（见 §2.2） |
| 手工查/改数据库 | `.\scripts\db-sql.ps1 <sql文件>` | PowerShell | 无需 yasql 客户端，口令不落盘 |
| 本地测试部署（镜像模式，前后端） | `deploy\docker\` 下按 `deploy/README.md` §2 | cmd | 本机 Docker Desktop；前端对外端口见 `.env` 的 `WEB_PORT`（本机约定 8088） |
| 本地测试部署（AI 服务） | `docker compose -f ai-backend/docker-compose.yml up -d --build`（等价脚本：`.\scripts\dev-reload.ps1 -Project ai`） | cmd / PowerShell | 镜像 `pm-ai-backend:local`，卷 `./work:/app/work` |
| 迭代自测（改完代码重建镜像） | 主系统：`.\scripts\dev-reload.ps1 [all\|backend\|frontend]`<br>AI 服务：`.\scripts\dev-reload.ps1 -Project ai` | PowerShell | **按需执行，不主动跑**（约定 ①） |
| 发版打包（主系统，两个镜像都重建） | `.\scripts\make-release.ps1 v3.x.y` | PowerShell | 产出 `dist/pm-release-v3.x.y/`（镜像 + compose + `.env.example`；**不含 pm.sh**） |
| 打包部署工具（独立） | `.\scripts\make-release.ps1 -Project tools` | PowerShell | 产出 `dist/pm-tools/`（pm.sh + 部署说明，无版本号；应用包不再带 pm.sh） |
| 发版打包（主系统，**只重建改动的那一端**） | `.\scripts\make-release.ps1 v3.x.y -Only backend`<br>`.\scripts\make-release.ps1 v3.x.y -Only frontend -ReuseTag v3.x.x` | PowerShell | 没改动的那一端用 `docker tag` 复用本机已有镜像；**发布包内容与完整构建完全一致**；与 `SKIP_BUILD=1` 互斥（详见 §2.1） |
| 发版打包（AI 能力服务，**独立发版**） | `.\scripts\make-release.ps1 v1.x.y -Project ai` | PowerShell | 产出 `dist/pm-ai-release-v1.x.y/`（AI 镜像 + compose + `.env.example` + AI 部署步骤；不含主系统的任何文件） |
| 服务器首次部署 | `bash pm.sh start`（或按 `docs/部署与发布全流程手册.md` §3~§5 手工） | 服务器 bash | 部署根 `pm/` 下放 `pm.sh`，`main/`、`ai/` 各放 `docker-compose.yml` + `.env`；详见 §4.1 |
| 服务器升级（主系统） | `bash pm.sh upgrade main main/releases/pm-images-aarch64-v3.x.y.tar.gz` | 服务器 bash | 自动 `docker load` + 切 `.env` 的 `IMAGE_TAG` + `up -d` + 健康检查 |
| 服务器升级（AI 能力服务） | `bash pm.sh upgrade ai ai/releases/pm-ai-images-aarch64-v1.x.y.tar.gz` | 服务器 bash | 同上，键名换成 `AI_IMAGE_TAG`；AI 独立发版 |
| **一键发布（开发机→服务器）** | `.\scripts\deploy.ps1 v3.x.y -AiVersion v1.x.y -Server lhim@<服务器>` | PowerShell 7 | 上传 → 远端 `pm.sh upgrade`（含 `.env` 自动合并）→ 状态 → 拉日志；`-Project ai` 发 AI，`-Follow` 持续跟日志 |
| **菜单式发布（Windows）** | `pwsh -NoProfile -File .\scripts\pm.ps1` | PowerShell 7 | 逐项选：构建/上传/升级/日志/回滚/一键；目标与版本记在 `.workbuddy/deploy-config.json`（不含密钥） |
| **服务器菜单 / 回滚** | `bash pm.sh menu` / `bash pm.sh rollback main --to v3.7.3` / `bash pm.sh history main` | 服务器 bash | 回滚 = 切回该版本镜像 + 恢复该版本当时的 `.env` 快照 + 重启；每次 upgrade 自动留痕 |
| 预览 `.env` 会怎么变 | `bash pm.sh env-merge main --dry-run`（服务器） | 服务器 bash | 只打印"新增/更新/保留"，不写文件、不打印密钥 |
| **首次配 SSH 免密**（一次；内网 **522** 端口） | cmd：`type "%USERPROFILE%\.ssh\id_ed25519.pub" \| ssh -p 522 <user>@<host> "…authorized_keys…"` → `ssh -p 522 -o BatchMode=yes <user>@<host> "echo ok"` | cmd / PowerShell 7 | `ssh` 用小写 `-p 522`、`scp` 用**大写 `-P 522`**；cmd 用 `%USERPROFILE%`，pwsh 用 `$env:USERPROFILE`；两台 86/87 装同一把公钥、**不用重新生成**；配完 `pm.ps1 -Action doctor -Port 522` 自检（实测 SSH/SCP/远端 docker） |
| **服务端 `./pm.sh` 报 Permission denied** | `chmod 755 ./pm.sh`（或统一用 `bash pm.sh <子命令>`） | 服务器 bash | 不是旧版，是 Windows 打包/scp 丢了执行位；`bash pm.sh version` 可自证版本与权限；发布工具上传后已自动 `chmod 755` |
| **多台服务器 / 端口不同** | `-Server "lhim@10.254.208.86:522, lhim@10.254.208.87:22"` 或菜单 8 逗号分隔 + `-Port 522` | PowerShell 7 | 每台可带 `:端口` 覆盖全局；发布逐台串行，回滚会先让你选一台 |
| 服务器重启/查看 | `bash pm.sh status` / `bash pm.sh restart` / `bash pm.sh logs ai` | 服务器 bash | 也可手工 `docker compose -f main/docker-compose.yml ps`；详见 §4.1 |
| 回滚 | `bash pm.sh upgrade main <上一版本的镜像包>`（或手改 `.env` 的 `IMAGE_TAG` → `bash pm.sh restart main`） | 服务器 bash | 镜像仍在本地则秒回滚；升级前的 `.env` 已自动备份为 `.env.bak` |

---

## 2. 开发机脚本（`scripts/`）

### 2.1 发版与部署

| 脚本 | 用途 | 用法 |
| --- | --- | --- |
| `make-release.ps1` | **一键发版**（主系统 / AI 能力服务两套发布物）：构建镜像 → `docker save` → 产出发布目录（镜像包 + compose + `.env.example` + 部署步骤） | 主系统：`.\scripts\make-release.ps1 v3.5.0`；只重建改动的一端：`.\scripts\make-release.ps1 v3.6.2 -Only backend`；镜像已存在只重打包：`$env:SKIP_BUILD='1'; .\scripts\make-release.ps1 v3.5.0`；AI 服务：`.\scripts\make-release.ps1 v1.0.0 -Project ai` |
| `dev-reload.ps1` | **开发机一键重建**：重建镜像 + 重启 + 轮询健康检查（不产发布包） | 主系统：`.\scripts\dev-reload.ps1 all\|backend\|frontend`；AI 服务：`.\scripts\dev-reload.ps1 -Project ai` |
| `deploy.ps1` | **一键发布上服务器**（`pm.ps1` 的快捷封装）：scp 发布包 → 远端 `pm.sh upgrade`（自动合并 `.env`、load、切 tag、健康检查）→ 打印状态 → 拉回启动日志（`-Follow` 持续跟踪） | `.\scripts\deploy.ps1 v3.7.5 -AiVersion v1.2.5 -Port 522 -Server "lhim@10.254.208.86, lhim@10.254.208.87"`；单台：`-Server lhim@10.254.208.87`；AI：`-Project ai`；跳过上传：`-SkipUpload`；端口/私钥：`-Port` / `-IdentityFile` |
| `pm.ps1` | **统一发布入口（菜单 + 单步）**：构建 / 上传 / 升级 / 日志 / 回滚 / 一键；要求 PowerShell 7。**版本默认自动检测** `dist` 下最新的 `pm-release-*` / `pm-ai-release-*`，不用手填 | `pwsh -NoProfile -File .\scripts\pm.ps1`；脚本化：`-Action all -Server ...`（版本自动）；锁定版本：`-Version v3.7.5 -AiVersion v1.2.5`；工具包放在 `<仓库>\dist\pm-tools\win` 时**构建照常可用**（自动跳过工具包自刷新），拷到仓库外才提示回仓库 |
| `pm.cmd` / `deploy.cmd` | **双击入口**（推荐给不常用终端的人）：自动找 PowerShell 7 运行对应 `.ps1`，结束时 `pause`（窗口不闪退）；没装 pwsh 时给出安装命令 | 双击即可；也可 `pm.cmd -Action deploy ...`（带参数时不暂停） |
| `lib/Pm.Tools.ps1`、`lib/Pm.Actions.ps1` | 上面两个脚本的**公共层与原子动作**（ssh/scp 安全参数、脱敏、配置、构建/上传/升级/日志/回滚）。新增动作放这里，不要在入口脚本里写第二套 | 被 `pm.ps1` / `deploy.ps1` 点源加载，不单独执行 |

**`make-release.ps1` 参数表**（两套发布物统一的开关，`-Project` 决定产出哪一套）：

| 参数 | 取值 | 默认 | 说明 |
| --- | --- | --- | --- |
| `<版本>`（位置 0） | 如 `v3.6.2` / `v1.0.0` | 必填 | 决定镜像 tag 与发布目录名；缺省时打印用法并退出 1 |
| `[平台]`（位置 1） | `linux/arm64` \| `linux/amd64` | `linux/arm64` | 决定镜像包名里的 `aarch64` / `x86_64`；**必须与目标服务器架构一致**（混架构会 `exec format error`） |
| `-Project` | `main` \| `ai` | `main` | `main`=主系统发布包，`ai`=AI 能力服务发布包；**两者发布物互不包含** |
| `-Only` | `backend` \| `frontend` \| `both` | `both` | **仅主系统**：只重建一端，另一端 `docker tag` 复用本机镜像（省一半构建时间） |
| `-ReuseTag` | 如 `v3.6.1` | 空 | **仅配合 `-Only`**：显式指定复用来源；不给则自动挑本机最新 tag 并**打印实际来源** |
| 环境变量 `SKIP_BUILD=1` | `0` / `1` | 空 | 完全跳过构建，只重打包本机已存在的同版本镜像 |

**产出与内容**：

| 命令 | 产出目录 | 内容 |
| --- | --- | --- |
| `make-release.ps1 <版本>` | `dist/pm-release-<版本>/` | `main/` 下：`pm-images-<arch>-<版本>.tar.gz`（**backend + frontend 两个镜像**）、`docker-compose.yml`、`.env.example`（预填 `IMAGE_TAG`）、`服务器部署步骤.txt`。**不含 pm.sh**（由工具包提供） |
| `make-release.ps1 <版本> -Project ai` | `dist/pm-ai-release-<版本>/` | `ai/` 下：`pm-ai-images-<arch>-<版本>.tar.gz`（只有 AI 镜像）、`docker-compose.yml`（← `ai-backend/docker-compose.deploy.yml`，**包内已改名，服务器不用再 mv**）、`.env.example`（预填 `AI_IMAGE_TAG`）、`服务器部署步骤-ai.txt`。**不含 pm.sh** |
| `make-release.ps1 -Project tools` | `dist/pm-tools/` | `pm.sh`（**服务器唯一入口**）+ `win/{pm.ps1, deploy.ps1, lib/*.ps1}`（**Windows 端，可在没有仓库的机器上跑**）+ `部署说明.txt`；固定目录、无版本号，工具升级单独重传 |

> **退出码约定**：参数非法或语义冲突 = **2**（例：`-Only` 配 `-Project ai`、`-Only` 配 `SKIP_BUILD=1`、`-ReuseTag` 没配 `-Only`、平台写法不支持）；缺文件 / 本机缺镜像 = **1**；构建失败 = 透传 docker 的退出码。
> **`-Only` 的语义**：只省掉「没改动那一端」的构建时间，**发布包内容与默认行为完全一致**（包里仍是两个镜像、同一个 `<版本>` tag，服务器端零额外操作）。
> 复用来的镜像会先做**架构校验**（与 `[平台]` 不一致立即报错），并打印实际来源（例：`复用镜像：pm-frontend:v3.6.1  →（docker tag）→  pm-frontend:v3.6.2`）；一个可复用的 tag 都没有时报错并提示「先完整构建一次，或用 `-ReuseTag` 指定」；且**来源校验在构建之前**完成——`-ReuseTag` 写错会立刻退出，不会白等一轮构建。
> **AI 发布包不含**主系统的 `docker-compose.yml`/`.env.example`，也不含主系统镜像；同理主系统发布包不含 AI 镜像（见部署手册 §8）。
> **`pm.sh` 已经从应用包中剥离**，由 `dist/pm-tools/` 单独分发：服务器部署根下只保留一份，
> 不会出现"主系统包的 pm.sh 覆盖 AI 包的"。**首次部署顺序：先传工具包 → 再传应用包**；
> 之后应用发版不用重传工具（除非 `pm.sh` 本身改了）。**服务器上的最终布局**（`pm/main/`、`pm/ai/`，各含 `releases/`）见 §4.1。

### 2.2 演示数据

| 脚本 | 用途 | 用法 |
| --- | --- | --- |
| `seed-demo.mjs` | 演示数据主脚本：父子项目、每核算单元 2~5 份合同（施工主合同 / 监理 / 第三方测评 / 预算编制 / 方案评估）、主合同 5 个付款里程碑（30/40/20/7/3，含部分付款差额）、项目分工（HW/SW 模板） | `node scripts/seed-demo.mjs [baseUrl]` |
| `seed-attachments.mjs` | 三类附件（阶段 / 合同 / 付款凭证），走真实上传接口；**故意让约 2/5 的已付款少传一类凭证**，用于验证「报销缺件提醒」 | `node scripts/seed-attachments.mjs [baseUrl]` |
| `demo-ai-conversations.sql` | **AI 会话（V20）演示数据**：3 个带 `conversation_id` 的多轮会话。⚠️**金额是编的**（286.5 万），与项目 66 真实合同（3725.63 万 / 已付 0）矛盾——**不要在真实项目库里灌**，演示请改用真实问答生成 | `.scriptsdb-sql.ps1 scripts/demo-ai-conversations.sql` |
| `cleanup-demo-ask-logs.sql` | **清掉编造的 AI 演示会话**（`conversation_id LIKE conv-demo-%`）。11-04 的 357 条评估跑批记录**不删**（真实问答/审计数据），只是没有会话归属 | `.scriptsdb-sql.ps1 scripts/cleanup-demo-ask-logs.sql` |
| `demo-phase-guides.sql` | 阶段说明 / 关键材料的演示文案（直接改库） | 用 `db-sql.ps1` 执行 |
| `demo-project-overviews.sql` | 项目概览（介绍 Markdown + 功能模块清单）演示内容 | 用 `db-sql.ps1` 执行 |
| `demo-reset.sql` | **物理**清空演示数据（解决逻辑删除导致的历史行堆积） | `.\scripts\db-sql.ps1 scripts/demo-reset.sql` |
| `reset-attachments.sql` | **只清附件链路**（`attachment` / 上传任务 / 解析任务 / 流水线阶段与产物 / 问答留痕 **物理删除**），并把"无合同关联却仍有合同额"的项目清零；**不动** 项目 / 子项目 / 合同 / 付款。⚠️ 执行前必须先逐个 `DELETE /api/ai/documents/{docId}`（否则 OS 切片失去 doc_id 定位），执行后清 AI 容器 `work/` 并重启 | `.\scripts\db-sql.ps1 scripts/reset-attachments.sql` |
| `fix-dangling-stages.sql` | **一次性修数**：把「任务已终态、阶段仍挂在 PENDING/RUNNING」的行收口为 SKIPPED（成因：`ai_pipeline_stage.output_digest` 超 500 字符导致阶段上报 500，见表 `v3.8.5`）。代码已修，本脚本只清历史残留 | `.\scripts\db-sql.ps1 scripts/fix-dangling-stages.sql` |

**推荐顺序**（要从干净基线开始时）：

```powershell
.\scripts\db-sql.ps1 scripts/demo-reset.sql   # ① 物理清空（可选，仅开发/演示环境）
node scripts/seed-demo.mjs                      # ② 项目 / 合同 / 付款 / 分工
node scripts/seed-attachments.mjs               # ③ 附件
.\scripts\db-sql.ps1 scripts/demo-ai-conversations.sql   # ④ AI 会话演示数据（等 ② 完成后执行，project_id 取自真实项目）
```

⚠️ 为什么需要 ①：`seed-demo.mjs` 走接口删项目，而本系统删除一律是**逻辑删除**（`deleted = 1`，审计留痕）。
反复重跑 seed 会让 `project` / `contract` 等表堆积历史行，直接翻库时容易误判"当前数据缺字段"——
排查时先按 `deleted = 0` 过滤。

### 2.3 数据库工具（开发机手工查/改库）

开发机通常**没有 yasql 客户端**，而迁移执行器只跑 `db/migration-yashan/`，所以手工操作走这一对：

| 文件 | 作用 |
| --- | --- |
| `db-sql.ps1` | 包装脚本：自动取连接信息（优先 `DB_URL/DB_USER/DB_PASSWORD` → 运行中的 `pm-backend` 容器环境变量 → `deploy/docker/.env`），再调用执行器；**口令不打印、不落盘** |
| `jdbc/RunSql.java` | 极简 JDBC 执行器（JDK 源码文件模式运行，无需 `javac`）；切句规则与 `YashanMigrationRunner` 一致；`SELECT` 打印表格 |

`demo-reset.sql` 清理范围：`project_contract` / `project_division` / `project_overview` / `project_phase` /
`attachment_upload_task` / `attachment` / `payment` / `contract` / `project`。
**保留**：`sys_user`、`dict_item`、`phase_tpl`、`phase_template`、`schema_version`；`operate_log` 默认保留。

> 附件**元数据**会被删，已落盘 / 已上 OBS 的**物理文件不会删**（变成无引用垃圾）。开发环境可接受，生产不要用。

---

### 2.4 文档体检（`check-docs.mjs`）

整理文档时踩过的两类坑**都会静默把表格渲染打断**，所以固化成工具，提交前跑一次（在仓库根执行）：

```bash
node scripts/check-docs.mjs          # 有问题时退出码 1，可直接放进 CI/提交前钩子
```

| 检查项 | 为什么 |
| --- | --- |
| 表格内空行 | Markdown 里**空行即结束表格**，后面的行会渲染成普通段落（曾把 ITERATION 最新两行踢出表格） |
| 单元格裸竖线 | 未转义的 `\|` 会被当成多一列，必须写成 `\|`（例如 `` `local\|obs` ``） |
| 本地链接失效 | 只查相对路径链接（http/mailto/锚点跳过），防止文档核减后留下断链 |
| ITERATION 一致性 | 「迭代总表」数据行数必须等于「各迭代明细」段数（仓库硬约定） |
| ITERATION 结构 | 明细段必须**落在「各迭代明细」章内**且与总表**同序**。只数行数查不出"19 段明细被插到总表之前"这类错乱（2026-11-05 实际发生过，行数照样对得上） |

---

### 2.5 AI 链路回归（两个视角，别只跑一个）

| 脚本 | 扮演谁 | 验的是 | 用法 |
| --- | --- | --- | --- |
| `pipeline-demo.mjs` | **AI 服务**（带 `X-AI-Service-Token`） | **写入契约**：五阶段 + 五类产物能否按契约写进主系统、并置为 DONE。⚠️ 需 `--token`（`AI_SERVICE_TOKEN`），会给选中 run 追加阶段行/产物行 | `node scripts/pipeline-demo.mjs --dry` → 去掉 `--dry` 并给 `--base/--user/--pass/--token [--task-id N]` |
| `ai-flow-e2e.mjs` | **用户**（普通 JWT） | **业务闭环**：真实上传 → 真实 AI 解析（文本层/OCR）→ 切片 → 文档库 → 问答 → 引用回指**本附件那一页** → 同项目内不串。全程不伪造任何一步 | `node scripts/ai-flow-e2e.mjs --base <url> --project <id> --file <pdf> --question "<问题>" [--expect <子串>] [--attachment <id>] [--keep]` |

两者互补：`pipeline-demo` 证明"上报接口与产物结构没坏"（AI 侧改动能被它挡住）；
`ai-flow-e2e` 证明"用户真能用"（上传、OCR、向量、检索、引用、作用域任一处坏都过不了）。

⚠️ `ai-flow-e2e.mjs` 是**写操作**（真传一个附件、真跑两次问答），只对测试/演示环境跑；
跑完**默认清理**（删附件 → 级联删 AI 文档、OpenSearch 切片、向量、doc-meta）：测试脚本不允许在库里留数据；只有明确要留样本时才加 `--keep`。
⚠️ AI 服务**只解析 pdf 与图片**：`txt`/`csv` 会在 PARSE 阶段报"不支持的格式"，
所以素材请用 `ai-backend/work/samples/` 下的合成样本（`1` 电子版走文本层、`3` 扫描件走平台 OCR）。

---

## 3. AI 能力服务脚本（`ai-backend/scripts/`）

| 脚本 | 用途 | Shell | 用法 |
| --- | --- | --- | --- |
| `check.cmd` | **质量门（Windows 原生）**：`mvn test`（+ 可选打包） | cmd | `cd ai-backend && scripts\check.cmd [package]` |
| `check.sh` | 同上（Linux / Git Bash 版） | bash | `bash ai-backend/scripts/check.sh` |
| `verify-e2e.ps1` | **端到端验收**：起服务 → `/health` 三探测 → 平台 OCR → `/analyze` → `/upload-tasks` → `/chat`，并打印基线数字 | pwsh 7 | `pwsh -File ai-backend\scripts\verify-e2e.ps1 [-Port 8101] [-SkipBuild]` |

AI 服务的构建与发布（独立镜像、独立端口）见 [`docs/部署与发布全流程手册.md`](../docs/部署与发布全流程手册.md) §8。
**开发机侧的统一入口已补齐**（与主系统对等）：本地「重建 + 重启 + 健康检查」用 `.\scripts\dev-reload.ps1 -Project ai`，
出发布包用 `.\scripts\make-release.ps1 <版本> -Project ai`（产出 `dist/pm-ai-release-<版本>/`，见 §2.1）。
AI 分支的前置条件与主系统不同：`dev-reload.ps1 -Project ai` 要求 `ai-backend/.env` 已存在（缺了会指向 `.env.example` 与手册 §8.2），
端口从该 `.env` 的 `AI_PORT` 读（缺省 8100），健康检查探 `/health?with_ocr=false`。

---

## 4. 部署相关脚本与资产

| 位置 | 用途 |
| --- | --- |
| `deploy/windows/start-dev.cmd`、`stop-dev.cmd` | 源码模式启动/停止（本地开发）；根目录同名 `.cmd` 是通用入口 |
| `deploy/docker/Dockerfile.backend`、`Dockerfile.frontend` | 生产镜像（构建上下文＝仓库根） |
| `deploy/docker/docker-compose.deploy.yml` | **服务器用编排**：无 `build:` + `pull_policy: never`（发布包里改名为 `docker-compose.yml`） |
| `scripts/pm.sh`（由 `dist/pm-tools/` 单独分发 → 服务器部署根 `pm/` 下） | **主系统与 AI 能力服务共用的服务器唯一入口**：`start` / `stop` / `restart` / `status` / `logs` / `env-merge` / `upgrade` / `history` / `rollback` / `menu` / `version`（详见 §4.1） |
| `ai-backend/Dockerfile`、`ai-backend/docker-compose.yml`、`ai-backend/docker-compose.deploy.yml` | AI 服务镜像；本地编排（**含 `build:`**，上下文＝仓库根）；**服务器专用编排**（无 `build:` + `pull_policy: never`，发布包里改名为 `docker-compose.yml`）。AI 服务**独立发版**，不在主系统发布包内（出包见 §2.1 的 `-Project ai`） |

### 4.1 服务器唯一入口 `scripts/pm.sh`

**一个脚本管两个项目**：以前主系统与 AI 各有各的运行目录、各有各的升级脚本；现在两边的启停、状态、日志、升级
统一走 `pm.sh`，它按**脚本自身位置**推导部署根 `BASE`（绝不硬编码 `/home/lhim`），`main/`、`ai/` 是它的两个子目录。

```
<BASE>/                        # 部署根，例：/home/lhim/pm
├─ pm.sh                       # 发布包会把它放在这里
├─ main/                       # 主系统运行目录（dist 产出，服务器上无源码）
│  ├─ docker-compose.yml       # 服务器专用编排（无 build 段）
│  ├─ .env                     # IMAGE_TAG / WEB_PORT / YASHAN_* / AI_*
│  ├─ .env.example
│  ├─ 服务器部署步骤.txt
│  └─ releases/pm-images-aarch64-<版本>.tar.gz
└─ ai/                         # AI 能力服务运行目录（dist 产出，服务器上无源码）
   ├─ docker-compose.yml       # = ai-backend/docker-compose.deploy.yml 改名
   ├─ .env                     # AI_IMAGE_TAG / AI_PORT / AI_BIND_IP / LLM_API_KEY
   ├─ .env.example
   ├─ 服务器部署步骤-ai.txt
   └─ releases/pm-ai-images-aarch64-<版本>.tar.gz
```

| 命令 | 行为 |
| --- | --- |
| `bash pm.sh start [main\|ai\|all]` | 默认 `all`。**先起 ai 再起 main**（主系统的 AI 功能依赖它，先起可少一次"AI 服务不可用"）；每步 `up -d` 后做健康检查，最后打印访问地址与状态 |
| `bash pm.sh stop [main\|ai\|all]` | 默认 `all`，**反序**（先 main 再 ai，避免主系统还在跑时报假故障）；容器不存在时不算失败（幂等） |
| `bash pm.sh restart [main\|ai\|all]` | 等价 `stop` + `start` |
| `bash pm.sh status` | 两个工程的 `docker compose ps` + 各自健康探测结论（一句话"可用/不可用"）|
| `bash pm.sh logs <main\|ai> [服务名]` | 转发 `docker compose logs -f [服务名]`（额外参数原样转发）|
| `bash pm.sh upgrade <main\|ai> <镜像包>` | `docker load -i <包>` → 从包名解析版本 → 改对应 `.env` 的 tag（main=`IMAGE_TAG`，ai=`AI_IMAGE_TAG`）→ 备份 `.env.bak` → `up -d` → 健康检查 |
| `bash pm.sh <镜像包>` | 兼容旧习惯，等价 `upgrade main <镜像包>`；包名是 `pm-ai-images-*` 时**拒绝**并提示改用 `upgrade ai` |
| `bash pm.sh help` | 用法说明（无参数时也打印用法，但退出码 1）|

**几条实现约定（运维会踩到的点）**：

- ⚠️ **执行位**：`pm.sh` 从 Windows 打包 / `scp` 上传后常丢 `x` 位（`-rw-rw-rw-`），直接 `./pm.sh` 会报
  `Permission denied` —— **这不是旧版**。修一次：`chmod 755 ./pm.sh`；或始终用 `bash pm.sh <子命令>`
  （不依赖执行位，功能完全一样）。发布工具（`pm.ps1` 菜单 2 / `deploy.ps1`）上传后已自动执行
  `chmod 755 $RemoteRoot/pm.sh`。`bash pm.sh version` 会打印工具版本、路径与权限，用来确认"是不是旧版"
  （当前工具版本 **1.3.0**；v1.3.0 起菜单 8 先选工程（回车=全部按最新串行升级），单工程模式自动扫描该工程 releases/ 列表选包（回车=该工程最新），保留 m 手动输入，CLI upgrade 不变；启停/重启也加工程选择（回车=all））。非 22 端口的 SSH 见 §1 速查与部署手册 §4.2（`ssh -p 522` / `scp -P 522`）。
- **退出码**：`0` 成功 ｜ `1` 环境缺文件 / 镜像包不存在 / 健康检查失败 ｜ `2` 子命令或参数用法错误（与 `make-release.ps1` 的约定一致）。
  `status` 是纯查看命令，退出码恒为 `0`，结论在输出里。
- **版本解析**：main 认 `pm-images-<arch>-<版本>.tar.gz`，ai 认 `pm-ai-images-<arch>-<版本>.tar.gz`；
  解析不出就**不改 tag** 并明确提示（沿用旧脚本行为）；包名不规范时可显式覆盖：`VER=v3.6.3 bash pm.sh upgrade main <包>`。
  `docker load` 之后还会用 `docker image inspect` 确认 `pm-backend:<版本>` / `pm-ai-backend:<版本>` **真的在**，不在同样不改 tag。
- **改 `.env` 的手法**与旧脚本一致：读旧值（`grep '^KEY=' | head -1 | cut -d= -f2-`）→ `cp .env .env.bak` → `sed -i.bak` 替换（没有该行则追加）→ 打印 `旧 → 新`。
- **健康检查**用 `curl` 轮询（约 `3s × 20` ≈ 60s），失败会打印排查建议，不静默通过：
  main 探 `main/.env` 的 `WEB_PORT`（默认 8180）→ `http://127.0.0.1:<port>/api/health`
  （**只看 HTTP 码不够**：数据库不通时它也返回 200，body 里是 `db:"down: ..."`，脚本会连 body 一起看）；
  ai 探 `ai/.env` 的 `AI_PORT`（默认 8100）→ `http://127.0.0.1:<port>/health?with_ocr=false`。
- **.env 缺失**不会猜：直接给出 `cp .env.example .env && vi .env` 与必填项清单
  （main = `YASHAN_PASSWORD` / `JWT_SECRET` / OBS 五项；ai = `LLM_API_KEY` / `AI_IMAGE_TAG` / `AI_BIND_IP`）。
- **不做 `cd`**：所有 compose 调用都是 `docker compose --env-file <...> -f <绝对路径>`，所以从哪个目录调用、脚本放在哪都不影响结果（也不传 `-p`，让工程名与目录名一致，手工 `docker compose` 与 `pm.sh` 操作的是同一个工程）。
- ⚠️ **从旧布局迁移**（原来是 `pm/app`、`pm-ai/app`）时：容器名是固定的（`pm-backend`/`pm-frontend`/`pm-ai-backend`），
  换目录即换工程名，`up -d` 会报 `container name ... is already in use`。先清理旧容器再起：
  `docker rm -f pm-backend pm-frontend pm-ai-backend`（`pm.sh` 在启动失败时会提示这一条）。
- 只依赖 `bash 4+`（Linux 自带）、`docker` + `docker compose` v2、`curl`；**不依赖 `jq`**，不用 bash 5 独有语法。

---

## 5. 新增脚本时的约定

1. **同步本文档**：新增/改名/删除脚本必须在 §1 速查表与对应分组里补/改一行，保持"脚本与说明一致"；
2. 脚本头部写清 **用途 / 用法 / 前置条件**，并把踩过的坑写进注释；
3. 涉及数据库的：**不要把口令写进脚本**，走环境变量或 `.env`；
4. 涉及演示数据的：新功能要能被数据体现出来（见 [`README.md`](../README.md) 文档维护约定）；
5. **只提供 Windows 原生入口**：开发机脚本一律 `.cmd` / `.ps1`，**不要再新增 `.sh`**（本机没有 Git Bash，见 §0.2）；
   只有「随发布包下发、在 Linux 服务器上跑」的脚本才用 `.sh`（目前只有 `pm.sh`：主系统与 AI 能力服务共用的服务器入口）。
