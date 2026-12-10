[CmdletBinding(PositionalBinding = $false)]
param(
    [string[]]$ClassPattern = @(),
    [switch]$All,
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$GradleArgs = @()
)

$ErrorActionPreference = "Stop"

if (-not $All -and $ClassPattern.Count -eq 0) {
    throw "请选择 -ClassPattern 运行局部测试，或 -All 运行完整回归。"
}
if ($All -and $ClassPattern.Count -gt 0) {
    throw "-All 与 -ClassPattern 不能同时使用。"
}
if ($All -and ($GradleArgs | Where-Object { $_ -eq '--tests' -or $_ -like '--tests=*' })) {
    throw "-All 不能与 Gradle --tests 筛选参数同时使用。"
}
$testArgs = @(":app:testDebugUnitTest")
foreach ($pattern in $ClassPattern) {
    if ([string]::IsNullOrWhiteSpace($pattern)) {
        throw "测试类通配符不能为空。"
    }
    $testArgs += @("--tests", $pattern)
}
$testArgs += $GradleArgs

& (Join-Path $PSScriptRoot "gradle.ps1") @testArgs
exit $LASTEXITCODE
