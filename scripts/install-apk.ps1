# Install (or update) TreadDash on the treadmill console over adb.
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts\install-apk.ps1 -Device 192.0.2.50 [-Apk app\build\treaddash.apk]
#   -DryRun  print the adb commands only      -NoLaunch  do not start the app afterwards
# Idempotent: "adb install -r" keeps settings and workouts; permission grants are no-ops when already granted.
# Read docs/adb.md first: adb over TCP is unauthenticated on your LAN until you turn it off again.
param(
    [string]$Device = $env:TREADDASH_DEVICE,
    [string]$Apk = (Join-Path $PSScriptRoot '..\app\build\treaddash.apk'),
    [string]$Package = 'io.github.kmmarin.treaddash',
    [string]$Adb = 'adb',
    [switch]$DryRun,
    [switch]$NoLaunch,
    [switch]$Help
)
$ErrorActionPreference = 'Stop'
if ($Help) { Get-Content $PSCommandPath -TotalCount 5; exit 0 }
if (-not $Device -or $Device -notmatch '^[A-Za-z0-9][A-Za-z0-9.-]*(:\d{1,5})?$') { throw 'set -Device HOST[:PORT] (or $env:TREADDASH_DEVICE)' }
if ($Package -notmatch '^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$') { throw 'bad -Package' }
if ($Device -notmatch ':') { $Device = "${Device}:5555" }
if (-not $DryRun -and -not (Test-Path $Apk)) { throw "APK not found: $Apk (build it with app\build.ps1 or download a release)" }

function Run([string[]]$a) {
    if ($DryRun) { '+ ' + $Adb + ' ' + ($a -join ' '); return }
    & $Adb @a
    if ($LASTEXITCODE) { throw "adb $($a -join ' ') failed ($LASTEXITCODE)" }
}

Run @('connect', $Device)
Run @('-s', $Device, 'install', '-r', $Apk)
foreach ($p in 'READ_EXTERNAL_STORAGE', 'WRITE_EXTERNAL_STORAGE') {
    Run @('-s', $Device, 'shell', 'pm', 'grant', $Package, "android.permission.$p")
}
Run @('-s', $Device, 'shell', 'mkdir', '-p', '/sdcard/TreadDash/workouts')
if (-not $NoLaunch) { Run @('-s', $Device, 'shell', 'am', 'start', '-n', "$Package/io.github.kmmarin.treaddash.Main") }
''
'Installed. To pin the icon: on the console open the app drawer, long-press TreadDash and drag it to the home'
'screen (stock Launcher3 has no adb command for this). Split-screen layout: see docs/bridge.md or windows\treadmill.ps1.'
