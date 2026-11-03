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
    [int]$Port = 522,   # 内网 SSH 默认 522（菜单 8 可改；每台还可用 user@host:端口 单独覆盖）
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
if (-not $PSBoundParameters.ContainsKey('Project')) { $Project = Read-Saved $saved 'Project' $Project }
if (-not $PSBoundParameters.ContainsKey('Arch')) { $Arch = Read-Saved $saved 'Arch' $Arch }
if (-not $PSBoundParameters.ContainsKey('IdentityFile')) { $IdentityFile = Read-Saved $saved 'IdentityFile' $IdentityFile }
if (-not $PSBoundParameters.ContainsKey('Port')) {
    $savedPort = Read-Saved $saved 'Port' ''
    if ($savedPort -match '^\d+$') { $Port = [int]$savedPort }
}
# 发布包目录：命令行 > 环境变量 > 上次记住的 > 自动推断
# ★ 必须先定好发布包目录，后面"自动检测最新版本"才扫得到正确的 dist
if ([string]::IsNullOrWhiteSpace($env:PM_DIST_DIR)) {
    $savedDist = Read-Saved $saved 'DistDir' ''
    if (-not [string]::IsNullOrWhiteSpace($savedDist)) { $env:PM_DIST_DIR = $savedDist }
}

# ── 版本：命令行 > 自动检测 dist 最新 > 上次保存 ──
# 默认"自动跟随最新发布包"：出完包直接上传/升级，不用手填版本号；
# 菜单 8 输入具体版本即锁定，输入 auto 恢复自动。
function Read-SavedBool([object]$Saved, [string]$Name, [bool]$Fallback) {
    if ($null -eq $Saved) { return $Fallback }
    if ($Saved.PSObject.Properties.Name -contains $Name) { return [bool]$Saved.$Name }
    return $Fallback
}
$versionAuto = Read-SavedBool $saved 'VersionAuto' $true
$aiVersionAuto = Read-SavedBool $saved 'AiVersionAuto' $true

if (-not $PSBoundParameters.ContainsKey('Version')) {
    $Version = if ($versionAuto) { Get-LatestPmVersion -Project main } else { $null }
    if ([string]::IsNullOrWhiteSpace($Version)) {
        $Version = Read-Saved $saved 'Version' ''
        $versionAuto = $false
    }
}
else { $versionAuto = $false }

if (-not $PSBoundParameters.ContainsKey('AiVersion')) {
    $AiVersion = if ($aiVersionAuto) { Get-LatestPmVersion -Project ai } else { $null }
    if ([string]::IsNullOrWhiteSpace($AiVersion)) {
        $AiVersion = Read-Saved $saved 'AiVersion' ''
        $aiVersionAuto = $false
    }
}
else { $aiVersionAuto = $false }

$script:Cfg = [pscustomobject]@{
    Server        = $Server
    RemoteRoot    = $RemoteRoot
    Port          = $Port
    IdentityFile  = $IdentityFile
    Arch          = $Arch
    Version       = $Version
    AiVersion     = $AiVersion
    VersionAuto   = $versionAuto
    AiVersionAuto = $aiVersionAuto
    Project       = $Project
}

function Save-CurrentConfig {
    Save-PmConfig ([pscustomobject]@{
            Server        = $script:Cfg.Server
            RemoteRoot    = $script:Cfg.RemoteRoot
            Port          = $script:Cfg.Port
            IdentityFile  = $script:Cfg.IdentityFile
            Arch          = $script:Cfg.Arch
            Version       = $script:Cfg.Version
            AiVersion     = $script:Cfg.AiVersion
            VersionAuto   = $script:Cfg.VersionAuto
            AiVersionAuto = $script:Cfg.AiVersionAuto
            Project       = $script:Cfg.Project
            DistDir       = (Get-PmDistDir)
        })
}

