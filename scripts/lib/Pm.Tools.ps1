#requires -Version 7.0
# ============================================================
# Pm.Tools.ps1 —— 部署工具的公共层（被 pm.ps1 / deploy.ps1 点源加载）
#
# 只放"与业务无关"的东西：输出、交互、脱敏、ssh/scp 参数、路径与配置。
# 这里不出现任何具体动作（构建/上传/升级），那些在 Pm.Actions.ps1。
#
# 安全约定（改之前先读）：
#   1) ssh 一律 BatchMode=yes —— 只允许密钥/ssh-agent，脚本绝不弹密码、也不存密码；
#   2) 主机指纹 StrictHostKeyChecking=accept-new（首次自动记录，之后变更即拒绝）；
#   3) IdentityFile 存在时加 IdentitiesOnly=yes —— 避免 agent 里别的 key 被误用；
#   4) 所有要落盘/打印的远端输出都过 Protect-PmText 脱敏（sk-/password=/token= 等）；
#   5) 配置文件只存服务器地址与端口，**不存任何密钥**。
# ============================================================
Set-StrictMode -Version 3.0

# 脚本位置：
#   仓库内      → <repo>/scripts（同目录有 make-release.ps1）
#   部署工具包  → <repo>/dist/pm-tools/win（上溯三级即仓库根，构建照常可用）
#                被拷到仓库外时上溯不到仓库，构建会拒绝，上传/升级/回滚/日志仍可用
$script:PmHome = Split-Path -Parent $PSScriptRoot

function Get-PmRepoRoot {
    # ① 仓库内：<repo>/scripts（同目录有 make-release.ps1）
    if (Test-Path -LiteralPath (Join-Path $script:PmHome 'make-release.ps1') -PathType Leaf) {
        return (Split-Path -Parent $script:PmHome)
    }
    # ② 部署工具包：<repo>/dist/pm-tools/win → 上溯三级就是仓库根（dist 的上一级）。
    #    判据是"仓库根下确实有 scripts/make-release.ps1"，所以工具包被拷到仓库外时不会误判。
    $candidate = Split-Path -Parent (Split-Path -Parent (Split-Path -Parent $script:PmHome))
    if (-not [string]::IsNullOrWhiteSpace($candidate) -and
        (Test-Path -LiteralPath (Join-Path $candidate 'scripts\make-release.ps1') -PathType Leaf)) {
        return $candidate
    }
    return $null
}

# 当前是否运行在 <repo>/dist/pm-tools 下（用于"不要自己删自己"的判断）
function Test-PmInsideToolsPack {
    return ($script:PmHome -match '[\\/]pm-tools([\\/]|$)')
}

function Get-PmDistDir {
    if (-not [string]::IsNullOrWhiteSpace($env:PM_DIST_DIR)) { return $env:PM_DIST_DIR }
    $repo = Get-PmRepoRoot
    if ($repo) { return (Join-Path $repo 'dist') }
    # 工具包布局：<dist>/pm-tools/win → 发布包就在 <dist> 下
    $dist = Split-Path -Parent (Split-Path -Parent $script:PmHome)
    if (-not [string]::IsNullOrWhiteSpace($dist) -and (Test-Path -LiteralPath $dist -PathType Container)) {
        return $dist
    }
    return (Get-Location).Path
}

function Get-PmWorkDir {
    $repo = Get-PmRepoRoot
    if ($repo) { return (Join-Path $repo '.workbuddy') }
    return (Join-Path (Get-PmDistDir) '.pm-work')
}

function Get-PmRepoRootOrThrow {
    $repo = Get-PmRepoRoot
    if (-not $repo) {
        throw '找不到代码目录（工具包被拷到仓库外，上溯三级没有 scripts/make-release.ps1）：构建/出包请在仓库里执行；工具包仍可做上传、升级、回滚、日志'
    }
    return $repo
}

function Write-PmTitle([string]$Text) {
    Write-Host ''
    Write-Host $Text -ForegroundColor Cyan
}
function Write-PmStep([string]$No, [string]$Text) {
    Write-Host ''
    Write-Host "[$No] $Text" -ForegroundColor Cyan
}
function Write-PmInfo([string]$Text) { Write-Host "     $Text" }
function Write-PmOk([string]$Text) { Write-Host "[OK] $Text" -ForegroundColor Green }
function Write-PmWarn([string]$Text) { Write-Host "[WARN] $Text" -ForegroundColor Yellow }
function Write-PmFail([string]$Text) { Write-Host "[FAIL] $Text" -ForegroundColor Red }

