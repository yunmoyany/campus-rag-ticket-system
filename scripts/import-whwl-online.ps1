param(
    [string]$BaseUrl = 'https://YOUR_SERVER_IP/api',
    [string]$SampleDir = 'docs/samples/whwl-campus',
    [switch]$RemovePkuDocs,
    [switch]$Replace,
    [switch]$Prune
)
$ErrorActionPreference = 'Stop'
$BaseUrl = $BaseUrl.TrimEnd('/')
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$sampleDir = Join-Path $root $SampleDir
$files = @(Get-ChildItem -LiteralPath $sampleDir -Filter '*.txt' -File | Sort-Object Name)
if ($files.Count -eq 0) { throw "No campus documents found in $sampleDir." }

# 线上实例为自签证书，统一跳过证书校验；密码从服务器环境变量副本读取，不回显
$secretPath = Join-Path $root 'tools/remote/.env.prod'
$line = [IO.File]::ReadAllLines($secretPath) | Where-Object { $_.StartsWith('ADMIN_PASSWORD=') } | Select-Object -First 1
if (-not $line) { throw 'ADMIN_PASSWORD not found in tools/remote/.env.prod.' }
$password = $line.Substring('ADMIN_PASSWORD='.Length).Trim()

$h = @{ 'X-Requested-With' = 'CampusQA' }
$null = Invoke-RestMethod "$BaseUrl/auth/login" -Method Post -Headers $h -ContentType 'application/json' -SkipCertificateCheck `
    -Body (@{ username = 'admin'; password = $password } | ConvertTo-Json) -SessionVariable s
$password = $null
$ok = 0; $fail = 0
try {
    foreach ($file in $files) {
        $docs = (Invoke-RestMethod "$BaseUrl/kb/documents" -WebSession $s -SkipCertificateCheck).data
        $doc = $docs | Where-Object { $_.fileName -eq $file.Name } | Select-Object -First 1
        if ($doc -and $Replace) {
            $null = Invoke-RestMethod "$BaseUrl/kb/documents/$($doc.id)" -Method Delete -Headers $h -WebSession $s -SkipCertificateCheck
            $doc = $null
        }
        if (-not $doc) {
            $doc = (Invoke-RestMethod "$BaseUrl/kb/upload" -Method Post -Headers $h -WebSession $s -SkipCertificateCheck -Form @{ file = $file }).data
        } elseif ($doc.status -in @('FAILED', 'STALE')) {
            $null = Invoke-RestMethod "$BaseUrl/kb/documents/$($doc.id)/reindex" -Method Post -Headers $h -WebSession $s -SkipCertificateCheck
        }
        $deadline = [DateTime]::UtcNow.AddSeconds(180)
        do {
            $doc = (Invoke-RestMethod "$BaseUrl/kb/documents" -WebSession $s -SkipCertificateCheck).data | Where-Object { $_.id -eq $doc.id } | Select-Object -First 1
            if ($doc.status -in @('READY', 'FAILED')) { break }
            Start-Sleep -Milliseconds 500
        } while ([DateTime]::UtcNow -lt $deadline)
        if ($doc.status -eq 'READY') { $ok++; Write-Output ("READY : {0} (id={1}, chunks={2})" -f $file.Name, $doc.id, $doc.chunkCount) }
        else { $fail++; Write-Warning ("STATUS {0} : {1}" -f $doc.status, $file.Name) }
    }

    if ($RemovePkuDocs) {
        $docs = (Invoke-RestMethod "$BaseUrl/kb/documents" -WebSession $s -SkipCertificateCheck).data
        foreach ($d in ($docs | Where-Object { $_.fileName -like '【真实资料-北大】*' })) {
            $null = Invoke-RestMethod "$BaseUrl/kb/documents/$($d.id)" -Method Delete -Headers $h -WebSession $s -SkipCertificateCheck
            Write-Output "DELETED: $($d.fileName)"
        }
    }

    if ($Prune) {
        $keep = $files.Name
        $docs = (Invoke-RestMethod "$BaseUrl/kb/documents" -WebSession $s -SkipCertificateCheck).data
        foreach ($d in ($docs | Where-Object { $_.fileName -like '【武汉文理学院·公开资料】*' -and $_.fileName -notin $keep })) {
            $null = Invoke-RestMethod "$BaseUrl/kb/documents/$($d.id)" -Method Delete -Headers $h -WebSession $s -SkipCertificateCheck
            Write-Output "PRUNED: $($d.fileName)"
        }
    }

    $final = (Invoke-RestMethod "$BaseUrl/kb/documents" -WebSession $s -SkipCertificateCheck).data
    Write-Output ("SUMMARY ready={0} failed={1} remainingDocs={2}" -f $ok, $fail, $final.Count)
    $final | Select-Object id, fileName, status, chunkCount | Format-Table -AutoSize | Out-String | Write-Output
} finally {
    $null = Invoke-RestMethod "$BaseUrl/auth/logout" -Method Post -Headers $h -WebSession $s -SkipCertificateCheck
}
