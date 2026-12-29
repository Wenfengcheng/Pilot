# Hands the built RPK to 表盘自定义工具 (tech.pingx.watchface) on the phone, which opens its Band 8 Pro
# Bluetooth installer with the file already selected and connects to the band. Only the system pairing
# prompt (when it re-pairs) needs a tap on the phone, which must be unlocked with the screen on.
#
#   .\scripts\install.ps1                 # newest dist\*.rpk, adb device from $env:ADB_SERIAL or the only one
#   .\scripts\install.ps1 -Adb 'ssh a padb'   # through the remote adb wrapper on server a
param(
    [string]$Rpk,
    [string]$Adb = 'adb'
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
if (-not $Rpk) {
    $Rpk = Get-ChildItem (Join-Path $root 'dist') -Filter '*.rpk' | Sort-Object LastWriteTime | Select-Object -Last 1 -ExpandProperty FullName
}
if (-not $Rpk -or -not (Test-Path $Rpk)) { throw 'No RPK: run npm run build first.' }
$name = Split-Path $Rpk -Leaf
$remote = "/sdcard/Download/$name"

function Invoke-Adb([string]$cmdline) {
    if ($Adb -like 'ssh *') {
        $hostAlias = ($Adb -split ' ')[1]
        ssh $hostAlias "padb $cmdline"
    } else {
        & $Adb @($cmdline -split ' ')
    }
}

if ($Adb -like 'ssh *') {
    $hostAlias = ($Adb -split ' ')[1]
    $user = (ssh -G $hostAlias | Select-String '^user ').Line.Split(' ')[1]
    scp -q $Rpk "${user}@${hostAlias}:/tmp/$name"
    ssh $hostAlias "padb push /tmp/$name $remote >/dev/null && rm -f /tmp/$name"
} else {
    & $Adb push $Rpk $remote | Out-Null
}
# Mi Fitness holds the band's Bluetooth link; the installer needs it free. Reopen Mi Fitness afterwards.
Invoke-Adb 'shell am force-stop com.mi.health'
Invoke-Adb "shell am start -n tech.pingx.watchface/com.givemefive.ble.FileOpenActivity -a android.intent.action.VIEW -d file://$remote"
Write-Host "Opened $name in 表盘自定义工具. Confirm the pairing prompt on the phone if it appears, then reopen Mi Fitness."