# 脱敏：日志里可能带 sk-xxx / password=xxx / token=xxx，落盘与打印前都过一遍
function Protect-PmText([string]$Text) {
    if ([string]::IsNullOrEmpty($Text)) { return $Text }
    $t = [regex]::Replace($Text, '(?i)(sk-[A-Za-z0-9_\-]{6,})', 'sk-***')
    $t = [regex]::Replace($t, '(?i)((?:password|passwd|secret|token|api[_-]?key|access[_-]?key)\s*[=:]\s*)(\S+)', '$1***')
    return $t
}

function Read-PmChoice([string]$Prompt, [string[]]$Allowed) {
    while ($true) {
        $v = Read-Host $Prompt
        if ($null -eq $v) { return $null }
        $v = $v.Trim()
        if ($Allowed -contains $v) { return $v }
        Write-PmWarn ("无效输入：" + $v + "（可选：" + ($Allowed -join ' / ') + "）")
    }
}

function Confirm-Pm([string]$Question) {
    $ans = Read-Host ($Question + ' (y/N)')
    if ($null -eq $ans) { return $false }
    return ($ans.Trim() -match '^(y|Y|yes|YES)$')
}

function Pause-Pm {
    $null = Read-Host '按回车返回菜单'
}

# 多台服务器：菜单/参数里用逗号或分号分隔（如 "lhim@10.254.208.86, lhim@10.254.208.87"）
# 拆分多台服务器（逗号/分号/空白都算分隔）。★调用方务必用 @() 包住：
# 空输入时本函数返回 @()，但 PowerShell 会把空数组展开成 $null，$x.Count 在 StrictMode 下会报错。
function Split-PmServers([string]$Text) {
    if ([string]::IsNullOrWhiteSpace($Text)) { return @() }
    return @($Text -split '[,;\s]+' | Where-Object { -not [string]::IsNullOrWhiteSpace($_) })
}

function New-PmTarget {
    param(
        [string]$Server,
        [string]$RemoteRoot = '/home/lhim/pm',
        [int]$Port = 522,   # 内网 SSH 是 522，不是 22；显式传 22 可回到标准端口
        [string]$IdentityFile = '',
        [string]$Arch = 'aarch64'
    )
    if ([string]::IsNullOrWhiteSpace($Server)) {
        throw '缺少服务器地址（形如 lhim@10.254.208.86:522 或 lhim@10.254.208.87）'
    }
    # 每台服务器可以单独带端口：'lhim@10.254.208.86:522' 覆盖全局 -Port。
    # 这样 86 用 522、87 用 22 也能一条配置同时发布；不带端口时用全局 Port（菜单 8 / -Port）。
    $hostPart = $Server.Trim()
    $portPart = $Port
    if ($hostPart -match '^(.+):(\d{1,5})$') {
        $hostPart = $Matches[1]
        $portPart = [int]$Matches[2]
        if ($portPart -lt 1 -or $portPart -gt 65535) {
            throw ("服务器 " + $Server + " 的端口不合法（1~65535）")
        }
    }
    return [pscustomobject]@{
        Server       = $hostPart
        RemoteRoot   = $RemoteRoot
        Port         = $portPart
        IdentityFile = $IdentityFile
        Arch         = $Arch
    }
}

function Get-PmProjectList([string]$Project) {
    if ($Project -eq 'all') { return @('main', 'ai') }
    return @($Project)
}

function New-PmSshArgs([pscustomobject]$Target, [switch]$Tty) {
    # ssh 用【小写 -p】；非 22 端口（内网常见 522）必须注入，否则会连默认 22 报 Connection refused
    $a = @('-o', 'BatchMode=yes', '-o', 'StrictHostKeyChecking=accept-new',
        '-o', 'ConnectTimeout=10', '-o', 'ServerAliveInterval=30')
    if ($Tty) { $a = @('-t') + $a }
    if ($Target.Port -ne 22) { $a += @('-p', "$($Target.Port)") }
    if (-not [string]::IsNullOrWhiteSpace($Target.IdentityFile)) {
        $a += @('-i', $Target.IdentityFile, '-o', 'IdentitiesOnly=yes')
    }
    return $a
}

function New-PmScpArgs([pscustomobject]$Target) {
    # scp 用【大写 -P】（与 ssh 的 -p 不同，写错会连到 22 或参数被当成路径）
    $a = @('-o', 'BatchMode=yes', '-o', 'StrictHostKeyChecking=accept-new', '-o', 'ConnectTimeout=10')
    if ($Target.Port -ne 22) { $a += @('-P', "$($Target.Port)") }
    if (-not [string]::IsNullOrWhiteSpace($Target.IdentityFile)) {
        $a += @('-i', $Target.IdentityFile, '-o', 'IdentitiesOnly=yes')
    }
    return $a
}

