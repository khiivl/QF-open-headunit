# Gets a reflashed QF K706 back to rooted and set up, step by step, the way HeadUnit ROM Builder's First-Root assistant does.
# The one thing this script does not make is the signed boot image: that comes from the assistant's Offline Patcher
# (HeadUnit ROM Builder > Boot Patcher: the firmware's boot.img, Magisk v27 patch, AVB-signed with the vendor key), which
# writes <firmware folder>\boot_magisk27_patched_signed.img. Everything around it is here.
#
#   .\reroot.ps1 wait                      wait until the unit answers on network adb, then check it
#   .\reroot.ps1 check                     read-only: what the unit is, adb root shell, Magisk, boot partition
#   .\reroot.ps1 magisk                    install the Magisk v27 app (do NOT open it)
#   .\reroot.ps1 flash -Image <file> -Yes  back up the stock boot, write the signed image, read it back and compare
#   .\reroot.ps1 setup                     after Magisk's first start on the unit: Zygisk on, PMPatch3, restart
#   .\reroot.ps1 apps                      install wTweaks and Open HeadUnit
#   .\reroot.ps1 unroot -Image <stock boot> -Yes   write a stock boot image back (a backup from "flash" works)
#
# The stock firmware forgets network adb at every restart: switch it on by hand in the unit's developer options first,
# and keep this PC on the unit's hotspot.
param(
    [Parameter(Position = 0)][ValidateSet('wait', 'check', 'magisk', 'flash', 'setup', 'apps', 'unroot')][string]$Stage = 'check',
    [string]$Unit = '192.168.43.1:9876',
    [string]$Image = '',
    [switch]$Yes,
    [string]$Partition = '',
    [string]$Tools = "$env:LOCALAPPDATA\Programs\HeadUnit ROM Builder\tools",
    [string]$BackupDir = "$env:USERPROFILE\Desktop\reroot-backups",
    [string]$OhuApk = 'C:\Users\v\Desktop\MaxiNav\open-headunit\app\build\outputs\apk\github\debug\com.andrerinas.headunitrevived_4.1.0-beta1-QF6_debug.apk',
    [string]$TweaksApk = 'C:\Users\v\Desktop\MaxiNav\wTweaks-debug.apk',
    [int]$WaitMinutes = 30
)

$ErrorActionPreference = 'Continue'

function Adb { & adb -s $Unit @args 2>&1 }
function AdbText { (Adb @args | Out-String).Trim() }
function Say([string]$label, $value) { '{0,-20} {1}' -f $label, (($value | Out-String).Trim()) }
function Stop-Here([string]$why) { Write-Host "STOP: $why" -ForegroundColor Red; exit 1 }

function Connected {
    $null = & adb connect $Unit 2>&1
    return ((Adb get-state) -join '') -match 'device'
}

function Need-Unit { if (-not (Connected)) { Stop-Here "no unit on adb at $Unit. Run: .\reroot.ps1 wait" } }

# Runs a command as root: straight when the adb shell is root, through su otherwise.
function Root([string]$cmd) {
    if ((AdbText shell id) -match 'uid=0') { return AdbText shell $cmd }
    return AdbText shell "su -c '$cmd'"
}

function Is-Root { return ((Root 'id') -match 'uid=0') }

function Boot-Partition {
    if ($Partition) { return $Partition }
    $slot = AdbText shell getprop ro.boot.slot_suffix
    $names = (Root 'ls /dev/block/by-name') -split "\s+"
    $want = "boot$slot"
    if ($names -contains $want) { return "/dev/block/by-name/$want" }
    Stop-Here "no partition named '$want' in /dev/block/by-name (found: $($names -join ' ')). Pass -Partition."
}

function Wait-ForUnit {
    $until = (Get-Date).AddMinutes($WaitMinutes)
    Write-Host "Waiting for $Unit (up to $WaitMinutes min)..."
    while ((Get-Date) -lt $until) {
        if (Connected) { Write-Host 'The unit answers.'; return $true }
        Start-Sleep -Seconds 3
    }
    Write-Host 'The unit did not answer. Is network adb on, and is this PC on the unit''s hotspot?'
    return $false
}