# 目标可以是一台，也可以是多台（菜单 8 / -Server 用逗号分隔；每台可带 :端口 覆盖全局 -Port）
function Get-CurrentTargets {
    # ★ 必须用 @() 包住：Split-PmServers 空输入返回 @()，函数返回值会被展开成 $null，
    #   下面 $servers.Count 在 StrictMode 3.0 下会报"找不到属性 Count"。
    $servers = @(Split-PmServers $script:Cfg.Server)
    if ($servers.Count -eq 0) {
        throw '还没有设置目标服务器（菜单 8 或参数 -Server；多台用逗号分隔）'
    }
    return @($servers | ForEach-Object {
        New-PmTarget -Server $_ -RemoteRoot $script:Cfg.RemoteRoot `
            -Port $script:Cfg.Port -IdentityFile $script:Cfg.IdentityFile -Arch $script:Cfg.Arch
    })
}

# 主系统与 AI 是两条独立版本线（v3.x / v1.x），不能共用一个版本参数
function Get-VersionMap {
    $map = @{}
    foreach ($p in (Get-PmProjectList $script:Cfg.Project)) {
        if ($p -eq 'main') {
            $v = $script:Cfg.Version
            if ([string]::IsNullOrWhiteSpace($v)) { $v = Get-LatestPmVersion -Project main }
            if ([string]::IsNullOrWhiteSpace($v)) {
                throw '找不到主系统版本：dist 下没有 pm-release-v* 发布包（先出包），或用 -Version 指定'
            }
            $map['main'] = $v
        }
        else {
            $v = $script:Cfg.AiVersion
            if ([string]::IsNullOrWhiteSpace($v)) { $v = Get-LatestPmVersion -Project ai }
            if ([string]::IsNullOrWhiteSpace($v)) {
                throw '找不到 AI 版本：dist 下没有 pm-ai-release-v* 发布包（先出包），或用 -AiVersion 指定'
            }
            $map['ai'] = $v
        }
    }
    return $map
}

# ── 菜单动作 ────────────────────────────────────────────────
function Do-Build {
    # 工具包在 <repo>\dist\pm-tools\win 时，上溯三级就是代码目录（dist 的上一级），可以直接构建。
    $repo = Get-PmRepoRoot
    if (-not $repo) {
        Write-PmWarn '找不到代码目录：只有把工具包放在 <仓库>\dist\pm-tools\win（或仓库根就在上三级）时才能构建。'
        Write-PmInfo '工具包被拷到仓库外时，请在仓库里执行（任选其一）：'
        Write-PmInfo '  pwsh -NoProfile -File <仓库>\scripts\pm.ps1                 # 菜单'
        Write-PmInfo '  pwsh -NoProfile -File <仓库>\scripts\make-release.ps1 <版本>  # 直接出包（AI 加 -Project ai）'
        Write-PmInfo '在仓库外时工具包仍能做：2 上传 / 3 升级 / 4-5 日志 / 6 回滚 / 9 自检。'
        return
    }
    $make = Join-Path $repo 'scripts\make-release.ps1'
    # 从工具包内运行时不要刷新工具包：make-release -Project tools 会删掉 dist/pm-tools，
    # 而当前进程正运行在这个目录里（Windows 下删不掉，还可能把自己替换掉）。
    if (Test-PmInsideToolsPack) {
        Write-PmInfo '当前在 dist\pm-tools 内运行：跳过工具包自刷新（避免删掉正在使用的目录），只构建应用包'
        Write-PmInfo 'pm.sh 或 win/ 里有改动时，回仓库执行：pwsh -NoProfile -File .\scripts\make-release.ps1 -Project tools'
    }
    else {
        Write-PmInfo '刷新部署工具包（dist/pm-tools）'
        & pwsh -NoProfile -File $make -Project tools
        if ($LASTEXITCODE -ne 0) { throw '构建部署工具包失败' }
    }
    Invoke-PmBuild -Versions (Get-VersionMap) -Project $script:Cfg.Project -Fast:$Fast
}

function Do-Upload {
    $map = Get-VersionMap
    foreach ($t in (Get-CurrentTargets)) { Invoke-PmUpload -Target $t -Versions $map -Project $script:Cfg.Project }
}

function Do-Deploy {
    $map = Get-VersionMap
    foreach ($t in (Get-CurrentTargets)) { Invoke-PmDeploy -Target $t -Versions $map -Project $script:Cfg.Project }
}

function Do-Logs([switch]$FollowNow) {
    foreach ($t in (Get-CurrentTargets)) {
        Write-PmTitle ('日志：' + $t.Server + ':' + $t.Port)
        Show-PmLogs -Target $t -Project $script:Cfg.Project -Tail $Tail -Follow:$FollowNow
    }
}

function Do-Status {
    foreach ($t in (Get-CurrentTargets)) {
        Write-PmTitle ('状态：' + $t.Server + ':' + $t.Port)
        $null = Show-PmStatus -Target $t
    }
}

function Do-Doctor {
    # 没配服务器也要能跑：只做本机检查，再给出配 SSH 的四步（不抛异常）
    $servers = @(Split-PmServers $script:Cfg.Server)
    $map = @{}
    if (-not [string]::IsNullOrWhiteSpace($script:Cfg.Version)) { $map['main'] = $script:Cfg.Version }
    if (-not [string]::IsNullOrWhiteSpace($script:Cfg.AiVersion)) { $map['ai'] = $script:Cfg.AiVersion }
    if ($servers.Count -eq 0) { return (Test-PmEnvironment -Target $null -Versions $map) }

    $targets = @($servers | ForEach-Object {
        New-PmTarget -Server $_ -RemoteRoot $script:Cfg.RemoteRoot `
            -Port $script:Cfg.Port -IdentityFile $script:Cfg.IdentityFile -Arch $script:Cfg.Arch
    })
    $allOk = $true
    $first = $true
    foreach ($t in $targets) {
        # 本机检查只做一次，后续目标跳过本机段（SkipLocal）
        $skip = -not $first
        $ok = Test-PmEnvironment -Target $t -Versions $map -SkipLocal:$skip
        $first = $false
        if (-not $ok) { $allOk = $false }
    }
    return $allOk
}

