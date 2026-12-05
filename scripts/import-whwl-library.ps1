param(
    [string]$BaseUrl = 'http://127.0.0.1:8080/api',
    [string]$SampleDir = 'docs/samples/whwl-campus',
    [string]$Username = 'admin',
    [switch]$Replace,
    [switch]$Prune
)
$ErrorActionPreference = 'Stop'
$uri = [Uri]$BaseUrl
if ($uri.Host -notin @('127.0.0.1','localhost') -or $uri.Scheme -notin @('http','https')) { throw 'Use this importer only with the local development server.' }
$BaseUrl = $BaseUrl.TrimEnd('/')
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$sampleDir = Join-Path $root $SampleDir
$files = @(Get-ChildItem -LiteralPath $sampleDir -Filter '*.txt' -File | Sort-Object Name)
if ($files.Count -eq 0) { throw "No campus documents found in $sampleDir." }
$info = (Invoke-RestMethod "$BaseUrl/auth/info").data
if ($env:CAMPUS_IMPORT_PASSWORD) { $password = $env:CAMPUS_IMPORT_PASSWORD }
elseif ($info.demo) { $password = 'Admin@123456' }
else {
    $secretPath = Join-Path $root 'backend/config/local-secrets.properties'
    $line = [IO.File]::ReadAllLines($secretPath) | Where-Object { $_.StartsWith('ADMIN_PASSWORD=') } | Select-Object -First 1
    if (-not $line) { throw 'ADMIN_PASSWORD is not configured locally.' }
    $password = $line.Substring('ADMIN_PASSWORD='.Length).Trim()
}
$headers = @{ 'X-Requested-With' = 'CampusQA' }
$null = Invoke-RestMethod "$BaseUrl/auth/login" -Method Post -Headers $headers -ContentType 'application/json' -Body (@{ username=$Username; password=$password } | ConvertTo-Json) -SessionVariable importSession
$password = $null
$ok = 0; $fail = 0
try {
    foreach ($file in $files) {
        $docs = (Invoke-RestMethod "$BaseUrl/kb/documents" -WebSession $importSession).data
        $doc = $docs | Where-Object { $_.fileName -eq $file.Name } | Select-Object -First 1
        if ($doc -and $Replace) {
            $null = Invoke-RestMethod "$BaseUrl/kb/documents/$($doc.id)" -Method Delete -Headers $headers -WebSession $importSession
            $doc = $null
        }
        if (-not $doc) {
            $doc = (Invoke-RestMethod "$BaseUrl/kb/upload" -Method Post -Headers $headers -WebSession $importSession -Form @{ file = $file }).data
        } elseif ($doc.status -in @('FAILED','STALE')) {
            $null = Invoke-RestMethod "$BaseUrl/kb/documents/$($doc.id)/reindex" -Method Post -Headers $headers -WebSession $importSession
        }
        $deadline = [DateTime]::UtcNow.AddSeconds(90)
        do {
            $doc = (Invoke-RestMethod "$BaseUrl/kb/documents" -WebSession $importSession).data | Where-Object { $_.id -eq $doc.id } | Select-Object -First 1
            if ($doc.status -eq 'READY') { break }
            if ($doc.status -eq 'FAILED') { break }
            Start-Sleep -Milliseconds 250
        } while ([DateTime]::UtcNow -lt $deadline)
        if ($doc.status -eq 'READY') { $ok++; Write-Output ("READY : {0} (id={1}, chunks={2})" -f $file.Name, $doc.id, $doc.chunkCount) }
        else { $fail++; Write-Warning ("STATUS {0} : {1}" -f $doc.status, $file.Name) }
    }
} finally {
    if ($Prune) {
        $keep = $files.Name
        $all = (Invoke-RestMethod "$BaseUrl/kb/documents" -WebSession $importSession).data
        foreach ($stale in ($all | Where-Object { $_.fileName -like '【武汉文理学院·公开资料】*' -and $_.fileName -notin $keep })) {
            $null = Invoke-RestMethod "$BaseUrl/kb/documents/$($stale.id)" -Method Delete -Headers $headers -WebSession $importSession
            Write-Output "PRUNED: $($stale.fileName)"
        }
    }
    $null = Invoke-RestMethod "$BaseUrl/auth/logout" -Method Post -Headers $headers -WebSession $importSession
}
Write-Output "SUMMARY ready=$ok failed=$fail total=$($files.Count)"