# 远端执行：Capture 时收集输出（脱敏后返回），否则直通控制台（升级/日志这类要实时看的）
function Invoke-PmSsh {
    param([pscustomobject]$Target, [string]$Command, [switch]$Capture, [switch]$Tty)

    $all = (New-PmSshArgs $Target -Tty:$Tty) + @($Target.Server, $Command)
    $ErrorActionPreference = 'Continue'
    if ($Capture) {
        $out = @(& ssh @all 2>&1)
        $lines = @($out | ForEach-Object { Protect-PmText ([string]$_) })
        return [pscustomobject]@{ Output = $lines; ExitCode = $LASTEXITCODE }
    }
    # ★必须 Out-Host：直接 `& ssh @all` 的输出会混进函数返回值，$r 变成数组，
    #   StrictMode 下 `$r.ExitCode` 报"找不到属性 ExitCode"（曾让 deploy 在 main 之后中断）
    & ssh @all | Out-Host
    return [pscustomobject]@{ Output = @(); ExitCode = $LASTEXITCODE }
}

function Invoke-PmScp {
    param([pscustomobject]$Target, [string]$LocalPath, [switch]$Recurse)

    $a = New-PmScpArgs $Target
    if ($Recurse) { $a += '-r' }
    $all = $a + @($LocalPath, ($Target.Server + ':' + $Target.RemoteRoot + '/'))
    $ErrorActionPreference = 'Continue'
    # 同 Invoke-PmSsh：不走 Out-Host 会把 scp 输出混入返回值
    & scp @all | Out-Host
    return [pscustomobject]@{ Output = @(); ExitCode = $LASTEXITCODE }
}

function Test-PmSsh {
    param([pscustomobject]$Target)
    $r = Invoke-PmSsh -Target $Target -Command 'echo PM_SSH_OK' -Capture
    return [pscustomobject]@{
        Ok      = ($r.ExitCode -eq 0 -and (($r.Output -join "`n") -match 'PM_SSH_OK'))
        Detail  = (($r.Output -join ' ') -replace '\s+', ' ')
    }
}

# 把 OpenSSH 的报错翻译成"下一步做什么"（脚本不弹密码，所以失败基本是这几类）
function Get-PmSshHints([string]$Detail) {
    $d = [string]$Detail
    $h = @()
    if ($d -match 'Permission denied \(publickey') {
        $h += '服务器上没有你的公钥：把 ~/.ssh/id_ed25519.pub 追加到服务器的 ~/.ssh/authorized_keys（目录 700、文件 600）'
        $h += '若刚生成密钥，确认 ssh-agent 已加载（ssh-add -l 能看到）或 -IdentityFile 指对了'
        $h += '多台服务器：同一把公钥分别装到每台即可，不用重新生成密钥；装公钥时同样要带 -p 522'
    }
    if ($d -match 'Host key verification failed|REMOTE HOST IDENTIFICATION HAS CHANGED') {
        $h += '服务器指纹变了（重装/换机）：核对指纹后 ssh-keygen -R <host> 再重连'
    }
    if ($d -match 'Connection refused') {
        $h += '端口不通：确认 sshd 端口与防火墙；本机内网常见 522（不是 22）——ssh 用 -p 522、scp 用 -P 522，工具在菜单 8 或 -Port 522 设置'
        $h += '仍然连默认 22 也会报这个：先 ssh -p 522 <user>@<host> "echo ok" 确认端口'
    }
    if ($d -match 'timed out|No route to host') {
        $h += '网络不可达：先确认 VPN/内网（ping <host>、telnet <host> 522 或实际 SSH 端口）'
    }
    if ($d -match 'Could not resolve hostname') {
        $h += '主机名解析失败：直接改用 IP'
    }
    if ($d -match 'Too many authentication failures') {
        $h += 'agent 里的 key 太多被拒：加 -IdentityFile 并在 ssh 参数里带 IdentitiesOnly=yes（本工具已带）'
    }
    if ($h.Count -eq 0) {
        $h += '先用 ssh -v <user>@<host> 看握手细节；脚本走 BatchMode（不弹密码），必须事先配好免密'
    }
    return $h
}

function Get-PmToolsDir { return (Join-Path (Get-PmDistDir) 'pm-tools') }

function Get-PmToolsScript { return (Join-Path (Get-PmToolsDir) 'pm.sh') }

# 版本号语义比较键：v3.7.10 > v3.7.9（直接字符串排序会反过来）。
# 每段补零到 6 位、最多 4 段；缺段补 0，便于 Sort-Object 直接按字符串排。
function ConvertTo-PmVersionKey([string]$Version) {
    $v = ([string]$Version).Trim()
    if ($v.StartsWith('v') -or $v.StartsWith('V')) { $v = $v.Substring(1) }
    $parts = $v.Split('.')
    $nums = @(0..3 | ForEach-Object {
            if ($_ -lt $parts.Count -and $parts[$_] -match '^\d+$') { [int]$parts[$_] } else { 0 }
        })
    return (($nums | ForEach-Object { $_.ToString('D6') }) -join '.')
}