function Check-Unit {
    Need-Unit
    Write-Host '--- the unit'
    Say 'build' (AdbText shell getprop ro.build.display.id)
    Say 'platform' (AdbText shell getprop ro.qf.platform)
    Say 'serial' (AdbText shell getprop ro.serialno)
    Say 'ro.adb.secure' (AdbText shell getprop ro.adb.secure)
    Say 'verifiedbootstate' (AdbText shell getprop ro.boot.verifiedbootstate)
    Say 'slot' (AdbText shell getprop ro.boot.slot_suffix)
    Write-Host '--- root'
    $shellId = AdbText shell id
    Say 'adb shell is' $shellId
    Say 'su' (AdbText shell 'su -c id 2>&1')
    Say 'magisk' (AdbText shell "su -c 'magisk -v' 2>&1")
    Write-Host '--- boot partition and space'
    $parts = (Root 'ls /dev/block/by-name') -split "\s+" | Where-Object { $_ -match '^(boot|recovery|vbmeta)' }
    Say 'partitions' ($parts -join ' ')
    Say '/data free' ((AdbText shell 'df /data | tail -n 1'))
    Write-Host '--- verdict'
    if ((AdbText shell 'su -c id 2>&1') -match 'uid=0') {
        Write-Host 'su works: already rooted. Next: .\reroot.ps1 setup (if Zygisk/PMPatch3 are missing) or apps.'
    } elseif ($shellId -match 'uid=0') {
        Write-Host 'adb gives a root shell, no su: ready. Next: .\reroot.ps1 magisk, make the signed boot image, then flash.'
    } else {
        Write-Host 'No root shell and no su: the dd method does not apply. Do not flash anything.'
    }
}

function Install-Magisk {
    Need-Unit
    $apk = Join-Path $Tools 'Magisk-v27.0.apk'
    if (-not (Test-Path $apk)) { Stop-Here "missing $apk" }
    Write-Host 'Installing Magisk v27. Do NOT open it on the unit before the root boot is flashed.'
    Adb install -r $apk
}

function Sha256([string]$file) { (Get-FileHash -Algorithm SHA256 $file).Hash.ToLower() }

function Write-Boot([string]$what) {
    Need-Unit
    if (-not $Image) { Stop-Here 'pass -Image <boot image>' }
    if (-not (Test-Path $Image)) { Stop-Here "no such file: $Image" }
    if (-not $Yes) { Stop-Here "this writes the boot partition ($what). A wrong image can make the unit unbootable. Run again with -Yes." }
    if (-not (Is-Root)) { Stop-Here 'no root shell over adb (adb shell is not uid 0 and su does not work)' }
    $part = Boot-Partition
    $partSize = [int64](Root "blockdev --getsize64 $part")
    $imgSize = (Get-Item $Image).Length
    Say 'partition' "$part, $partSize bytes"
    Say 'image' "$Image, $imgSize bytes"
    if ($imgSize -gt $partSize) { Stop-Here 'the image is bigger than the partition' }
    if ($imgSize % 4096 -ne 0) { Stop-Here 'the image size is not a multiple of 4096: not a boot image from the patcher' }
    # The image must be a boot image, and for a root flash a signed one (AVB footer at the end).
    $head = [System.IO.File]::ReadAllBytes($Image)[0..7]
    if ([System.Text.Encoding]::ASCII.GetString($head) -ne 'ANDROID!') { Stop-Here 'not an Android boot image (no ANDROID! magic)' }
    $free = [int64]((AdbText shell 'df /data | tail -n 1') -split "\s+")[3] * 1024
    if ($free -lt ($imgSize * 3)) { Stop-Here 'not enough free space on /data for the image and the backup' }

    New-Item -ItemType Directory -Force $BackupDir | Out-Null
    $serial = AdbText shell getprop ro.serialno
    $backup = Join-Path $BackupDir ("boot_stock_{0}_{1:yyyyMMdd-HHmmss}.img" -f $serial, (Get-Date))
    Write-Host "Backing up the current boot partition to $backup"
    Root "dd if=$part of=/data/local/tmp/boot_backup.img bs=4096" | Out-Null
    Adb pull /data/local/tmp/boot_backup.img $backup | Out-Null
    $onUnit = ((Root 'sha256sum /data/local/tmp/boot_backup.img') -split "\s+")[0]
    if ((Sha256 $backup) -ne $onUnit) { Stop-Here 'the backup did not copy intact' }
    Say 'backup sha256' $onUnit

    Write-Host 'Pushing the image and checking it arrived intact'
    Adb push $Image /data/local/tmp/boot_new.img | Out-Null
    $want = Sha256 $Image
    $got = ((Root 'sha256sum /data/local/tmp/boot_new.img') -split "\s+")[0]
    if ($want -ne $got) { Stop-Here "the image did not copy intact ($want vs $got)" }

    Write-Host "Writing $part"
    Root "dd if=/data/local/tmp/boot_new.img of=$part bs=4096 && sync" | Out-Null
    $blocks = $imgSize / 4096
    $read = ((Root "dd if=$part bs=4096 count=$blocks 2>/dev/null | sha256sum") -split "\s+")[0]
    if ($read -ne $want) {
        Write-Host "READBACK MISMATCH ($read vs $want). Writing the backup back." -ForegroundColor Red
        Root "dd if=/data/local/tmp/boot_backup.img of=$part bs=4096 && sync" | Out-Null
        Stop-Here 'the partition did not read back as written. The backup was written back; do not restart before checking.'
    }
    Root 'rm -f /data/local/tmp/boot_new.img /data/local/tmp/boot_backup.img' | Out-Null
    Write-Host "Written and read back identical. Stock boot backup: $backup" -ForegroundColor Green
}

