# ============================================================
# pm.ps1 —— Windows 端【统一发布入口】（要求 PowerShell 7 / pwsh）
#
# 两种用法：
#   ① 菜单（推荐给日常操作）： pwsh -NoProfile -File .\scripts\pm.ps1
#   ② 单步/脚本化：            pwsh -NoProfile -File .\scripts\pm.ps1 -Action deploy -Version v3.7.5 -Server lhim@10.254.208.87
#
# 流程按原子步骤拆开（菜单里也是分开的），每一步都能单独跑：
#   build   构建镜像并出包（make-release.ps1）
#   upload  scp 上传（pm.sh + 工程目录）
#   deploy  远端升级（pm.sh upgrade：合并 .env → load → 切 tag → 重启 → 健康检查）
#   logs    拉日志（-Follow 实时跟踪）
#   rollback 回滚到历史版本（远端会恢复当时的 .env 快照）
#   all     一键全流程 build → upload → deploy → 状态 → 日志
#
# 安全：SSH 只用密钥/agent（BatchMode），不弹密码、不存密码；输出与落盘日志统一脱敏；
#       配置文件只记服务器地址/端口，不含任何密钥。
# ============================================================
param(
    [ValidateSet('menu', 'build', 'upload', 'deploy', 'logs', 'rollback', 'all', 'doctor')]
    [string]$Action = 'menu',
    [string]$Version = '',
    [string]$AiVersion = '',
    [ValidateSet('main', 'ai', 'all')][string]$Project = 'all',
    [string]$Server = '',
    [string]$RemoteRoot = '/home/lhim/pm',
    [int]$Port = 22,
    [string]$IdentityFile = '',
    [string]$Arch = 'aarch64',
    [string]$DistDir = '',
    [int]$Tail = 200,
    [switch]$Follow,
    [switch]$Fast,
    [string]$To = ''
)

if ($PSVersionTable.PSVersion.Major -lt 7) {
    Write-Host '[FAIL] 本脚本要求 PowerShell 7（pwsh）；当前是 ' -ForegroundColor Red -NoNewline
    Write-Host $PSVersionTable.PSVersion.ToString() -ForegroundColor Red
    Write-Host '       安装：winget install --id Microsoft.PowerShell'
    Write-Host '       运行：pwsh -NoProfile -File .\scripts\pm.ps1'
    exit 1
}

Set-StrictMode -Version 3.0
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)

# 发布包目录：仓库里默认 <repo>/dist；独立工具包里默认 <包所在目录>（dist）。
# 想从任意位置跑，用 -DistDir 指定（也可以设环境变量 PM_DIST_DIR）。
if (-not [string]::IsNullOrWhiteSpace($DistDir)) { $env:PM_DIST_DIR = $DistDir }

. (Join-Path $PSScriptRoot 'lib\Pm.Tools.ps1')
. (Join-Path $PSScriptRoot 'lib\Pm.Actions.ps1')

# ── 配置：命令行 > 上次记住的 > 默认值（配置文件里没有任何密钥） ──
$saved = Import-PmConfig
function Read-Saved([object]$Saved, [string]$Name, [string]$Fallback) {
    if ($null -eq $Saved) { return $Fallback }
    if ($Saved.PSObject.Properties.Name -contains $Name) {
        $v = [string]$Saved.$Name
        if (-not [string]::IsNullOrWhiteSpace($v)) { return $v }
    }
    return $Fallback
}

