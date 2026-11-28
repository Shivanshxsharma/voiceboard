# VoiceBoard release signing. Run this yourself: it asks for the keystore password in your terminal,
# so the password never goes into a file, the repo, or a chat.
#
#   powershell -ExecutionPolicy Bypass -File tools\voiceboard\sign-release.ps1
#
# First run: creates your release key at D:\Android\keys\voiceboard-release.jks (outside the repo).
# BACK IT UP (and remember the password). Without it you can never publish an update that installs
# over this release.
param(
    [string]$Keystore = "D:\Android\keys\voiceboard-release.jks",
    [string]$Alias = "voiceboard"
)
$ErrorActionPreference = "Stop"
$jdk = "C:\Program Files\Eclipse Adoptium\jdk-17.0.18.8-hotspot"
$env:JAVA_HOME = $jdk
$keytool = Join-Path $jdk "bin\keytool.exe"
$apksigner = "D:\Android\Sdk\build-tools\36.0.0\apksigner.bat"
$dist = Resolve-Path (Join-Path $PSScriptRoot "..\..\dist\release")

if (-not (Test-Path $Keystore)) {
    Write-Host ""
    Write-Host "Creating your VoiceBoard release key: $Keystore" -ForegroundColor Green
    Write-Host "Pick a strong password and store it in your password manager." -ForegroundColor Yellow
    & $keytool -genkeypair -keystore $Keystore -storetype PKCS12 -alias $Alias `
        -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=VoiceBoard"
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}

$secure = Read-Host "Keystore password (to sign)" -AsSecureString
$bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
try {
    $env:VB_KS_PASS = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
    Get-ChildItem $dist -Filter "*-unsigned.apk" | ForEach-Object {
        $out = Join-Path $dist ($_.Name -replace "-unsigned", "")
        Write-Host "Signing $($_.Name) -> $(Split-Path $out -Leaf)"
        & $apksigner sign --ks $Keystore --ks-key-alias $Alias --ks-pass env:VB_KS_PASS `
            --v4-signing-enabled false --out $out $_.FullName
        if ($LASTEXITCODE -ne 0) { throw "apksigner failed for $($_.Name)" }
        & $apksigner verify $out
        if ($LASTEXITCODE -ne 0) { throw "verification failed for $out" }
    }
} finally {
    Remove-Item Env:VB_KS_PASS -ErrorAction SilentlyContinue
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
}
Write-Host ""
Write-Host "Done. Signed APKs are in $dist" -ForegroundColor Green
Write-Host "Certificate (public, safe to share):"
& $apksigner verify --print-certs (Get-ChildItem $dist -Filter "VoiceBoard-1*.apk" | Where-Object { $_.Name -notmatch "unsigned" } | Select-Object -First 1).FullName | Select-String "SHA-256"
