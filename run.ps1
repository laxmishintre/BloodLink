$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root

if (!(Test-Path "bin")) {
    New-Item -ItemType Directory -Path "bin" | Out-Null
}

$sources = Get-ChildItem -Recurse -Filter "*.java" "src" | ForEach-Object { $_.FullName }
javac -d "bin" $sources
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

java -cp "bin" com.bloodlink.web.Main
