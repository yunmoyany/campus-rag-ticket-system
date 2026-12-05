#Requires -Version 7.0
<#
.SYNOPSIS
  将本地 backend/data/pdf-origin 同步到服务器 /opt/campus-qa/data/pdf-origin（因 backend/data/ 已在 .gitignore 忽略）。

.EXAMPLE
  .\deploy\sync-pdf-origin.ps1 -Server root@YOUR_SERVER_IP -IdentityFile ~\.ssh\campus_server
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory, Position = 0)][string]$Server,
    [string]$IdentityFile,
    [string]$RemoteDir = '/opt/campus-qa/data/pdf-origin'
)

$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$localDir = Join-Path $repoRoot 'backend\data\pdf-origin'
if (-not (Test-Path -LiteralPath $localDir)) {
    throw "找不到本地 PDF 原件目录：$localDir，请先运行 python tools/attach_pdf_origin.py"
}

$count = (Get-ChildItem -LiteralPath $localDir -Recurse -File -Filter *.pdf).Count
Write-Host "==> 准备同步 $count 份 PDF 原件到 ${Server}:${RemoteDir}" -ForegroundColor Cyan

$sshArgs = @('-o', 'BatchMode=yes', '-o', 'ConnectTimeout=20', '-o', 'ServerAliveInterval=30', '-o', 'StrictHostKeyChecking=accept-new')
if ($IdentityFile) {
    $key = (Resolve-Path $IdentityFile -ErrorAction SilentlyContinue)
    if (-not $key) { throw "找不到私钥：$IdentityFile" }
    $sshArgs += @('-i', $key.Path, '-o', 'IdentitiesOnly=yes')
}

$tarCmd = (Get-Command tar.exe -ErrorAction Stop).Source
& ssh @sshArgs $Server "mkdir -p '$RemoteDir'"
if ($LASTEXITCODE -ne 0) { throw "远程创建目录失败：$RemoteDir" }

& $tarCmd -C $localDir -cf - . | & ssh @sshArgs $Server "tar -C '$RemoteDir' -xf -"
if ($LASTEXITCODE -ne 0) { throw "同步 PDF 原件失败（exit $LASTEXITCODE）" }

Write-Host "完成：已同步 $count 份 PDF 原件到 ${Server}:${RemoteDir}" -ForegroundColor Green
