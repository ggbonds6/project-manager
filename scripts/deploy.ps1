# ============================================================
# PM 一键发布（开发机 → 服务器）：上传发布包 → 远端合并 .env → 升级 → 健康检查 → 拉日志
#
# 用法（PowerShell，在仓库根或任意位置执行均可）：
#   .\scripts\deploy.ps1 v3.7.5 -Server lhim@10.254.208.87
#   .\scripts\deploy.ps1 v1.2.4 -Project ai -Server lhim@10.254.208.40
#   .\scripts\deploy.ps1 v3.7.5 -Project all -Server lhim@10.254.208.87 -Follow
#   .\scripts\deploy.ps1 v3.7.5 -Server ... -SkipUpload        # 只跑远端升级与日志（包已在服务器上）
#   .\scripts\deploy.ps1 v3.7.5 -Server ... -Tail 500         # 只打印最近 500 行日志（默认 200）
#
# ⚠️ 主系统与 AI 服务**不在同一台机器**时，不要用 -Project all（它只有一个 -Server）：
#    分两次执行 -Project main 与 -Project ai，各自的 -Server 指向对应服务器。
#
# 前置条件：
#   1) 已出包（.\scripts\make-release.ps1 <版本> [-Project ai]），本脚本只负责"送上去 + 跑起来"
#   2) 开发机能免密 ssh 到服务器（Windows 自带 OpenSSH；建议配好 ~/.ssh/config 或 ssh-copy-id）
#
# 远端会执行（与手工操作完全一致，不引入第二套流程）：
#   cd <RemoteRoot> && bash pm.sh upgrade <main|ai> <包内相对路径>
# pm.sh 里的 env-merge 会自动合并 .env：新增键补齐、没改过的默认值跟随、**密钥与自定义值永不覆盖**。
#
# 退出码：0 成功 ｜ 1 前置条件/上传/升级/健康检查失败
# ============================================================
param(
    [Parameter(Position = 0)][string]$Version,
    [ValidateSet('main', 'ai', 'all')][string]$Project = 'all',
    [string]$Server = '',
    [string]$RemoteRoot = '/home/lhim/pm',
    [int]$Port = 22,
    [string]$IdentityFile = '',
    [string]$Arch = 'aarch64',
    [switch]$SkipUpload,
    [switch]$Follow,
    [int]$Tail = 200
)

$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)

# ── 小工具 ────────────────────────────────────────────────────
function Fail([string]$Message) {
    Write-Host "[FAIL] $Message" -ForegroundColor Red
    exit 1
}
function Step([string]$No, [string]$Message) {
    Write-Host ""
    Write-Host "[$No] $Message" -ForegroundColor Cyan
}
function Info([string]$Message) { Write-Host "     $Message" }

# ⚠️ PowerShell 5.1 的坑：$ErrorActionPreference='Stop' 时，原生命令(stderr) + 2>&1
#    会被当成**终止性错误**（NativeCommandError），脚本还没来得及打印友好提示就挂了。
#    所以所有原生调用都包一层函数，函数内临时降为 Continue（与 scripts/db-sql.ps1 同一手法）。
function Invoke-Capture([string]$Exe, [string[]]$Arguments) {
    $ErrorActionPreference = 'Continue'
    $output = @(& $Exe @Arguments 2>&1)
    return [pscustomobject]@{ Output = $output; ExitCode = $LASTEXITCODE }
}
function Invoke-Stream([string]$Exe, [string[]]$Arguments) {
    $ErrorActionPreference = 'Continue'
    & $Exe @Arguments
    return $LASTEXITCODE
}

if ([string]::IsNullOrWhiteSpace($Version)) { Fail '缺少版本号（例：.\scripts\deploy.ps1 v3.7.5 -Server lhim@10.254.208.87）' }
if ([string]::IsNullOrWhiteSpace($Server)) { Fail '缺少 -Server（例：-Server lhim@10.254.208.87）' }

$root = Split-Path -Parent $PSScriptRoot

# ── ssh / scp 公共参数（端口非 22 时分别是 -p / -P，容易踩坑，这里统一） ──
$sshOpts = @('-o', 'ConnectTimeout=10')
$scpOpts = @('-o', 'ConnectTimeout=10')
if ($Port -ne 22) {
    $sshOpts += @('-p', "$Port")
    $scpOpts += @('-P', "$Port")
}
if (-not [string]::IsNullOrWhiteSpace($IdentityFile)) {
    $sshOpts += @('-i', $IdentityFile)
    $scpOpts += @('-i', $IdentityFile)
}

# ── 1) 解析目标与本地包 ────────────────────────────────────────
$targets = @()
if ($Project -eq 'all') { $targets = @('main', 'ai') } else { $targets = @($Project) }

