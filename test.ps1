$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root

if (!(Test-Path "bin-test")) {
    New-Item -ItemType Directory -Path "bin-test" | Out-Null
}

$sources = @()
$sources += Get-ChildItem -Recurse -Filter "*.java" "src" | ForEach-Object { $_.FullName }
$sources += Get-ChildItem -Recurse -Filter "*.java" "test" | ForEach-Object { $_.FullName }

javac -d "bin-test" $sources
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

java -cp "bin-test" com.bloodlink.web.BloodLinkWebTest
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
