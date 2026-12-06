$ErrorActionPreference = "Stop"

$RepoDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$Conf = Get-Content (Join-Path $RepoDir "build.conf") | Where-Object { $_ -match "=" }
$Config = @{}
foreach ($line in $Conf) {
    $parts = $line.Split("=", 2)
    $Config[$parts[0].Trim()] = $parts[1].Trim()
}
$PluginDir = $Config["PLUGIN_DIR"]
$ApiDir = $Config["API_DIR"]
$ApiArtifact = $Config["API_ARTIFACT"]
$AgentDir = if ($Config["AGENT_DIR"]) { $Config["AGENT_DIR"] } else { "agent" }

$PluginPath = Join-Path $RepoDir $PluginDir
$AgentPath = Join-Path $RepoDir $AgentDir
$DownloadPath = Join-Path $PluginPath "04_ui/html-page/node-manager/downloads"
$Index = Get-Content (Join-Path $PluginPath "index.json") -Raw | ConvertFrom-Json
$Version = $Index.version
$PackageName = $Index.package_name

$VersionSource = Get-Content (Join-Path $AgentPath "internal/version/version.go") -Raw
if ($VersionSource -notmatch 'var Version = "([^"]+)"') {
    throw "无法读取 Agent 版本"
}
if ($Matches[1] -ne $Version) {
    throw "版本不一致：index.json=$Version，agent=$($Matches[1])"
}

New-Item -ItemType Directory -Force -Path $DownloadPath | Out-Null
New-Item -ItemType Directory -Force -Path (Join-Path $AgentPath "dist") | Out-Null
Get-ChildItem $DownloadPath -Filter "znm-agent-*" -ErrorAction SilentlyContinue | Remove-Item -Force
Remove-Item (Join-Path $DownloadPath "SHA256SUMS") -ErrorAction SilentlyContinue

$Targets = @(
    @("linux", "amd64", "znm-agent-linux-amd64"),
    @("linux", "arm64", "znm-agent-linux-arm64"),
    @("windows", "amd64", "znm-agent-windows-amd64.exe"),
    @("darwin", "amd64", "znm-agent-darwin-amd64"),
    @("darwin", "arm64", "znm-agent-darwin-arm64")
)

Push-Location $AgentPath
try {
    foreach ($target in $Targets) {
        $env:CGO_ENABLED = "0"
        $env:GOOS = $target[0]
        $env:GOARCH = $target[1]
        $output = Join-Path (Join-Path $AgentPath "dist") $target[2]
        go build -trimpath `
            -ldflags "-s -w -X github.com/coolxer/znm-agent/internal/version.Version=$Version" `
            -o $output ./cmd/znm-agent
        Copy-Item $output (Join-Path $DownloadPath $target[2]) -Force
        Write-Host "built $($target[0])/$($target[1])"
    }
} finally {
    Pop-Location
}

$hashLines = Get-ChildItem $DownloadPath -Filter "znm-agent-*" | ForEach-Object {
    $hash = (Get-FileHash $_.FullName -Algorithm SHA256).Hash.ToLower()
    "$hash  $($_.Name)"
}
$hashLines | Set-Content (Join-Path $DownloadPath "SHA256SUMS") -Encoding ASCII

Push-Location (Join-Path $RepoDir $ApiDir)
try {
    mvn clean package
} finally {
    Pop-Location
}
$BuiltJar = Join-Path (Join-Path (Join-Path $RepoDir $ApiDir) "target") "$ApiArtifact-$Version.jar"
if (!(Test-Path $BuiltJar)) {
    throw "API 产物不存在：$BuiltJar"
}
$JarEntries = & jar tf $BuiltJar
if ($JarEntries | Where-Object { $_ -like "BOOT-INF/*" }) {
    throw "动态 API 必须是薄 JAR，不能包含 BOOT-INF"
}
$ApiPath = Join-Path $PluginPath "03_api"
New-Item -ItemType Directory -Force -Path $ApiPath | Out-Null
Get-ChildItem $ApiPath -Filter "*.jar" -ErrorAction SilentlyContinue | Remove-Item -Force
Copy-Item $BuiltJar $ApiPath -Force

$ArchiveName = "$($PackageName.Replace('.', '-'))-$Version.tar.gz"
$ArchivePath = Join-Path $RepoDir $ArchiveName
Remove-Item $ArchivePath -ErrorAction SilentlyContinue
$PackageEntries = Get-ChildItem -LiteralPath $PluginPath -Force |
    Where-Object {
        $_.Name -notin @(".DS_Store", ".git", "api-src", "target", "build.log") -and
        $_.Name -notlike "*.tar" -and $_.Name -notlike "*.tar.gz"
    } |
    Select-Object -ExpandProperty Name
tar -czf $ArchivePath --exclude=".DS_Store" --exclude=".git" --exclude="target" `
    --exclude="api-src" --exclude="build.log" -C $PluginPath @PackageEntries
$ArchiveList = & tar -tzf $ArchivePath
if (-not ($ArchiveList -contains "index.json")) {
    throw "归档根目录缺少 index.json"
}
if ($ArchiveList | Where-Object { $_ -match "^(\./|\.$)" }) {
    throw "归档包含 ZenVis 不接受的点目录条目"
}
if ($ArchiveList | Where-Object {
        $_ -match "(^|/)(\.git|api-src|target|agent)(/|$)" -or
        $_ -match "(^|/)\.DS_Store$" -or $_ -match "build\.log$"
    }) {
    throw "归档包含不允许发布的文件"
}
foreach ($name in @("znm-agent-linux-amd64", "znm-agent-linux-arm64",
        "znm-agent-windows-amd64.exe", "znm-agent-darwin-amd64",
        "znm-agent-darwin-arm64", "SHA256SUMS")) {
    if (-not ($ArchiveList -contains "04_ui/html-page/node-manager/downloads/$name")) {
        throw "归档缺少 Agent 产物：$name"
    }
}
Write-Host "构建完成：$ArchivePath"