$packages = @{}
foreach ($p in $targets) {
    if ($p -eq 'main') {
        $dir = Join-Path $root ("dist\pm-release-" + $Version)
        $tarRel = "main/releases/pm-images-$Arch-$Version.tar.gz"
        $hint = ''
    }
    else {
        $dir = Join-Path $root ("dist\pm-ai-release-" + $Version)
        $tarRel = "ai/releases/pm-ai-images-$Arch-$Version.tar.gz"
        $hint = ' -Project ai'
    }
    if (-not (Test-Path -LiteralPath $dir -PathType Container)) {
        Fail ("找不到发布目录：" + $dir + "`n       先出包： .\scripts\make-release.ps1 " + $Version + $hint)
    }
    $tarLocal = Join-Path $dir ($tarRel -replace '/', '\')
    if (-not (Test-Path -LiteralPath $tarLocal -PathType Leaf)) {
        Fail ("发布目录里没有镜像包：" + $tarLocal)
    }
    $packages[$p] = [pscustomobject]@{ Dir = $dir; TarRel = $tarRel }
}

# ── 2) 连通性与远端目录 ────────────────────────────────────────
Step '1/5' ("检查 SSH 连通性：" + $Server)
$probe = Invoke-Capture 'ssh' ($sshOpts + @($Server, 'echo PM_DEPLOY_OK'))
if ($probe.ExitCode -ne 0 -or (($probe.Output -join "`n") -notmatch 'PM_DEPLOY_OK')) {
    Fail ("SSH 连不上或未配免密登录：" + $Server + "`n       " + (($probe.Output -join ' ') -replace '\s+', ' '))
}
$mk = Invoke-Capture 'ssh' ($sshOpts + @($Server, ("mkdir -p '" + $RemoteRoot + "' && echo PM_MKDIR_OK")))
if ($mk.ExitCode -ne 0 -or (($mk.Output -join "`n") -notmatch 'PM_MKDIR_OK')) {
    Fail ("远端目录创建失败：" + $RemoteRoot + "`n       " + (($mk.Output -join ' ') -replace '\s+', ' '))
}
Info ("远端部署根：" + $RemoteRoot)

# ── 3) 上传（pm.sh + 工程目录；不删服务器上的旧 releases 与 .env） ──
if ($SkipUpload) {
    Step '2/5' '跳过上传（-SkipUpload）'
}
else {
    Step '2/5' ("上传发布包（" + ($targets -join ' + ') + "）")
    foreach ($p in $targets) {
        $dir = $packages[$p].Dir
        # 显式逐个 scp：不用通配符（Windows 下通配符由谁展开很容易踩坑）
        $code = Invoke-Stream 'scp' ($scpOpts + @('-r', (Join-Path $dir 'pm.sh'), ($Server + ':' + $RemoteRoot + '/')))
        if ($code -ne 0) { Fail ("上传 pm.sh 失败（" + $p + "）") }
        $code = Invoke-Stream 'scp' ($scpOpts + @('-r', (Join-Path $dir $p), ($Server + ':' + $RemoteRoot + '/')))
        if ($code -ne 0) { Fail ("上传 " + $p + " 目录失败") }
        Info ("已上传：" + $p + "/（含 .env.example 与 releases/ 里的镜像包）")
    }
}

# ── 4) 远端升级（pm.sh upgrade 内部：env-merge → load → 切 tag → up -d → 健康检查） ──
Step '3/5' '远端升级（.env 自动合并；密钥不会被覆盖）'
foreach ($p in $targets) {
    $tarRel = $packages[$p].TarRel
    Write-Host ("     → bash pm.sh upgrade " + $p + " " + $tarRel) -ForegroundColor DarkGray
    $code = Invoke-Stream 'ssh' ($sshOpts + @($Server, ("cd '" + $RemoteRoot + "' && bash pm.sh upgrade " + $p + " '" + $tarRel + "'")))
    if ($code -ne 0) {
        Write-Host ''
        Write-Host ("[FAIL] " + $p + " 升级失败；下面是最近 80 行日志：") -ForegroundColor Red
        $logs = Invoke-Capture 'ssh' ($sshOpts + @($Server, ("cd '" + $RemoteRoot + "' && docker compose --env-file " + $p + "/.env -f " + $p + "/docker-compose.yml logs --tail 80")))
        foreach ($line in $logs.Output) { Write-Host $line }
        exit 1
    }
}

# ── 5) 状态 + 日志 ─────────────────────────────────────────────
Step '4/5' '服务状态'
$null = Invoke-Stream 'ssh' ($sshOpts + @($Server, ("cd '" + $RemoteRoot + "' && bash pm.sh status")))

Step '5/5' '拉取启动日志'
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
foreach ($p in $targets) {
    $remoteCmd = "cd '" + $RemoteRoot + "' && docker compose --env-file " + $p + "/.env -f " + $p + "/docker-compose.yml logs --tail " + $Tail
    $logs = Invoke-Capture 'ssh' ($sshOpts + @($Server, $remoteCmd))
    Write-Host ("     ── " + $p + "（最近 " + $Tail + " 行）──") -ForegroundColor DarkGray
    foreach ($line in $logs.Output) { Write-Host $line }
    $logPath = Join-Path $root ('.workbuddy\deploy-logs-' + $p + '-' + $stamp + '.log')
    $logs.Output | Set-Content -LiteralPath $logPath -Encoding UTF8
    Info ("日志已保存：" + $logPath)
}

if ($Follow) {
    if ($targets.Count -gt 1) {
        Write-Host ''
        Write-Host '[WARN] -Follow 一次只能跟一个工程，本次跟 main；要看 AI 请加 -Project ai 再跑一次' -ForegroundColor Yellow
        $followProj = 'main'
    }
    else {
        $followProj = $targets[0]
    }
    Write-Host ''
    Write-Host ("[INFO] 开始跟踪 " + $followProj + " 日志（Ctrl-C 退出）") -ForegroundColor Cyan
    $null = Invoke-Stream 'ssh' (@('-t') + $sshOpts + @($Server, ("cd '" + $RemoteRoot + "' && bash pm.sh logs " + $followProj)))
}

Write-Host ''
Write-Host ("[OK] 发布完成：" + $Version + "（" + ($targets -join ' + ') + "）") -ForegroundColor Green
exit 0
