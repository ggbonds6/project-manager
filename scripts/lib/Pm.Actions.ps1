#requires -Version 7.0
# ============================================================
# Pm.Actions.ps1 —— 部署动作（原子动词，被 pm.ps1 / deploy.ps1 点源加载）
#
# 一次发布按流程拆成四段，每段都能单独调用（菜单里也是分开的）：
#   1. Invoke-PmBuild    构建镜像并出包      （调 make-release.ps1，本机 docker）
#   2. Invoke-PmUpload   上传发布包          （scp，只传 pm.sh + 工程目录）
#   3. Invoke-PmDeploy   远端升级            （bash pm.sh upgrade：env 合并 → load → 切 tag → 重启 → 健康检查）
#   4. Show-PmLogs       观测                （拉日志 / -Follow 实时跟踪）
# 另有 Show-PmStatus / Get-PmHistory / Invoke-PmRollback / Test-PmEnvironment。
#
# 为什么动作里不写 ssh 参数与脱敏：那是 Pm.Tools.ps1 的职责，这里只表达"做什么"。
# ============================================================
Set-StrictMode -Version 3.0

function Invoke-PmBuild {
    param(
        [hashtable]$Versions,
        [ValidateSet('main', 'ai', 'all')][string]$Project = 'all',
        [switch]$Fast
    )
    $repo = Get-PmRepoRootOrThrow
    $make = Join-Path $repo 'scripts\make-release.ps1'
    if (-not (Test-Path -LiteralPath $make)) { throw ('找不到构建脚本：' + $make) }

    foreach ($p in (Get-PmProjectList $Project)) {
        $v = $Versions[$p]
        if ([string]::IsNullOrWhiteSpace($v)) { throw ('缺少 ' + $p + ' 的版本号') }
        $argv = @('-NoProfile', '-File', $make, $v)
        if ($p -eq 'ai') { $argv += @('-Project', 'ai') }
        elseif ($Fast) { $argv += @('-Only', 'backend') }
        Write-PmInfo ('调用：pwsh ' + ($argv -join ' '))
        & pwsh @argv
        if ($LASTEXITCODE -ne 0) { throw ('构建失败：' + $p) }
        Write-PmOk ('构建完成：' + $p + ' ' + $v)
    }
}

function Invoke-PmUpload {
    param(
        [pscustomobject]$Target,
        [hashtable]$Versions,
        [ValidateSet('main', 'ai', 'all')][string]$Project = 'all'
    )
    $ssh = Test-PmSsh -Target $Target
    if (-not $ssh.Ok) { throw ('SSH 连不上或未配免密登录：' + $Target.Server + ' —— ' + $ssh.Detail) }

    $mk = Invoke-PmSsh -Target $Target -Command ("mkdir -p '" + $Target.RemoteRoot + "'") -Capture
    if ($mk.ExitCode -ne 0) { throw ('远端目录创建失败：' + $Target.RemoteRoot) }
    Write-PmInfo ('远端部署根：' + $Target.RemoteRoot)

    # 部署工具（pm.sh）单独一份：有 dist/pm-tools 就上传覆盖（几十 KB，保证工具与服务端一致）；
    # 没有就沿用服务器上已有的，但必须确认它存在——否则后面的 upgrade 一定跑不起来。
    $tools = Get-PmToolsScript
    if (Test-Path -LiteralPath $tools -PathType Leaf) {
        Write-PmInfo '上传部署工具：dist/pm-tools/pm.sh'
        $r = Invoke-PmScp -Target $Target -LocalPath $tools -Recurse
        if ($r.ExitCode -ne 0) { throw '上传 pm.sh 失败' }
    }
    else {
        $probe = Invoke-PmSsh -Target $Target -Command ("test -f '" + $Target.RemoteRoot + "/pm.sh' && echo PM_SH_OK") -Capture
        if (($probe.Output -join "`n") -notmatch 'PM_SH_OK') {
            throw '服务器上没有 pm.sh，本地也没有 dist/pm-tools/pm.sh：先执行 make-release.ps1 -Project tools'
        }
        Write-PmWarn '未找到 dist/pm-tools，沿用服务器上已有的 pm.sh（版本可能偏旧）'
    }

    foreach ($p in (Get-PmProjectList $Project)) {
        $v = $Versions[$p]
        if ([string]::IsNullOrWhiteSpace($v)) { throw ('缺少 ' + $p + ' 的版本号') }
        $pkg = Resolve-PmPackage -Version $v -Project $p -Arch $Target.Arch
        if (-not $pkg.Ready) { throw ('找不到发布包：' + $pkg.TarLocal + '（先执行构建）') }
        Write-PmInfo ('上传 ' + $p + ' ' + $v + '（' + $pkg.Dir + '）')
        $r = Invoke-PmScp -Target $Target -LocalPath (Join-Path $pkg.Dir $p) -Recurse
        if ($r.ExitCode -ne 0) { throw ('上传 ' + $p + ' 目录失败') }
    }
    Write-PmOk '上传完成（.env 与旧 releases 不会被删除）'
}

