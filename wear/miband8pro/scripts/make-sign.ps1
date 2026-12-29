# Writes sign/debug and sign/release (private.pem + certificate.pem) from the keystore that signs the Pilot APK.
# The band app talks to Pilot only when both carry the same package name and signing certificate.
# Defaults to the Android debug keystore, which signs `assembleDebug` builds.
param(
    [string]$Keystore = "$env:USERPROFILE\.android\debug.keystore",
    [string]$StorePass = 'android',
    [string]$Alias = 'androiddebugkey',
    [string]$KeyPass = 'android'
)
# Not 'Stop': Windows PowerShell treats keytool's progress output on stderr as a failure. Exit codes are checked.
$ErrorActionPreference = 'Continue'

function Find-Tool([string]$name, [string[]]$candidates) {
    $cmd = Get-Command $name -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    foreach ($c in $candidates) {
        $hit = Get-ChildItem $c -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($hit) { return $hit.FullName }
    }
    throw "$name not found; install it or add it to PATH"
}

$keytool = Find-Tool 'keytool' @(
    "$env:JAVA_HOME\bin\keytool.exe",
    'C:\Program Files\Microsoft\jdk-*\bin\keytool.exe',
    'C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe'
)
$gitRoot = (Get-Command git -ErrorAction SilentlyContinue).Source | ForEach-Object { Split-Path (Split-Path $_) }
$openssl = Find-Tool 'openssl' @(
    "$gitRoot\usr\bin\openssl.exe",
    'C:\Program Files\Git\usr\bin\openssl.exe',
    'C:\Program Files\Git\mingw64\bin\openssl.exe'
)

$root = Split-Path $PSScriptRoot -Parent
$tmp = Join-Path ([IO.Path]::GetTempPath()) ('pilot-band-sign-' + [Guid]::NewGuid())
New-Item -ItemType Directory -Force $tmp | Out-Null
try {
    $p12 = Join-Path $tmp 'key.p12'
    & $keytool -importkeystore -noprompt -srckeystore $Keystore -srcstorepass $StorePass -srcalias $Alias -srckeypass $KeyPass `
        -destkeystore $p12 -deststoretype PKCS12 -deststorepass $StorePass -destkeypass $StorePass 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "keytool failed ($LASTEXITCODE)" }
    $keyOut = & $openssl pkcs12 -in $p12 -passin "pass:$StorePass" -nodes -nocerts 2>$null | Out-String
    $certOut = & $openssl pkcs12 -in $p12 -passin "pass:$StorePass" -nokeys -clcerts 2>$null | Out-String
    $key = [regex]::Match($keyOut, '-----BEGIN PRIVATE KEY-----[\s\S]+?-----END PRIVATE KEY-----').Value
    $cert = [regex]::Match($certOut, '-----BEGIN CERTIFICATE-----[\s\S]+?-----END CERTIFICATE-----').Value
    if (-not $key -or -not $cert) { throw 'could not extract the key or certificate' }
    foreach ($kind in 'debug', 'release') {
        $dir = Join-Path $root "sign\$kind"
        New-Item -ItemType Directory -Force $dir | Out-Null
        [IO.File]::WriteAllText((Join-Path $dir 'private.pem'), $key + "`n")
        [IO.File]::WriteAllText((Join-Path $dir 'certificate.pem'), $cert + "`n")
    }
    Write-Host "Wrote sign/debug and sign/release from $Keystore ($Alias)"
} finally {
    Remove-Item -Recurse -Force $tmp -ErrorAction SilentlyContinue
}
