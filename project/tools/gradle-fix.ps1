#Requires -Version 5.1
<#
.SYNOPSIS
    修复 Gradle Wrapper 下载超时（国内网络访问 services.gradle.org 失败）。

.DESCRIPTION
    为什么换个地址就会重新下载：
        Gradle Wrapper 把发行包缓存在
            %USERPROFILE%\.gradle\wrapper\dists\<发行包名>\<URL哈希>\
        其中 哈希 = MD5(distributionUrl) 的 36 进制表示。
        所以"缓存命中"和"下载地址"是强绑定的 —— 版本号一样、地址不一样，
        就会被当成一次全新的下载。

    本脚本做三件事：
        1. 扫描给定目录下所有 gradle-wrapper.properties，打印当前地址
        2. 算出该地址对应的缓存目录，判断本地是否已经下好
        3. 加 -Apply 时，改成本机已缓存的镜像地址，并把超时从 10s 提到 120s

.PARAMETER Root
    要扫描的根目录。

.PARAMETER Apply
    真正写入修改（默认只报告）。

.PARAMETER SelfTest
    用两个已知哈希校验算法实现，不改任何文件。

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File tools\fix-gradle-wrapper.ps1 -SelfTest

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File tools\fix-gradle-wrapper.ps1 -Root D:\AndroidStudioProjects\200MP

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File tools\fix-gradle-wrapper.ps1 -Root D:\AndroidStudioProjects\200MP -Apply
#>

param(
    [string[]]$Root = @("$env:USERPROFILE\AndroidStudioProjects", "D:\AndroidStudioProjects"),
    [switch]$Apply,
    [switch]$SelfTest
)

$ErrorActionPreference = 'Stop'

$MIRRORS = @(
    'https://mirrors.cloud.tencent.com/gradle/gradle-{0}-bin.zip',
    'https://mirrors.huaweicloud.com/gradle/gradle-{0}-bin.zip'
)

function Get-GradleDistHash {
    param([Parameter(Mandatory)][string]$Url)

    $md5 = [System.Security.Cryptography.MD5]::Create()
    try {
        $bytes = $md5.ComputeHash([System.Text.Encoding]::UTF8.GetBytes($Url))
    } finally {
        $md5.Dispose()
    }

    # Gradle 用 new BigInteger(1, digest)：大端无符号。
    # .NET 的 BigInteger(byte[]) 是小端有符号，所以反转并补一个 0 字节。
    $len = $bytes.Length
    $le = New-Object 'byte[]' ($len + 1)
    for ($i = 0; $i -lt $len; $i++) { $le[$i] = $bytes[$len - 1 - $i] }
    $le[$len] = 0
    $big = [System.Numerics.BigInteger]::new([byte[]]$le)

    $digits = '0123456789abcdefghijklmnopqrstuvwxyz'
    $sb = New-Object System.Text.StringBuilder
    $zero = [System.Numerics.BigInteger]::Zero
    $base = [System.Numerics.BigInteger]36
    while ($big -gt $zero) {
        $q = [System.Numerics.BigInteger]::Divide($big, $base)
        $rem = [int]($big - $q * $base)
        [void]$sb.Insert(0, $digits[$rem])
        $big = $q
    }
    if ($sb.Length -eq 0) { return '0' }
    return $sb.ToString()
}

function Test-CacheReady {
    param([Parameter(Mandatory)][string]$Url)
    $hash = Get-GradleDistHash -Url $Url
    $name = ($Url -split '/')[-1] -replace '\.zip$', ''
    $dir = Join-Path (Join-Path "$env:USERPROFILE\.gradle\wrapper\dists" $name) $hash
    return [pscustomobject]@{
        Hash  = $hash
        Dir   = $dir
        Ready = (Test-Path -LiteralPath (Join-Path $dir "$name.zip.ok"))
    }
}

# ---------------- 自检 ----------------
if ($SelfTest) {
    Write-Host "自检：用实测得到的两个已知哈希验证算法" -ForegroundColor Cyan
    $cases = @(
        @{ Url = 'https://mirrors.cloud.tencent.com/gradle/gradle-9.4.1-bin.zip'; Expect = '45w7kj7s8jzqenl33wrwa0aoj' },
        @{ Url = 'https://services.gradle.org/distributions/gradle-9.3.0-bin.zip'; Expect = '79n14ral3mx1ozqr3csh2u872' }
    )
    $allOk = $true
    foreach ($c in $cases) {
        $got = Get-GradleDistHash -Url $c.Url
        $ok = ($got -eq $c.Expect)
        if (-not $ok) { $allOk = $false }
        $tag = 'FAIL'
        if ($ok) { $tag = 'PASS' }
        Write-Host ("  [{0}] {1}" -f $tag, $c.Url)
        Write-Host ("        期望 {0}" -f $c.Expect)
        Write-Host ("        实得 {0}" -f $got)
    }
    if ($allOk) {
        Write-Host ""
        Write-Host "算法实现正确。" -ForegroundColor Green
        exit 0
    }
    Write-Host ""
    Write-Host "算法有误，请勿使用 -Apply。" -ForegroundColor Red
    exit 1
}