function Invoke-PmDeploy {
    param(
        [pscustomobject]$Target,
        [hashtable]$Versions,
        [ValidateSet('main', 'ai', 'all')][string]$Project = 'all'
    )
    foreach ($p in (Get-PmProjectList $Project)) {
        $v = $Versions[$p]
        if ([string]::IsNullOrWhiteSpace($v)) { throw ('缺少 ' + $p + ' 的版本号') }
        $pkg = Resolve-PmPackage -Version $v -Project $p -Arch $Target.Arch
        if (-not $pkg.Ready) { throw ('找不到发布包：' + $pkg.TarLocal + '（先执行构建与上传）') }
        $cmd = "cd '" + $Target.RemoteRoot + "' && bash pm.sh upgrade " + $p + " '" + $pkg.TarRel + "'"
        Write-PmInfo ('远端：' + $cmd)
        $r = Invoke-PmSsh -Target $Target -Command $cmd
        if ($r.ExitCode -ne 0) {
            Write-PmWarn '升级失败，抓取最近 80 行日志…'
            $null = Show-PmLogs -Target $Target -Project $p -Tail 80
            throw ($p + ' 升级失败')
        }
    }
}

function Show-PmStatus {
    param([pscustomobject]$Target)
    $r = Invoke-PmSsh -Target $Target -Command ("cd '" + $Target.RemoteRoot + "' && bash pm.sh status") -Capture
    foreach ($line in $r.Output) { Write-Host $line }
    return $r.ExitCode
}

function Show-PmLogs {
    param(
        [pscustomobject]$Target,
        [ValidateSet('main', 'ai', 'all')][string]$Project = 'all',
        [int]$Tail = 200,
        [switch]$Follow
    )
    if ($Follow) {
        if ($Project -eq 'all') {
            Write-PmWarn '-Follow 一次只能跟一个工程，本次跟 main'
            $Project = 'main'
        }
        $cmd = "cd '" + $Target.RemoteRoot + "' && bash pm.sh logs " + $Project
        $null = Invoke-PmSsh -Target $Target -Command $cmd -Tty
        return
    }
    foreach ($p in (Get-PmProjectList $Project)) {
        $cmd = "cd '" + $Target.RemoteRoot + "' && docker compose --env-file " + $p + "/.env -f " + $p + "/docker-compose.yml logs --tail " + $Tail
        $r = Invoke-PmSsh -Target $Target -Command $cmd -Capture
        Write-PmInfo ('── ' + $p + '（最近 ' + $Tail + ' 行）')
        foreach ($line in $r.Output) { Write-Host $line }
        $path = Save-PmLog -Lines $r.Output -Name $p
        Write-PmInfo ('日志已保存：' + $path)
    }
}

function Get-PmHistory {
    param(
        [pscustomobject]$Target,
        [ValidateSet('main', 'ai')][string]$Project
    )
    $r = Invoke-PmSsh -Target $Target -Command ("cd '" + $Target.RemoteRoot + "' && bash pm.sh history " + $Project) -Capture
    foreach ($line in $r.Output) { Write-Host $line }
    return $r
}

# 回滚：必须显式给目标版本（远端会做"恢复 .env 快照 + 切版本 + 重启 + 健康检查"）
function Invoke-PmRollback {
    param(
        [pscustomobject]$Target,
        [ValidateSet('main', 'ai')][string]$Project,
        [string]$To
    )
    if ([string]::IsNullOrWhiteSpace($To)) { throw '回滚必须指定目标版本（--to）' }
    $cmd = "cd '" + $Target.RemoteRoot + "' && bash pm.sh rollback " + $Project + " --to " + $To + " --yes"
    Write-PmInfo ('远端：' + $cmd)
    return (Invoke-PmSsh -Target $Target -Command $cmd)
}

function Test-PmEnvironment {
    param([pscustomobject]$Target, [hashtable]$Versions = @{})

    Write-PmInfo ('PowerShell：' + $PSVersionTable.PSVersion.ToString() + '（要求 7.x）')
    Write-PmInfo ('发布包目录：' + (Get-PmDistDir))
    if (Test-Path -LiteralPath (Get-PmToolsScript) -PathType Leaf) {
        Write-PmOk '部署工具就绪：dist/pm-tools/pm.sh'
    }
    else {
        Write-PmWarn '部署工具缺失：dist/pm-tools/pm.sh（先执行 make-release.ps1 -Project tools）'
    }
    foreach ($p in @('main', 'ai')) {
        $v = $Versions[$p]
        if ([string]::IsNullOrWhiteSpace($v)) { continue }
        $pkg = Resolve-PmPackage -Version $v -Project $p -Arch $Target.Arch
        if ($pkg.Ready) { Write-PmOk ('本地包就绪：' + $p + ' ' + $v) }
        else { Write-PmWarn ('本地包缺失：' + $p + ' ' + $v + '（' + $pkg.Dir + '）') }
    }

    $ssh = Test-PmSsh -Target $Target
    if (-not $ssh.Ok) {
        Write-PmFail ('SSH 不可用：' + $ssh.Detail)
        Write-PmInfo '检查：ssh 密钥是否加载（ssh-add -l）、~/.ssh/config 是否有该主机、服务器是否放行'
        return $false
    }
    Write-PmOk ('SSH 可用：' + $Target.Server)

    $r = Invoke-PmSsh -Target $Target -Command ("cd '" + $Target.RemoteRoot + "' && docker compose version && bash pm.sh version") -Capture
    foreach ($line in $r.Output) { Write-Host ('     ' + $line) }
    if ($r.ExitCode -ne 0) {
        Write-PmWarn '远端检查未通过：确认部署根存在、pm.sh 已上传、docker compose v2 可用'
    }
    return ($r.ExitCode -eq 0)
}