function Do-Rollback {
    # 回滚是危险动作：多台时必须先选定一台，绝不一次动两台
    $targets = @(Get-CurrentTargets)
    $target = $targets[0]
    if ($targets.Count -gt 1) {
        Write-PmTitle '选择要回滚的服务器（逐台执行，不会一次动两台）'
        for ($i = 0; $i -lt $targets.Count; $i++) {
            Write-PmInfo ('  ' + ($i + 1) + ') ' + $targets[$i].Server + ':' + $targets[$i].Port + '  ' + $targets[$i].RemoteRoot)
        }
        $allowed = @(1..$targets.Count | ForEach-Object { [string]$_ }) + @('0')
        $pick = Read-PmChoice '输入编号（0 取消）' $allowed
        if ($null -eq $pick -or $pick -eq '0') { Write-PmInfo '已取消'; return }
        $target = $targets[[int]$pick - 1]
    }
    $proj = $script:Cfg.Project
    if ($proj -eq 'all') {
        $p = Read-PmChoice '要回滚哪个工程？(main/ai)' @('main', 'ai')
        if ($null -eq $p) { return }
        $proj = $p
    }
    $null = Get-PmHistory -Target $target -Project $proj
    $ver = Read-Host '输入要回滚到的版本号（例：v3.7.3；直接回车取消）'
    if ([string]::IsNullOrWhiteSpace($ver)) { Write-PmInfo '已取消'; return }
    Write-PmWarn ('回滚会把 ' + $target.Server + ' 的镜像切回 ' + $ver + '，并把 .env 恢复成该版本当时的快照（含密钥），然后重启容器')
    if (-not (Confirm-Pm '确认回滚？')) { Write-PmInfo '已取消'; return }
    $r = Invoke-PmRollback -Target $target -Project $proj -To $ver.Trim()
    if ($r.ExitCode -ne 0) { throw '回滚失败（看上面的输出）' }
    Write-PmOk '回滚完成'
    $null = Show-PmStatus -Target $target
}

function Do-All {
    Do-Build
    $map = Get-VersionMap
    $targets = @(Get-CurrentTargets)
    if ($targets.Count -gt 1) {
        Write-PmInfo '多台按【逐台串行】发布：上传 → 升级 → 状态 → 日志，第一台异常可直接 Ctrl-C，后面的服务器不会被改动'
    }
    $i = 0
    foreach ($t in $targets) {
        $i++
        if ($targets.Count -gt 1) { Write-PmTitle ('▶ 目标 ' + $i + '/' + $targets.Count + '：' + $t.Server + ':' + $t.Port) }
        Invoke-PmUpload -Target $t -Versions $map -Project $script:Cfg.Project
        Invoke-PmDeploy -Target $t -Versions $map -Project $script:Cfg.Project
        Write-PmStep '状态' '服务状态'
        $null = Show-PmStatus -Target $t
        Write-PmStep '日志' '拉取启动日志'
        Show-PmLogs -Target $t -Project $script:Cfg.Project -Tail $Tail
    }
}

