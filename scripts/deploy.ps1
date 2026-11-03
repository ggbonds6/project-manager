# ============================================================
# deploy.ps1 —— "上传 + 升级 + 日志"的快捷入口（PowerShell 7）
#
# 它是 scripts/pm.ps1 的一层薄封装，保留原有参数以便旧命令继续可用；
# 想要菜单 / 单步 / 回滚，请直接用统一入口：
#     pwsh -NoProfile -File .\scripts\pm.ps1
#
# 用法：
#   .\scripts\deploy.ps1 v3.7.5 -AiVersion v1.2.5 -Server lhim@10.254.208.87   # 主 + AI（两条版本线）
#   .\scripts\deploy.ps1 v3.7.5 -AiVersion v1.2.5 -Port 522 -Server "lhim@10.254.208.86, lhim@10.254.208.87"  # 内网 522 + 多台
#   .\scripts\deploy.ps1 -Project ai -AiVersion v1.2.5 -Server lhim@10.254.208.40
#   .\scripts\deploy.ps1 v3.7.5 -Server ... -SkipUpload     # 包已在服务器上
#   .\scripts\deploy.ps1 v3.7.5 -Server ... -Follow         # 发完持续跟日志
#
# 前置：已出包（.\scripts\make-release.ps1 <版本>），且已配置 ssh 密钥免密。
# 版本：不给 -Version / -AiVersion 时，自动取 dist 下最新的 pm-release-* / pm-ai-release-*（不用手填）。
# 退出码：0 成功 ｜ 1 前置条件/上传/升级失败
# ============================================================
param(
    [Parameter(Position = 0)][string]$Version,
    [string]$AiVersion = '',
    [ValidateSet('main', 'ai', 'all')][string]$Project = 'all',
    [string]$Server = '',
    [string]$RemoteRoot = '/home/lhim/pm',
    [int]$Port = 522,   # 内网 SSH 默认 522；显式 -Port 22 可回到标准端口
    [string]$IdentityFile = '',
    [string]$Arch = 'aarch64',
    [string]$DistDir = '',
    [switch]$SkipUpload,
    [switch]$Follow,
    [int]$Tail = 200
)

if ($PSVersionTable.PSVersion.Major -lt 7) {
    Write-Host '[FAIL] 本脚本要求 PowerShell 7（pwsh）；当前是 ' -ForegroundColor Red -NoNewline
    Write-Host $PSVersionTable.PSVersion.ToString() -ForegroundColor Red
    Write-Host '       运行：pwsh -NoProfile -File .\scripts\deploy.ps1 ...'
    exit 1
}

Set-StrictMode -Version 3.0
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)

if (-not [string]::IsNullOrWhiteSpace($DistDir)) { $env:PM_DIST_DIR = $DistDir }

. (Join-Path $PSScriptRoot 'lib\Pm.Tools.ps1')
. (Join-Path $PSScriptRoot 'lib\Pm.Actions.ps1')

try {
    $servers = @(Split-PmServers $Server)
    if ($servers.Count -eq 0) { throw '缺少 -Server（形如 lhim@10.254.208.86:522；多台用逗号分隔）' }
    # 每台可带 :端口 覆盖全局 -Port（86 用 522、87 用 22 也能一条命令同时发）
    $targets = @($servers | ForEach-Object {
        New-PmTarget -Server $_ -RemoteRoot $RemoteRoot -Port $Port -IdentityFile $IdentityFile -Arch $Arch
    })

    # 主系统与 AI 是两条版本线；没给版本时自动取 dist 下最新发布包（出完包直接发，不用手填）
    $map = @{}
    if ($Project -eq 'all' -or $Project -eq 'main') {
        if ([string]::IsNullOrWhiteSpace($Version)) { $Version = Get-LatestPmVersion -Project main }
        if ([string]::IsNullOrWhiteSpace($Version)) { throw '找不到主系统发布包：dist 下没有 pm-release-v*（先出包），或用 -Version 指定' }
        $map['main'] = $Version
    }
    if ($Project -eq 'all' -or $Project -eq 'ai') {
        if ([string]::IsNullOrWhiteSpace($AiVersion)) { $AiVersion = Get-LatestPmVersion -Project ai }
        if ([string]::IsNullOrWhiteSpace($AiVersion)) { throw '找不到 AI 发布包：dist 下没有 pm-ai-release-v*（先出包），或用 -AiVersion 指定' }
        $map['ai'] = $AiVersion
    }

    Write-PmTitle ('PM 发布（' + $Project + '）→ ' + ($servers -join ', ') + '  [' + $targets.Count + ' 台]')
    $i = 0
    foreach ($target in $targets) {
        $i++
        if ($targets.Count -gt 1) { Write-PmTitle ('▶ 目标 ' + $i + '/' + $targets.Count + '：' + $target.Server + ':' + $target.Port) }
        if (-not $SkipUpload) { Invoke-PmUpload -Target $target -Versions $map -Project $Project }
        else { Write-PmInfo '跳过上传（-SkipUpload）' }

        Invoke-PmDeploy -Target $target -Versions $map -Project $Project

        Write-PmStep '状态' '服务状态'
        $null = Show-PmStatus -Target $target

        Write-PmStep '日志' '拉取启动日志'
        Show-PmLogs -Target $target -Project $Project -Tail $Tail -Follow:$Follow
    }

    Write-PmOk ('发布完成（' + $Project + '，' + $targets.Count + ' 台）')
    exit 0
}
catch {
    Write-PmFail $_.Exception.Message
    exit 1
}
