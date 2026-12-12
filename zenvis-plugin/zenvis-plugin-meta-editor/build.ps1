param(
    [string]$PluginRoot
)

$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$RepoDir = $PSScriptRoot
$ConfigPath = Join-Path $RepoDir "build.conf"

if (-not (Test-Path $ConfigPath)) {
    throw "缺少构建配置：$ConfigPath"
}

$Config = @{}
Get-Content $ConfigPath -Encoding UTF8 | ForEach-Object {
    if ($_ -match '^\s*([A-Za-z_][A-Za-z0-9_]*)=(.*)$') {
        $Config[$matches[1]] = $matches[2].Trim()
    }
}

$PluginDir = $Config["PLUGIN_DIR"]
if (-not $PluginDir) { throw "build.conf 必须声明 PLUGIN_DIR" }
if (-not $PluginRoot) { $PluginRoot = $PluginDir }
if ($PluginRoot -ne $PluginDir) {
    throw "当前仓库只支持构建 $PluginDir，收到：$PluginRoot"
}

$PluginPath = Join-Path $RepoDir $PluginDir
$IndexPath = Join-Path $PluginPath "index.json"
if (-not (Test-Path $IndexPath)) { throw "插件描述不存在：$IndexPath" }
$Index = Get-Content $IndexPath -Raw -Encoding UTF8 | ConvertFrom-Json
$PluginVersion = [string]$Index.version
$PackageName = [string]$Index.package_name
if (-not $PluginVersion -or -not $PackageName) {
    throw "无法从 index.json 读取 version 或 package_name"
}

$WebDir = Join-Path $RepoDir "web-src"
if (-not (Test-Path (Join-Path $WebDir "package.json"))) {
    throw "前端工程不存在：$WebDir"
}
if (-not (Test-Path (Join-Path $WebDir "node_modules"))) {
    Push-Location $WebDir
    try {
        & npm ci --no-audit --no-fund
        if ($LASTEXITCODE -ne 0) { throw "npm ci 失败" }
    } finally {
        Pop-Location
    }
}
Push-Location $WebDir
try {
    & npm run build
    if ($LASTEXITCODE -ne 0) { throw "前端构建失败" }
} finally {
    Pop-Location
}

$HtmlEntry = Join-Path $PluginPath "04_ui/html-page/meta-editor/index.html"
if (-not (Test-Path $HtmlEntry)) { throw "静态页面不存在：$HtmlEntry" }

$Sections = @("00_doc","01_meta","02_push-task","03_api","04_ui","05_dashboard","06_menu","07_mcp","08_rag","09_skill")
foreach ($Section in $Sections) {
    if (-not (Test-Path (Join-Path $PluginPath $Section))) {
        throw "插件目录缺少 $Section"
    }
}
$IconFile = Join-Path $PluginPath "icon.png"
if (-not (Test-Path $IconFile)) { throw "插件缺少 icon.png" }
if ((Get-Item $IconFile).Length -gt 40960) { throw "icon.png 超过 40 KB" }
$SourceFiles = Get-ChildItem $PluginPath -Recurse -File | Where-Object {
    $_.Extension -in @(".ts", ".vue", ".map")
}
if ($SourceFiles) { throw "插件目录不得包含前端源码或源码映射" }

$JarDir = Join-Path $PluginPath "03_api"
$JarCount = @(Get-ChildItem $JarDir -Filter "*.jar" -File -ErrorAction SilentlyContinue).Count
if ($JarCount -gt 1) { throw "03_api 根目录最多允许一个 JAR，当前为 $JarCount" }

$ArchiveName = ($PackageName -replace '\.', '-') + "-$PluginVersion.tar.gz"
$ArchivePath = Join-Path $RepoDir $ArchiveName
if (Test-Path $ArchivePath) { Remove-Item $ArchivePath -Force }

$PackageEntries = @(
    Get-ChildItem -LiteralPath $PluginPath -Force | Where-Object {
        $_.Name -notin @(".DS_Store", ".git", "api-src", "target", "build.log") -and
        $_.Name -notlike "*.tar" -and
        $_.Name -notlike "*.tar.gz"
    } | ForEach-Object { $_.Name }
)
if ($PackageEntries.Count -eq 0) { throw "插件目录没有可打包内容：$PluginPath" }

Push-Location $PluginPath
try {
    & tar -czf $ArchivePath --exclude=".DS_Store" --exclude=".git" --exclude="api-src" --exclude="target" --exclude="build.log" --exclude="*.tar.gz" @PackageEntries
    if ($LASTEXITCODE -ne 0) { throw "归档失败" }
} finally {
    Pop-Location
}

$ArchiveList = & tar -tzf $ArchivePath
if ($LASTEXITCODE -ne 0) { throw "无法读取归档：$ArchivePath" }
if (-not ($ArchiveList -contains "index.json")) { throw "归档根目录缺少 index.json" }
if ($ArchiveList | Where-Object { $_ -match "^(\.|\./)$" -or $_ -match "^\./" }) {
    throw "归档包含 ZenVis 不接受的点目录条目"
}
if ($ArchiveList | Where-Object { $_ -match "(^|/)(\.git|api-src|target)(/|$)|(^|/)\.DS_Store$|build\.log$|\.tar\.gz$" }) {
    throw "归档包含不允许发布的文件"
}
if ($ArchiveList | Where-Object { $_ -match "(^|/)(web-src|node_modules)(/|$)|\.(ts|vue|map)$" }) {
    throw "归档包含源码、依赖目录或源码映射"
}
foreach ($Entry in @("index.json","icon.png","README.md","00_doc/README.md","02_push-task/config.json","06_menu/config.json","07_mcp/config.json","08_rag/config.json")) {
    if (-not ($ArchiveList -contains $Entry)) { throw "归档缺少 $Entry" }
}
foreach ($Section in $Sections) {
    if (-not ($ArchiveList -contains "$Section/")) { throw "归档缺少 $Section/" }
}

Write-Host "构建完成：$ArchivePath"
