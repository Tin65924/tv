param(
    [Parameter(Mandatory)][string]$AndroidJar,
    [Parameter(Mandatory)][string]$BuildTools,
    [Parameter(Mandatory)][string]$KeyStore,
    [Parameter(Mandatory)][string]$Output
)
$ErrorActionPreference = 'Stop'
if (!$env:TVLINK_PASS) { throw 'Set TVLINK_PASS in this process to sign a local build.' }
$AndroidJar=(Resolve-Path -LiteralPath $AndroidJar).Path
$BuildTools=(Resolve-Path -LiteralPath $BuildTools).Path
$KeyStore=(Resolve-Path -LiteralPath $KeyStore).Path
$Output=[IO.Path]::GetFullPath($Output,(Get-Location).Path)
$base=Join-Path ([IO.Path]::GetDirectoryName($Output)) ('tv-build-'+[guid]::NewGuid().ToString('N'))
$classes=Join-Path $base 'classes'
$dex=Join-Path $base 'dex'
New-Item -ItemType Directory -Path $classes,$dex -Force | Out-Null
function Confirm-Step([string]$step){ if($LASTEXITCODE -ne 0){throw "$step failed ($LASTEXITCODE)"} }
$aapt=Join-Path $BuildTools 'aapt.exe'
$signer=Join-Path $BuildTools 'lib\apksigner.jar'
$src=(Get-ChildItem -LiteralPath "$PSScriptRoot\src" -Recurse -Filter '*.java').FullName
& javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath $AndroidJar -d $classes $src
Confirm-Step 'Compilation'
$compiled=(Get-ChildItem -LiteralPath $classes -Recurse -Filter '*.class').FullName
& java -cp "$BuildTools\lib\d8.jar" com.android.tools.r8.D8 --min-api 19 --release --lib $AndroidJar --output $dex $compiled
Confirm-Step 'DEX'
& $aapt package -f -M "$PSScriptRoot\AndroidManifest.xml" -S "$PSScriptRoot\res" -I $AndroidJar -F "$base\app.zip"
Confirm-Step 'Resources'
Push-Location $dex
try {
    & $aapt add "$base\app.zip" classes.dex
    Confirm-Step 'Package'
} finally { Pop-Location }
& "$BuildTools\zipalign.exe" -f 4 "$base\app.zip" "$base\aligned.apk"
Confirm-Step 'Alignment'
& java -jar $signer sign --ks $KeyStore --ks-key-alias tvlink --ks-pass env:TVLINK_PASS --min-sdk-version 19 --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false --out $Output "$base\aligned.apk"
Confirm-Step 'Signing'
& java -jar $signer verify --verbose --min-sdk-version 19 --print-certs $Output
Confirm-Step 'Verification'
& "$BuildTools\zipalign.exe" -c 4 $Output
Confirm-Step 'Alignment verification'
& $aapt dump badging $Output
Confirm-Step 'Manifest check'
