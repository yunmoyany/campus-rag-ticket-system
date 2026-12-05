$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '../frontend')
if (-not (Test-Path 'node_modules')) {
    npm.cmd install --registry https://registry.npmjs.org
    if ($LASTEXITCODE -ne 0) { throw 'npm install failed' }
}
npm.cmd run dev -- --host 127.0.0.1
exit $LASTEXITCODE

