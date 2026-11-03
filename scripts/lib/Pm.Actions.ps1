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

    # Windows 打包 / scp 常把可执行位丢掉（服务端变成 -rw-rw-rw- → ./pm.sh: Permission denied）。
    # 工具内部一律 `bash pm.sh`，不依赖执行位；但用户直接 ./pm.sh 也应该能跑，所以上传后统一补 x。
    $fx = Invoke-PmSsh -Target $Target -Command ("chmod 755 '" + $Target.RemoteRoot + "/pm.sh'") -Capture
    if ($fx.ExitCode -ne 0) {
        Write-PmWarn 'chmod 755 pm.sh 失败（不影响 bash pm.sh 调用）；可稍后在服务器手工执行'
    }
    else {
        Write-PmInfo '已确保 pm.sh 可执行（chmod 755）'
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
    param([pscustomobject]$Target, [hashtable]$Versions = @{}, [switch]$SkipLocal)

    $arch = 'aarch64'
    if ($null -ne $Target) { $arch = $Target.Arch }

    if (-not $SkipLocal) {
        Write-PmTitle '本机'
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
            $pkg = Resolve-PmPackage -Version $v -Project $p -Arch $arch
            if ($pkg.Ready) { Write-PmOk ('本地包就绪：' + $p + ' ' + $v) }
            else { Write-PmWarn ('本地包缺失：' + $p + ' ' + $v + '（' + $pkg.Dir + '）') }
        }
    }

    # 还没配服务器：不抛异常，直接给"从零配 SSH"的四步
    if ($null -eq $Target) {
        Write-PmWarn '还没有配置服务器，连通性检查已跳过（菜单 8 填写 user@host）'
        Write-PmInfo '首次配 SSH 免密（只需一次，Windows 没有 ssh-copy-id；内网 SSH 端口是 522，不是 22）：'
        Write-PmInfo '  1) 生成密钥：      ssh-keygen -t ed25519 -C "pm-deploy"'
        Write-PmInfo '  2) 装到服务器（cmd）： type "%USERPROFILE%\.ssh\id_ed25519.pub" | ssh -p 522 <user>@<host> "mkdir -p ~/.ssh; cat >> ~/.ssh/authorized_keys; chmod 700 ~/.ssh; chmod 600 ~/.ssh/authorized_keys"'
        Write-PmInfo '     PowerShell 7 把 %USERPROFILE% 换成 $env:USERPROFILE（cmd 里不能用 $env:）'
        Write-PmInfo '  3) 验证免密：      ssh -p 522 -o BatchMode=yes <user>@<host> "echo ok"   # 必须不提示密码'
        Write-PmInfo '  4) 回菜单 8 填：   user@host（多台逗号分隔，可带 :端口，如 lhim@10.254.208.86:522）/ 部署根 / 端口 522 / 私钥'
        Write-PmInfo '  多台服务器：同一把公钥分别装到每台即可，不用重新生成密钥；端口不同就在地址后带 :端口'
        Write-PmInfo '填完再按 9，会真的测 SSH、SCP 与远端 docker（不是只看配置）。'
        return $false
    }

    Write-PmTitle ('连通性：' + $Target.Server)
    $ssh = Test-PmSsh -Target $Target
    if (-not $ssh.Ok) {
        Write-PmFail ('SSH 不可用：' + $ssh.Detail)
        foreach ($hint in (Get-PmSshHints $ssh.Detail)) { Write-PmInfo ('  · ' + $hint) }
        return $false
    }
    Write-PmOk 'SSH 可用（密钥免密）'

    # SCP 实测：传一个探针文件上去再删掉。ssh 通不代表 scp 通（权限/磁盘/被禁用都可能）
    $leaf = '.pm-scp-probe-' + [guid]::NewGuid().ToString('N').Substring(0, 8) + '.txt'
    $local = Join-Path ([System.IO.Path]::GetTempPath()) $leaf
    $scpOk = $false
    try {
        Set-Content -LiteralPath $local -Value ('pm scp probe ' + (Get-Date -Format 's')) -Encoding utf8
        $scp = Invoke-PmScp -Target $Target -LocalPath $local
        if ($scp.ExitCode -ne 0) {
            Write-PmFail 'SCP 上传失败：ssh 能连但传不了文件（部署根不可写 / 磁盘满 / scp 被禁）'
        }
        else {
            $scpOk = $true
            $remoteProbe = $Target.RemoteRoot.TrimEnd('/') + '/' + $leaf
            $null = Invoke-PmSsh -Target $Target -Command ("rm -f '" + $remoteProbe + "'") -Capture
            Write-PmOk 'SCP 可写（已上传探针并删除）'
        }
    }
    finally {
        if (Test-Path -LiteralPath $local) { Remove-Item -LiteralPath $local -Force -ErrorAction SilentlyContinue }
    }

    $cmd = "cd '" + $Target.RemoteRoot + "' 2>/dev/null || { echo REMOTE_ROOT_MISSING; exit 3; }; " +
    "docker compose version 2>/dev/null || echo DOCKER_COMPOSE_MISSING; " +
    "bash pm.sh version 2>/dev/null || echo PM_SH_MISSING; " +
    "test -x pm.sh && echo PM_SH_EXECUTABLE || echo PM_SH_NOT_EXECUTABLE; " +
    "df -h . | tail -1; " +
    "test -w . && echo WRITABLE || echo NOT_WRITABLE"
    $r = Invoke-PmSsh -Target $Target -Command $cmd -Capture
    $text = ($r.Output -join "`n")
    foreach ($line in $r.Output) { Write-PmInfo ('  ' + $line) }

    $remoteOk = $true
    if ($text -match 'REMOTE_ROOT_MISSING') {
        $remoteOk = $false
        Write-PmFail ('部署根不存在：' + $Target.RemoteRoot + '（先在服务器 mkdir -p，或上传工具/应用包）')
    }
    if ($text -match 'DOCKER_COMPOSE_MISSING') {
        $remoteOk = $false
        Write-PmFail '远端 docker compose v2 不可用（服务器没装或路径不在 PATH）'
    }
    if ($text -match 'PM_SH_MISSING') {
        $remoteOk = $false
        Write-PmWarn '远端没有 pm.sh：先上传部署工具包（dist/pm-tools/pm.sh）'
    }
    elseif ($text -match 'PM_SH_NOT_EXECUTABLE') {
        Write-PmWarn 'pm.sh 没有执行位：./pm.sh 会报 Permission denied；执行 chmod 755 ./pm.sh（或始终用 bash pm.sh）'
        Write-PmInfo '  重跑一次「上传」也会自动补执行位（Invoke-PmUpload 已内建 chmod 755）'
    }
    if ($text -match 'NOT_WRITABLE') {
        $remoteOk = $false
        Write-PmFail ('部署根不可写：检查属主/权限（' + $Target.RemoteRoot + '）')
    }
    if ($text -match 'WRITABLE' -and $remoteOk) { Write-PmOk '远端部署根可写' }

    return ($ssh.Ok -and $scpOk -and $remoteOk -and ($r.ExitCode -eq 0))
}
