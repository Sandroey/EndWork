# make-package.ps1 · 打包当前版本
#
# 用法：
#   powershell -ExecutionPolicy Bypass -File D:\EndWork\tools\make-package.ps1
#   powershell -ExecutionPolicy Bypass -File ... -Version v3.2 -Out D:\EndWork\package
#
# 只打源码与文档（md / docx / brand），排除 .env、构建产物、缓存、venv、截图大图。
# 产出：<Out>\MPfor200-<Version>-src-<Date>.zip

param(
    [string]$Root    = 'D:\EndWork',
    [string]$OutDir  = 'D:\EndWork\package',
    [string]$Version = 'v3.2',
    [string]$Date    = (Get-Date -Format 'yyyyMMdd')
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

$top = "MPfor200-$Version"
$zipPath = Join-Path $OutDir "$top-src-$Date.zip"

$include = @(
    'README.md',
    'project/README.md',
    'project/pyproject.toml',
    'project/.gitignore',
    'project/backend/app',
    'project/backend/tests',
    'project/backend/tools',
    'project/backend/requirements.txt',
    'project/backend/requirements-dev.txt',
    'project/backend/.env.example',
    'project/backend/static/uploads/.gitkeep',
    'project/database',
    'project/tools/gradle-fix.ps1',
    'project/MPfor200/build.gradle.kts',
    'project/MPfor200/settings.gradle.kts',
    'project/MPfor200/gradle.properties',
    'project/MPfor200/gradlew',
    'project/MPfor200/gradlew.bat',
    'project/MPfor200/local.properties.example',
    'project/MPfor200/.gitignore',
    'project/MPfor200/gradle',
    'project/MPfor200/app/build.gradle.kts',
    'project/MPfor200/app/proguard-rules.pro',
    'project/MPfor200/app/.gitignore',
    'project/MPfor200/app/src',
    'project/MPfor200/core/build.gradle',
    'project/MPfor200/core/.gitignore',
    'project/MPfor200/core/src',
    'docs/MIGRATION-20261120.md',
    'docs/brand',
    'tools/crop_tool.py',
    'tools/make-package.ps1'
)

# 目录/文件排除规则
$excludeRe = '\\(build|\.gradle|\.kotlin|\.idea|__pycache__|\.pytest_cache|\.venv)(\\|$)|\\\.env$|\\local\.properties$|\.log$'

$files = New-Object System.Collections.Generic.List[System.IO.FileInfo]
foreach ($rel in $include) {
    $full = Join-Path $Root $rel
    if (-not (Test-Path -LiteralPath $full)) { Write-Warning "缺失，跳过：$rel"; continue }
    if ((Get-Item -LiteralPath $full).PSIsContainer) {
        Get-ChildItem -LiteralPath $full -Recurse -File -Force | ForEach-Object { $files.Add($_) }
    } else {
        $files.Add((Get-Item -LiteralPath $full))
    }
}
# 文档：只收 md / docx
$docsDir = Join-Path $Root 'docs'
Get-ChildItem -LiteralPath $docsDir -File | Where-Object { $_.Extension -in '.md', '.docx' } | ForEach-Object { $files.Add($_) }

$files = $files |
    Where-Object { $_.FullName -notmatch $excludeRe -and $_.Name -ne '.env' -and $_.Name -ne 'local.properties' } |
    Where-Object { -not ($_.DirectoryName -like '*static\uploads*' -and $_.Name -ne '.gitkeep') } |
    Sort-Object FullName -Unique

if (Test-Path -LiteralPath $zipPath) { Remove-Item -LiteralPath $zipPath -Force }
if (-not (Test-Path -LiteralPath $OutDir)) { New-Item -ItemType Directory -Path $OutDir | Out-Null }

$archive = [System.IO.Compression.ZipFile]::Open($zipPath, 'Create')
try {
    $rootLen = (Resolve-Path -LiteralPath $Root).Path.Length + 1
    foreach ($f in $files) {
        $entryName = "$top/" + $f.FullName.Substring($rootLen).Replace('\', '/')
        [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, $f.FullName, $entryName, 'Optimal')
    }
} finally {
    $archive.Dispose()
}

$sizeMb = [math]::Round((Get-Item -LiteralPath $zipPath).Length / 1MB, 2)
$hash = (Get-FileHash -LiteralPath $zipPath -Algorithm SHA256).Hash
Write-Host ("打包完成：{0}" -f $zipPath)
Write-Host ("文件数：{0}  大小：{1} MB" -f $files.Count, $sizeMb)
Write-Host ("SHA256：{0}" -f $hash)