# 自动检测 dist 下最新的发布包版本（main=pm-release-*，ai=pm-ai-release-*）。
# 找不到返回 $null（调用方给出"先出包"的提示），不抛异常。
function Get-LatestPmVersion {
    param([ValidateSet('main', 'ai')][string]$Project)
    $list = @(Get-PmVersionList -Project $Project)
    if ($list.Count -eq 0) { return $null }
    return $list[0]
}

# dist 下某个工程的全部版本（新 → 旧），供菜单显示与"自动/手动"切换使用
function Get-PmVersionList {
    param([ValidateSet('main', 'ai')][string]$Project)
    $root = Get-PmDistDir
    if (-not (Test-Path -LiteralPath $root -PathType Container)) { return @() }
    $prefix = if ($Project -eq 'main') { 'pm-release-' } else { 'pm-ai-release-' }
    return @(Get-ChildItem -LiteralPath $root -Directory -ErrorAction SilentlyContinue |
        Where-Object { $_.Name.StartsWith($prefix, [System.StringComparison]::OrdinalIgnoreCase) } |
        ForEach-Object { $_.Name.Substring($prefix.Length) } |
        Where-Object { $_ -match '^[vV]?\d+(\.\d+)*$' } |
        Sort-Object { ConvertTo-PmVersionKey $_ } -Descending)
}

function Resolve-PmPackage {
    param(
        [string]$Version,
        [ValidateSet('main', 'ai')][string]$Project,
        [string]$Arch = 'aarch64'
    )
    $root = Get-PmDistDir
    if ($Project -eq 'main') {
        $dir = Join-Path $root ("pm-release-" + $Version)
        $tarRel = "main/releases/pm-images-$Arch-$Version.tar.gz"
    }
    else {
        $dir = Join-Path $root ("pm-ai-release-" + $Version)
        $tarRel = "ai/releases/pm-ai-images-$Arch-$Version.tar.gz"
    }
    $tarLocal = Join-Path $dir ($tarRel -replace '/', '\')
    return [pscustomobject]@{
        Project  = $Project
        Dir      = $dir
        TarRel   = $tarRel
        TarLocal = $tarLocal
        Ready    = ((Test-Path -LiteralPath $dir -PathType Container) -and (Test-Path -LiteralPath $tarLocal -PathType Leaf))
    }
}

function Save-PmLog {
    param([string[]]$Lines, [string]$Name)
    $dir = Get-PmWorkDir
    if (-not (Test-Path -LiteralPath $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
    $path = Join-Path $dir ('deploy-logs-' + $Name + '-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.log')
    $safe = @($Lines | ForEach-Object { Protect-PmText ([string]$_) })
    $safe | Set-Content -LiteralPath $path -Encoding utf8
    return $path
}

# ── 记住上次的目标与版本（**不存任何密钥**，只有地址/端口/路径） ──
# 仓库里沿用 .workbuddy（已在 .gitignore）；独立工具包里没有仓库，放用户级目录，
# 这样"发布包目录"换位置时也能找到上次的配置。
function Get-PmConfigPath {
    $repo = Get-PmRepoRoot
    if ($repo) {
        $dir = Join-Path $repo '.workbuddy'
    }
    else {
        $dir = Split-Path -Parent (Get-PmUserConfigPath)
    }
    if (-not (Test-Path -LiteralPath $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
    return (Join-Path $dir 'deploy-config.json')
}

# 用户级配置：工具包被拷到仓库外时用。
# 注：早期版本从工具包内运行会写到这里；现在工具包在仓库里时优先用仓库配置，
#     所以 Import-PmConfig 仍会在仓库配置缺失时回落到这份（升级后"上次的服务器"不会丢）。
function Get-PmUserConfigPath {
    $base = $env:LOCALAPPDATA
    if ([string]::IsNullOrWhiteSpace($base)) { $base = [System.IO.Path]::GetTempPath() }
    return (Join-Path (Join-Path $base 'pm-deploy') 'deploy-config.json')
}

function Import-PmConfig {
    $p = Get-PmConfigPath
    foreach ($candidate in @($p, (Get-PmUserConfigPath))) {
        if ([string]::IsNullOrWhiteSpace($candidate) -or -not (Test-Path -LiteralPath $candidate)) { continue }
        try { return (Get-Content -LiteralPath $candidate -Raw -Encoding utf8 | ConvertFrom-Json) }
        catch { continue }
    }
    return $null
}

function Save-PmConfig([pscustomobject]$Config) {
    $p = Get-PmConfigPath
    $Config | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath $p -Encoding utf8
}