if (-not $PSBoundParameters.ContainsKey('Server')) { $Server = Read-Saved $saved 'Server' $Server }
if (-not $PSBoundParameters.ContainsKey('RemoteRoot')) { $RemoteRoot = Read-Saved $saved 'RemoteRoot' $RemoteRoot }
if (-not $PSBoundParameters.ContainsKey('Version')) { $Version = Read-Saved $saved 'Version' $Version }
if (-not $PSBoundParameters.ContainsKey('AiVersion')) { $AiVersion = Read-Saved $saved 'AiVersion' $AiVersion }
if (-not $PSBoundParameters.ContainsKey('Project')) { $Project = Read-Saved $saved 'Project' $Project }
if (-not $PSBoundParameters.ContainsKey('Arch')) { $Arch = Read-Saved $saved 'Arch' $Arch }
if (-not $PSBoundParameters.ContainsKey('IdentityFile')) { $IdentityFile = Read-Saved $saved 'IdentityFile' $IdentityFile }
if (-not $PSBoundParameters.ContainsKey('Port')) {
    $savedPort = Read-Saved $saved 'Port' ''
    if ($savedPort -match '^\d+$') { $Port = [int]$savedPort }
}
# 发布包目录：命令行 > 环境变量 > 上次记住的 > 自动推断
if ([string]::IsNullOrWhiteSpace($env:PM_DIST_DIR)) {
    $savedDist = Read-Saved $saved 'DistDir' ''
    if (-not [string]::IsNullOrWhiteSpace($savedDist)) { $env:PM_DIST_DIR = $savedDist }
}

$script:Cfg = [pscustomobject]@{
    Server       = $Server
    RemoteRoot   = $RemoteRoot
    Port         = $Port
    IdentityFile = $IdentityFile
    Arch         = $Arch
    Version      = $Version
    AiVersion    = $AiVersion
    Project      = $Project
}

function Save-CurrentConfig {
    Save-PmConfig ([pscustomobject]@{
            Server       = $script:Cfg.Server
            RemoteRoot   = $script:Cfg.RemoteRoot
            Port         = $script:Cfg.Port
            IdentityFile = $script:Cfg.IdentityFile
            Arch         = $script:Cfg.Arch
            Version      = $script:Cfg.Version
            AiVersion    = $script:Cfg.AiVersion
            Project      = $script:Cfg.Project
            DistDir      = (Get-PmDistDir)
        })
}

function Get-CurrentTarget {
    if ([string]::IsNullOrWhiteSpace($script:Cfg.Server)) {
        throw '还没有设置目标服务器（菜单 8 或参数 -Server）'
    }
    return (New-PmTarget -Server $script:Cfg.Server -RemoteRoot $script:Cfg.RemoteRoot `
            -Port $script:Cfg.Port -IdentityFile $script:Cfg.IdentityFile -Arch $script:Cfg.Arch)
}

# 主系统与 AI 是两条独立版本线（v3.x / v1.x），不能共用一个版本参数
function Get-VersionMap {
    $map = @{}
    foreach ($p in (Get-PmProjectList $script:Cfg.Project)) {
        if ($p -eq 'main') {
            if ([string]::IsNullOrWhiteSpace($script:Cfg.Version)) { throw '缺少主系统版本号（-Version，例：v3.7.5）' }
            $map['main'] = $script:Cfg.Version
        }
        else {
            if ([string]::IsNullOrWhiteSpace($script:Cfg.AiVersion)) { throw '缺少 AI 服务版本号（-AiVersion，例：v1.2.5）' }
            $map['ai'] = $script:Cfg.AiVersion
        }
    }
    return $map
}

# ── 菜单动作 ────────────────────────────────────────────────
function Do-Build {
    # 部署工具包没有镜像、秒级完成：顺手刷新，避免"应用更新了但服务器上的 pm.sh 还是旧的"
    $repo = Get-PmRepoRootOrThrow
    $make = Join-Path $repo 'scripts\make-release.ps1'
    Write-PmInfo '刷新部署工具包（dist/pm-tools）'
    & pwsh -NoProfile -File $make -Project tools
    if ($LASTEXITCODE -ne 0) { throw '构建部署工具包失败' }
    Invoke-PmBuild -Versions (Get-VersionMap) -Project $script:Cfg.Project -Fast:$Fast
}

function Do-Upload {
    Invoke-PmUpload -Target (Get-CurrentTarget) -Versions (Get-VersionMap) -Project $script:Cfg.Project
}

function Do-Deploy {
    Invoke-PmDeploy -Target (Get-CurrentTarget) -Versions (Get-VersionMap) -Project $script:Cfg.Project
}

function Do-Logs([switch]$FollowNow) {
    Show-PmLogs -Target (Get-CurrentTarget) -Project $script:Cfg.Project -Tail $Tail -Follow:$FollowNow
}

function Do-Status {
    $null = Show-PmStatus -Target (Get-CurrentTarget)
}

function Do-Doctor {
    # 没配服务器也要能跑：先做本机检查，再给出配 SSH 的四步（不抛异常）
    $target = $null
    if (-not [string]::IsNullOrWhiteSpace($script:Cfg.Server)) {
        $target = New-PmTarget -Server $script:Cfg.Server -RemoteRoot $script:Cfg.RemoteRoot `
            -Port $script:Cfg.Port -IdentityFile $script:Cfg.IdentityFile -Arch $script:Cfg.Arch
    }
    $map = @{}
    if (-not [string]::IsNullOrWhiteSpace($script:Cfg.Version)) { $map['main'] = $script:Cfg.Version }
    if (-not [string]::IsNullOrWhiteSpace($script:Cfg.AiVersion)) { $map['ai'] = $script:Cfg.AiVersion }
    return (Test-PmEnvironment -Target $target -Versions $map)
}