function Edit-Config {
    Write-PmTitle '修改目标 / 版本（直接回车 = 保留当前值；版本输入 auto = 恢复自动检测最新）'

    $mainMode = if ($script:Cfg.VersionAuto) { '自动' } else { '手动' }
    $v = Read-Host ('主系统版本号 [' + $script:Cfg.Version + '，' + $mainMode + ']（回车保留 / auto 恢复自动）')
    if (-not [string]::IsNullOrWhiteSpace($v)) {
        $t = $v.Trim()
        if ($t -ieq 'auto') {
            $script:Cfg.VersionAuto = $true
            $script:Cfg.Version = Get-LatestPmVersion -Project main
        }
        else { $script:Cfg.Version = $t; $script:Cfg.VersionAuto = $false }
    }

    $aiMode = if ($script:Cfg.AiVersionAuto) { '自动' } else { '手动' }
    $av = Read-Host ('AI 服务版本号 [' + $script:Cfg.AiVersion + '，' + $aiMode + ']（回车保留 / auto 恢复自动）')
    if (-not [string]::IsNullOrWhiteSpace($av)) {
        $t = $av.Trim()
        if ($t -ieq 'auto') {
            $script:Cfg.AiVersionAuto = $true
            $script:Cfg.AiVersion = Get-LatestPmVersion -Project ai
        }
        else { $script:Cfg.AiVersion = $t; $script:Cfg.AiVersionAuto = $false }
    }

    $s = Read-Host ('服务器 user@host（多台逗号分隔，可带 :端口，如 lhim@10.254.208.86:522）[' + $script:Cfg.Server + ']')
    if (-not [string]::IsNullOrWhiteSpace($s)) { $script:Cfg.Server = $s.Trim() }

    $r = Read-Host ('部署根 [' + $script:Cfg.RemoteRoot + ']')
    if (-not [string]::IsNullOrWhiteSpace($r)) { $script:Cfg.RemoteRoot = $r.Trim() }

    $p = Read-Host ('SSH 端口（内网常见 522；单台可在地址后写 :522 覆盖）[' + $script:Cfg.Port + ']')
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
        if ([string]::IsNullOrWhiteSpace($script:Cfg.Server)) { $tgt = '（未设置，选 8 设置）' }
        else {
            $svrs = @(Split-PmServers $script:Cfg.Server)
            $tgt = ($svrs -join ', ') + '  [' + $svrs.Count + ' 台]  端口 ' + $script:Cfg.Port + '  → ' + $script:Cfg.RemoteRoot
        }
        $mainMode = if ($script:Cfg.VersionAuto) { '自动' } else { '手动' }
        $aiMode = if ($script:Cfg.AiVersionAuto) { '自动' } else { '手动' }
        $verMain = if ([string]::IsNullOrWhiteSpace($script:Cfg.Version)) { '（未找到发布包）' } else { $script:Cfg.Version + '（' + $mainMode + '）' }
        $verAi = if ([string]::IsNullOrWhiteSpace($script:Cfg.AiVersion)) { '（未找到发布包）' } else { $script:Cfg.AiVersion + '（' + $aiMode + '）' }
        Write-Host ('  目标：' + $tgt)
        Write-Host ('  版本：main=' + $verMain + '   ai=' + $verAi + '   工程：' + $script:Cfg.Project)
        Write-Host ('  发布包：' + (Get-PmDistDir))
        if ([string]::IsNullOrWhiteSpace($script:Cfg.Server)) {
            Write-Host '  [!] 还没有配置服务器：先按 8 填 user@host；按 9 可看 SSH 免密配置步骤' -ForegroundColor Yellow
        }
        Write-Host ''
        if ($null -eq (Get-PmRepoRoot)) {
            Write-Host '   1) 构建镜像并出包（工具包在仓库外：需回仓库执行 scripts\pm.ps1）'
        }
        else {
            Write-Host '   1) 构建镜像并出包'
        }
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
                    $verText = if ([string]::IsNullOrWhiteSpace($script:Cfg.Version)) { '（构建时确定）' } else { $script:Cfg.Version }
                    if (-not (Confirm-Pm ('一键全流程：构建 → 上传 → 升级 → 日志，版本 ' + $verText + '，继续？'))) {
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
        'rollback' {
            $rbTarget = @(Get-CurrentTargets)[0]
            $rbProject = if ($script:Cfg.Project -eq 'all') { 'main' } else { $script:Cfg.Project }
            Invoke-PmRollback -Target $rbTarget -Project $rbProject -To $To | Out-Null
        }
        'all' { Do-All }
        'doctor' { if (-not (Do-Doctor)) { exit 1 } }
    }
    exit 0
}
catch {
    Write-PmFail $_.Exception.Message
    exit 1
}
