[CmdletBinding()]
param(
    [switch]$Build,
    [ValidateSet("performance", "debug")]
    [string]$Variant = "performance",
    [string]$ApkPath,
    [string]$Repo = "wxz1844113521-lab/MoRead",
    [string]$Tag
)

$ErrorActionPreference = "Stop"

if ([string]::IsNullOrWhiteSpace($Tag)) {
    $Tag = if ($Variant -eq "performance") { "performance-latest" } else { "debug-latest" }
}

$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$gh = Join-Path $root ".tools\bin\gh.exe"
if (-not (Test-Path -LiteralPath $gh)) {
    $ghCommand = Get-Command gh -ErrorAction SilentlyContinue
    if (-not $ghCommand) {
        throw "未找到 GitHub CLI。请将 gh 放到 .tools\bin\gh.exe，或安装并加入 PATH。"
    }
    $gh = $ghCommand.Source
}

& $gh auth status *> $null
if ($LASTEXITCODE -ne 0) {
    throw "GitHub CLI 未登录，请先运行：.\.tools\bin\gh.exe auth login --web"
}

if ($Build) {
    $task = if ($Variant -eq "performance") { ":app:assemblePerformance" } else { ":app:assembleDebug" }
    & (Join-Path $PSScriptRoot "gradle.ps1") $task
    if ($LASTEXITCODE -ne 0) {
        throw "$Variant APK 构建失败。"
    }
}

if ([string]::IsNullOrWhiteSpace($ApkPath)) {
    $apkRelPath = if ($Variant -eq "performance") {
        "app\build\outputs\apk\performance\app-performance.apk"
    } else {
        "app\build\outputs\apk\debug\app-debug.apk"
    }
    $ApkPath = Join-Path $root $apkRelPath
}
if (-not (Test-Path -LiteralPath $ApkPath)) {
    throw "未找到 APK：$ApkPath。请先构建，或传入 -ApkPath。"
}
$ApkPath = (Resolve-Path -LiteralPath $ApkPath).Path

$gradleFile = Get-Content -LiteralPath (Join-Path $root "app\build.gradle.kts") -Raw
$versionName = [regex]::Match($gradleFile, 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
$versionCode = [regex]::Match($gradleFile, 'versionCode\s*=\s*(\d+)').Groups[1].Value
if (-not $versionName -or -not $versionCode) {
    throw "无法从 app/build.gradle.kts 读取 versionName/versionCode。"
}

$toolsDir = Join-Path $root ".tools"
New-Item -ItemType Directory -Force -Path $toolsDir | Out-Null
$assetName = if ($Variant -eq "performance") { "MoRead-performance.apk" } else { "MoRead-debug.apk" }
$asset = Join-Path $toolsDir $assetName
Copy-Item -LiteralPath $ApkPath -Destination $asset -Force

$apk = Get-Item -LiteralPath $asset
$hash = (Get-FileHash -LiteralPath $asset -Algorithm SHA256).Hash
$commit = (& git -C $root rev-parse --short HEAD).Trim()
$dirty = [bool](& git -C $root status --porcelain)
$builtAt = $apk.LastWriteTime.ToString("yyyy-MM-dd HH:mm:ss")
$sourceState = if ($dirty) { "本地工作树有未提交改动" } else { "工作树干净" }

$notesPath = Join-Path $toolsDir "release-notes.md"
$variantLabel = if ($Variant -eq "performance") { "Performance 优化" } else { "Debug" }
$notes = @"
MoRead $versionName $variantLabel 测试包（vc$versionCode）。

- 构建时间：$builtAt（Asia/Shanghai）
- 变体：``$Variant``
- 源码：``$commit``；$sourceState
- APK：$($apk.Length) 字节
- SHA-256：``$hash``
- 签名：Android Debug，仅用于个人侧载测试
- 说明：每次上传会覆盖同名 APK，固定下载地址保持不变。
"@
Set-Content -LiteralPath $notesPath -Value $notes -Encoding utf8

& $gh release view $Tag --repo $Repo *> $null
if ($LASTEXITCODE -eq 0) {
    & $gh release edit $Tag --repo $Repo --title "MoRead $versionName $variantLabel 测试版" --notes-file $notesPath --prerelease
} else {
    & $gh release create $Tag --repo $Repo --target main --title "MoRead $versionName $variantLabel 测试版" --notes-file $notesPath --prerelease
}
if ($LASTEXITCODE -ne 0) {
    throw "创建或更新 Release 失败。"
}

& $gh release upload $Tag $asset --repo $Repo --clobber
if ($LASTEXITCODE -ne 0) {
    throw "上传 APK 失败。"
}

$downloadUrl = "https://github.com/$Repo/releases/download/$Tag/$assetName"
Write-Output "Release：https://github.com/$Repo/releases/tag/$Tag"
Write-Output "下载：$downloadUrl"
Write-Output "SHA-256：$hash"
