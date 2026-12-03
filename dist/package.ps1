# Builds OpenChessDB as a self-contained application for Windows. The Java runtime is packed inside,
# so the user does not need Java installed.
#
#   dist\package.ps1               the application in a .zip: unpack anywhere and run OpenChessDB.exe
#   dist\package.ps1 -Installer    an .msi installer in addition (needs the WiX Toolset on the PATH)
#
# Needs a JDK 25 with jpackage on the PATH (or in JAVA_HOME) and Maven. The result is in dist\out.
#
#   -MvnArgs "-o -DskipTests"   extra arguments for Maven
#   -SkipBuild                  package what is in openchessdb-ui\target without running Maven
param(
    [switch]$Installer,
    [switch]$SkipBuild,
    [string]$MvnArgs = ""
)
$ErrorActionPreference = "Stop"

$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
$out = Join-Path $root "dist\out"
$work = Join-Path $root "dist\work"

$bin = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin\" } else { "" }
if (-not (Get-Command "${bin}jpackage" -ErrorAction SilentlyContinue)) {
    throw "jpackage not found: install a JDK 25 and put it on the PATH or set JAVA_HOME"
}

function Invoke-Checked([string]$program, [string[]]$arguments) {
    & $program @arguments
    if ($LASTEXITCODE -ne 0) { throw "$program failed with exit code $LASTEXITCODE" }
}

if (-not $SkipBuild) {
    $mvn = @("-q") + ($MvnArgs -split " " | Where-Object { $_ }) + @("package")
    Invoke-Checked "mvn" $mvn
}

$jar = Get-ChildItem (Join-Path $root "openchessdb-ui\target\openchessdb-ui-*.jar") | Select-Object -First 1
$version = $jar.BaseName -replace "^openchessdb-ui-", "" -replace "-SNAPSHOT$", ""

Remove-Item $work, $out -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force (Join-Path $work "input"), (Join-Path $work "icons"), $out | Out-Null
Copy-Item $jar.FullName (Join-Path $work "input")
Copy-Item (Join-Path $root "openchessdb-ui\target\lib\*.jar") (Join-Path $work "input")
Invoke-Checked "${bin}java" @("-cp", (Join-Path $work "input\*"), "cz.technecium.openchessdb.ui.IconExport", (Join-Path $work "icons"))

# what goes into the packed Java runtime: only the modules the application uses
$common = @(
    "--name", "OpenChessDB", "--input", (Join-Path $work "input"), "--main-jar", $jar.Name,
    "--main-class", "cz.technecium.openchessdb.OpenChessDB",
    "--add-modules", "java.base,java.desktop,java.prefs,java.logging,java.management,java.xml,java.naming",
    "--java-options", "--enable-native-access=ALL-UNNAMED",
    "--app-version", $version, "--icon", (Join-Path $work "icons\openchessdb.ico"),
    "--vendor", "Martin Sobek", "--copyright", "Copyright (c) 2026 Martin Sobek",
    "--description", "Chess database", "--dest", $out
)

Invoke-Checked "${bin}jpackage" (@("--type", "app-image") + $common)
Compress-Archive -Path (Join-Path $out "OpenChessDB") -DestinationPath (Join-Path $out "OpenChessDB-$version-windows-x64.zip")

if ($Installer) {
    # the upgrade code stays the same for every version, so that a newer installer replaces an older installation
    Invoke-Checked "${bin}jpackage" (@("--type", "msi", "--win-menu", "--win-shortcut", "--win-dir-chooser",
        "--win-per-user-install", "--license-file", (Join-Path $root "LICENSE"), "--win-menu-group", "OpenChessDB",
        "--win-upgrade-uuid", "6f0f3c0e-6c0b-4d5c-9a55-0c3a1d7e5b21") + $common)
    Move-Item (Join-Path $out "OpenChessDB-$version.msi") (Join-Path $out "OpenChessDB-$version-windows-x64.msi")
}

Remove-Item $work -Recurse -Force
Write-Host "Done:"
Get-ChildItem $out | ForEach-Object { Write-Host $_.Name }