function Do-Rollback {
    $target = Get-CurrentTarget
    $proj = $script:Cfg.Project
    if ($proj -eq 'all') {
        $p = Read-PmChoice '要回滚哪个工程？(main/ai)' @('main', 'ai')
        if ($null -eq $p) { return }
        $proj = $p
    }
    $null = Get-PmHistory -Target $target -Project $proj
    $ver = Read-Host '输入要回滚到的版本号（例：v3.7.3；直接回车取消）'
    if ([string]::IsNullOrWhiteSpace($ver)) { Write-PmInfo '已取消'; return }
    Write-PmWarn ('回滚会把镜像切回 ' + $ver + '，并把 .env 恢复成该版本当时的快照（含密钥），然后重启容器')
    if (-not (Confirm-Pm '确认回滚？')) { Write-PmInfo '已取消'; return }
    $r = Invoke-PmRollback -Target $target -Project $proj -To $ver.Trim()
    if ($r.ExitCode -ne 0) { throw '回滚失败（看上面的输出）' }
    Write-PmOk '回滚完成'
    $null = Show-PmStatus -Target $target
}

function Do-All {
    Do-Build
    Do-Upload
    Do-Deploy
    Do-Status
    Do-Logs
}

function Edit-Config {
    Write-PmTitle '修改目标 / 版本（直接回车 = 保留当前值）'

    $v = Read-Host ('主系统版本号 [' + $script:Cfg.Version + ']')
    if (-not [string]::IsNullOrWhiteSpace($v)) { $script:Cfg.Version = $v.Trim() }

    $av = Read-Host ('AI 服务版本号 [' + $script:Cfg.AiVersion + ']')
    if (-not [string]::IsNullOrWhiteSpace($av)) { $script:Cfg.AiVersion = $av.Trim() }

    $s = Read-Host ('服务器 user@host [' + $script:Cfg.Server + ']')
    if (-not [string]::IsNullOrWhiteSpace($s)) { $script:Cfg.Server = $s.Trim() }

    $r = Read-Host ('部署根 [' + $script:Cfg.RemoteRoot + ']')
    if (-not [string]::IsNullOrWhiteSpace($r)) { $script:Cfg.RemoteRoot = $r.Trim() }

    $p = Read-Host ('SSH 端口 [' + $script:Cfg.Port + ']')
    if (-not [string]::IsNullOrWhiteSpace($p)) {
        if ($p.Trim() -match '^\d+$') { $script:Cfg.Port = [int]$p.Trim() } else { Write-PmWarn '端口不是数字，已忽略' }
    }

    $k = Read-Host ('私钥路径（可空，走 ssh-agent）[' + $script:Cfg.IdentityFile + ']')
    if (-not [string]::IsNullOrWhiteSpace($k)) {
        if ($k.Trim() -eq '-') { $script:Cfg.IdentityFile = '' } else { $script:Cfg.IdentityFile = $k.Trim() }
    }

    $j = Read-Host ('工程 main/ai/all [' + $script:Cfg.Project + ']')
    if (-not [string]::IsNullOrWhiteSpace($j)) {
        $j = $j.Trim()
        if ($j -in @('main', 'ai', 'all')) { $script:Cfg.Project = $j }
        else { Write-PmWarn '工程只能是 main / ai / all，已保留原值' }
    }

    Save-CurrentConfig
    Write-PmOk '已保存（不含任何密钥）'
    Write-PmInfo '下一步：按 9 做连通性自检（会实测 SSH / SCP / 远端 docker）'
}