# ---------------- 扫描 ----------------
Write-Host "Gradle 缓存根目录：$env:USERPROFILE\.gradle\wrapper\dists"
Write-Host ""

$files = @()
foreach ($r in $Root) {
    foreach ($one in ($r -split ',')) {
        $one = $one.Trim()
        if (-not $one -or -not (Test-Path -LiteralPath $one)) { continue }
        $files += Get-ChildItem -LiteralPath $one -Recurse -Filter 'gradle-wrapper.properties' -File -Force -ErrorAction SilentlyContinue |
            Where-Object { $_.FullName -notmatch '\\wrapper\\dists\\' }
    }
}
$files = $files | Sort-Object FullName -Unique

if (-not $files) {
    Write-Host "没有找到 gradle-wrapper.properties。" -ForegroundColor Yellow
    Write-Host "请用 -Root 指定工程目录，例如：" -ForegroundColor Yellow
    Write-Host '  powershell -ExecutionPolicy Bypass -File tools\fix-gradle-wrapper.ps1 -Root D:\AndroidStudioProjects\200MP' -ForegroundColor Yellow
    exit 0
}

Write-Host ("找到 {0} 个 Gradle 工程：" -f $files.Count) -ForegroundColor Cyan
Write-Host ""

$changed = 0
foreach ($f in $files) {
    $text = [System.IO.File]::ReadAllText($f.FullName, [System.Text.Encoding]::UTF8)
    $m = [regex]::Match($text, 'distributionUrl=(.+)')
    if (-not $m.Success) { continue }

    $current = $m.Groups[1].Value.Trim()
    $current = $current -replace '\\:', ':' -replace '\\', ''

    $verMatch = [regex]::Match($current, 'gradle-([\d.]+)-(?:bin|all)\.zip')
    $version = ''
    if ($verMatch.Success) { $version = $verMatch.Groups[1].Value }

    $cache = Test-CacheReady -Url $current
    $state = '需下载'
    $color = 'Yellow'
    if ($cache.Ready) {
        $state = '已缓存'
        $color = 'Green'
    }

    Write-Host ("[{0}] {1}" -f $state, $f.FullName) -ForegroundColor $color
    Write-Host ("    版本   {0}" -f $version)
    Write-Host ("    地址   {0}" -f $current)

    if ($cache.Ready) {
        Write-Host "    结论   本地已有完整发行包，无需联网" -ForegroundColor Green
        Write-Host ""
        continue
    }

    $replacement = $null
    foreach ($tpl in $MIRRORS) {
        $candidate = $tpl -f $version
        $c = Test-CacheReady -Url $candidate
        if ($c.Ready) {
            $replacement = $candidate
            break
        }
    }

    if ($replacement) {
        Write-Host ("    建议改为（本机已缓存）：{0}" -f $replacement) -ForegroundColor Cyan
        if ($Apply) {
            Copy-Item -LiteralPath $f.FullName -Destination ("{0}.bak" -f $f.FullName) -Force
            $escaped = $replacement -replace ':', '\:'
            $newText = [regex]::Replace($text, 'distributionUrl=(.+)', "distributionUrl=$escaped")
            $newText = [regex]::Replace($newText, 'networkTimeout=\d+', 'networkTimeout=120000')
            [System.IO.File]::WriteAllText($f.FullName, $newText, (New-Object System.Text.UTF8Encoding($false)))
            Write-Host "    已修改（原文件备份为 .bak）" -ForegroundColor Green
            $changed++
        }
    } else {
        Write-Host "    本机没有同版本的镜像缓存" -ForegroundColor Yellow
        Write-Host ("    手动做法：下载 {0}" -f ($MIRRORS[0] -f $version))
        Write-Host ("    放到目录：{0}" -f $cache.Dir)
    }
    Write-Host ""
}

if (-not $Apply) {
    Write-Host "这是只读报告。加 -Apply 才会修改文件。" -ForegroundColor Cyan
} else {
    Write-Host ("已修改 {0} 个工程。" -f $changed) -ForegroundColor Green
}