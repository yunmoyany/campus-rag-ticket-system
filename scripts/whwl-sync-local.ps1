param(
    [string]$Profile = 'deepseek-test',
    [switch]$SkipBuild
)
<#
一次完成“本地 deepseek-test 知识库同步”：
  1. 停 dev（释放 H2 文件锁）
  2. 用临时管理员 kb_importer 登录（库内 admin 密码未知，不改动原账号）
  3. 启动 dev 并等待就绪
  4. 以 -Replace -Prune 覆盖导入 docs/samples/whwl-campus/*.txt
  5. 停 dev、删除临时管理员及其会话、再启动 dev
缺点：脚本会重启两次服务（H2 单文件锁导致必须如此）。失败时保留临时账号，便于排查。
#>
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$java = (Get-Command java -ErrorAction Stop).Source
$h2Jar = Get-ChildItem "$env:USERPROFILE\.m2\repository\com\h2database" -Recurse -Filter 'h2-*.jar' |
    Sort-Object FullName -Descending | Select-Object -First 1 -ExpandProperty FullName
$cryptoJar = Get-ChildItem "$env:USERPROFILE\.m2\repository\org\springframework\security\spring-security-crypto" -Recurse -Filter 'spring-security-crypto-*.jar' |
    Sort-Object FullName -Descending | Select-Object -First 1 -ExpandProperty FullName
$jclJar = Get-ChildItem "$env:USERPROFILE\.m2\repository\org\springframework\spring-jcl" -Recurse -Filter 'spring-jcl-*.jar' |
    Sort-Object FullName -Descending | Select-Object -First 1 -ExpandProperty FullName
if (-not $h2Jar -or -not $cryptoJar -or -not $jclJar) { throw 'H2 / spring-security-crypto / spring-jcl jar not found in ~/.m2' }

$dbName = switch ($Profile) {
    'deepseek-test' { 'campus-deepseek-test' }
    'demo' { 'campus-demo' }
    'local-ai' { 'campus-ai' }
    default { throw "Unsupported profile for this helper: $Profile" }
}
$dbUrl = "jdbc:h2:file:./data/$dbName;MODE=MySQL;DATABASE_TO_LOWER=TRUE"
$password = 'KbImport#' + ([guid]::NewGuid().ToString('N').Substring(0,10))

function Invoke-Sql([string]$sql) {
    & $java -cp $h2Jar org.h2.tools.Shell -url $dbUrl -user sa -password '' -sql $sql 2>&1 |
        Where-Object { $_ -notmatch 'Picked up JAVA_TOOL_OPTIONS' }
}

function Wait-DevReady([int]$timeoutSeconds = 120) {
    $deadline = (Get-Date).AddSeconds($timeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        try {
            $info = Invoke-RestMethod 'http://127.0.0.1:8080/api/auth/info' -TimeoutSec 2
            if ($info.code -eq 200) { return }
        } catch { }
        Start-Sleep -Milliseconds 800
    }
    throw 'dev did not become ready in time; check .runtime/backend.log'
}

Write-Output "[1/6] stopping dev"
& (Join-Path $PSScriptRoot 'stop-dev.ps1') | Out-Null
Start-Sleep -Seconds 3

Write-Output "[2/6] creating temporary admin in $dbName"
$hash = (& $java -cp "$cryptoJar;$jclJar" (Join-Path $root 'tools/BcryptGen.java') --gen $password 2>$null |
    Where-Object { $_ -match '^\$2a\$' })
if (-not $hash) { throw 'bcrypt hash generation failed' }
Push-Location (Join-Path $root 'backend')
try {
    Invoke-Sql "DELETE FROM sys_user WHERE username='kb_importer';" | Out-Null
    Invoke-Sql "INSERT INTO sys_user (username, password, real_name, role, dept, phone, status, create_time) VALUES ('kb_importer', '$hash', '资料导入', 'ADMIN', '教务处', NULL, 1, CURRENT_TIMESTAMP);" | Out-Null
} finally { Pop-Location }

Write-Output "[3/6] starting dev"
& (Join-Path $PSScriptRoot 'start-dev.ps1') -Profile $Profile | Out-Null
Wait-DevReady

Write-Output "[4/6] importing docs/samples/whwl-campus"
$env:CAMPUS_IMPORT_PASSWORD = $password
try {
    & (Join-Path $PSScriptRoot 'import-whwl-library.ps1') -Username kb_importer -Replace -Prune |
        ForEach-Object { Write-Output "    $_" }
} finally {
    Remove-Item Env:CAMPUS_IMPORT_PASSWORD -ErrorAction SilentlyContinue
}

Write-Output "[5/6] removing temporary admin"
& (Join-Path $PSScriptRoot 'stop-dev.ps1') | Out-Null
Start-Sleep -Seconds 3
Push-Location (Join-Path $root 'backend')
try {
    Invoke-Sql "DELETE FROM auth_session WHERE user_id IN (SELECT id FROM sys_user WHERE username='kb_importer');" | Out-Null
    Invoke-Sql "DELETE FROM sys_user WHERE username='kb_importer';" | Out-Null
    Invoke-Sql "SELECT COUNT(*) AS docs FROM kb_document; SELECT COUNT(*) AS chunks FROM kb_chunk; SELECT COUNT(*) AS users FROM sys_user;" |
        ForEach-Object { Write-Output "    $_" }
} finally { Pop-Location }

Write-Output "[6/6] restarting dev"
& (Join-Path $PSScriptRoot 'start-dev.ps1') -Profile $Profile | Out-Null
Write-Output 'done: http://127.0.0.1:5173/'
