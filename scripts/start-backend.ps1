param(
    [ValidateSet('demo','local-ai','mysql','deepseek-test')][string]$Profile,
    [switch]$Jar
)
$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '../backend')
if (-not (Get-Command java -ErrorAction SilentlyContinue)) { throw 'JDK 17+ is required.' }
$profileArgs = @()
if ($Jar) {
    if (-not (Test-Path 'target/campus-qa-1.0.0.jar')) { throw 'Build the JAR first: mvn package' }
    if ($Profile) { $profileArgs += "--spring.profiles.active=$Profile" }
    java -jar target/campus-qa-1.0.0.jar --server.address=127.0.0.1 @profileArgs
    exit $LASTEXITCODE
}
$mavenCommand = Get-Command mvn.cmd -ErrorAction SilentlyContinue
if ($mavenCommand) { $mavenPath = $mavenCommand.Source }
else {
    $wrapperRoot = Join-Path $env:USERPROFILE '.m2/wrapper/dists'
    $mavenPath = Get-ChildItem -LiteralPath $wrapperRoot -Filter mvn.cmd -Recurse -ErrorAction SilentlyContinue |
        Select-Object -First 1 -ExpandProperty FullName
}
if (-not $mavenPath) { throw 'Maven 3.9+ is required. Alternatively use -Jar after building the project.' }
if ($Profile) { $profileArgs += "-Dspring-boot.run.profiles=$Profile" }
& $mavenPath spring-boot:run '-Dspring-boot.run.arguments=--server.address=127.0.0.1' @profileArgs
exit $LASTEXITCODE