function Flash-Root {
    Write-Boot 'root'
    Write-Host ''
    Write-Host 'Now restart the unit. After it is back:'
    Write-Host ' 1. Open the Magisk app on the unit. Allow the additional setup, REFUSE "reinstall into boot", then close it.'
    Write-Host ' 2. Switch network adb on again if the unit forgot it, then run: .\reroot.ps1 setup'
}

function Setup-Root {
    Need-Unit
    if ((AdbText shell 'su -c id 2>&1') -notmatch 'uid=0') { Stop-Here 'su does not work: restart after the flash, open Magisk once, then run this again' }
    $zip = Join-Path $Tools 'PMPatch3.zip'
    if (-not (Test-Path $zip)) { Stop-Here "missing $zip" }
    Say 'magisk' (AdbText shell "su -c 'magisk -v'")
    Adb push $zip /data/local/tmp/PMPatch3.zip | Out-Null
    # As a file on the unit, so that no quote has to survive the Windows command line.
    $script = "magisk --sqlite `"REPLACE INTO settings (key,value) VALUES('zygisk',1)`"`nmagisk --install-module /data/local/tmp/PMPatch3.zip`n"
    $local = Join-Path $env:TEMP 'wt_setup.sh'
    [System.IO.File]::WriteAllText($local, $script)
    Adb push $local /data/local/tmp/wt_setup.sh | Out-Null
    Write-Host 'Zygisk on, installing PMPatch3'
    Say 'result' (AdbText shell "su -c 'sh /data/local/tmp/wt_setup.sh'")
    Adb shell 'rm -f /data/local/tmp/PMPatch3.zip /data/local/tmp/wt_setup.sh' | Out-Null
    Write-Host 'Restarting so Zygisk and PMPatch3 are active.'
    Adb shell 'su -c reboot' | Out-Null
    Write-Host 'When it is back (and network adb is on again): .\reroot.ps1 apps'
}

function Install-Apps {
    Need-Unit
    if ((AdbText shell 'su -c id 2>&1') -notmatch 'uid=0') { Stop-Here 'su does not work yet: root the unit first' }
    foreach ($apk in @($TweaksApk, $OhuApk)) {
        if (-not (Test-Path $apk)) { Write-Host "Missing: $apk"; continue }
        Write-Host "Installing $(Split-Path $apk -Leaf)"
        Adb install -r $apk
    }
    Write-Host ''
    Write-Host 'Left to do by hand:'
    Write-Host ' 1. Open wTweaks once and allow root when Magisk asks. It takes over any tweak the unit already runs.'
    Write-Host ' 2. Open Open HeadUnit, allow root when Magisk asks, then run its setup.'
    Write-Host ' 3. Turn the wTweaks cards on one at a time, 90 Hz last. The overlays (app fade, status bar buttons) need a restart.'
    Write-Host ' 4. Pair the phone with the unit''s Bluetooth by hand.'
}

switch ($Stage) {
    'wait' { if (Wait-ForUnit) { Check-Unit } }
    'check' { Check-Unit }
    'magisk' { Install-Magisk }
    'flash' { Flash-Root }
    'setup' { Setup-Root }
    'apps' { Install-Apps }
    'unroot' { Write-Boot 'stock'; Write-Host 'Restart the unit; it boots unrooted.' }
}
