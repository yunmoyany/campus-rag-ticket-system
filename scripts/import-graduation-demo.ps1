param([string]$BaseUrl = 'http://127.0.0.1:8080/api')
$ErrorActionPreference = 'Stop'
Write-Output '旧的虚构演示资料已停用，改为导入北京大学公开资料。'
& (Join-Path $PSScriptRoot 'import-pku-library.ps1') -BaseUrl $BaseUrl -SampleDir 'docs/samples/pku-library'
& (Join-Path $PSScriptRoot 'import-pku-library.ps1') -BaseUrl $BaseUrl -SampleDir 'docs/samples/pku-campus'