function Show-Menu {
    while ($true) {
        Write-PmTitle '=== PM 发布中心（PowerShell 7）==='
        $tgt = if ([string]::IsNullOrWhiteSpace($script:Cfg.Server)) { '（未设置，选 8 设置）' } else { $script:Cfg.Server + ':' + $script:Cfg.RemoteRoot }
        $verMain = if ([string]::IsNullOrWhiteSpace($script:Cfg.Version)) { '（未设置）' } else { $script:Cfg.Version }
        $verAi = if ([string]::IsNullOrWhiteSpace($script:Cfg.AiVersion)) { '（未设置）' } else { $script:Cfg.AiVersion }
        Write-Host ('  目标：' + $tgt)
        Write-Host ('  版本：main=' + $verMain + '   ai=' + $verAi + '   工程：' + $script:Cfg.Project)
        Write-Host ('  发布包：' + (Get-PmDistDir))
        if ([string]::IsNullOrWhiteSpace($script:Cfg.Server)) {
            Write-Host '  [!] 还没有配置服务器：先按 8 填 user@host；按 9 可看 SSH 免密配置步骤' -ForegroundColor Yellow
        }
        Write-Host ''
        Write-Host '   1) 构建镜像并出包'
        Write-Host '   2) 上传发布包（scp）'
        Write-Host '   3) 远端升级（合并 .env + 重载 + 健康检查）'
        Write-Host ('   4) 查看日志（最近 ' + $Tail + ' 行）')
        Write-Host '   5) 跟踪日志（Ctrl-C 返回）'
        Write-Host '   6) 回滚到历史版本'
        Write-Host '   7) 一键全流程（1→2→3→状态→日志）'
        Write-Host '   8) 修改目标 / 版本'
        Write-Host '   9) 环境自检（ssh / 远端 docker / 本地包）'
        Write-Host '   0) 退出'
        $choice = Read-PmChoice '请选择' @('1', '2', '3', '4', '5', '6', '7', '8', '9', '0')
        if ($null -eq $choice -or $choice -eq '0') { return }

        try {
            switch ($choice) {
                '1' { Do-Build }
                '2' { Do-Upload }
                '3' { Do-Deploy }
                '4' { Do-Logs }
                '5' { Do-Logs -FollowNow }
                '6' { Do-Rollback }
                '7' {
                    if (-not (Confirm-Pm ('一键全流程：构建 → 上传 → 升级 → 日志，版本 ' + $script:Cfg.Version + '，继续？'))) {
                        Write-PmInfo '已取消'
                    }
                    else { Do-All }
                }
                '8' { Edit-Config }
                '9' { Do-Doctor }
            }
        }
        catch {
            Write-PmFail $_.Exception.Message
        }
        Pause-Pm
    }
}

# ── 入口 ────────────────────────────────────────────────────
try {
    switch ($Action) {
        'menu' { Show-Menu }
        'build' { Do-Build }
        'upload' { Do-Upload }
        'deploy' { Do-Deploy }
        'logs' { Do-Logs -FollowNow:$Follow }
        'rollback' { Invoke-PmRollback -Target (Get-CurrentTarget) -Project $(if ($script:Cfg.Project -eq 'all') { 'main' } else { $script:Cfg.Project }) -To $To | Out-Null }
        'all' { Do-All }
        'doctor' { if (-not (Do-Doctor)) { exit 1 } }
    }
    exit 0
}
catch {
    Write-PmFail $_.Exception.Message
    exit 1
}
