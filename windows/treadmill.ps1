# Optional Windows helper for the treadmill console (same actions as bridge/treadmill.py, run from a PC).
#   -Action start : wake screen, restart iFit full screen, wait for its dashboard, then wait for you to start a
#                   workout (iFit closes itself if a workout is STARTED while split), then TreadDash left + iFit right.
#   -Action end   : close iFit and TreadDash, go home (screen stays on: Android sleep cannot be woken on this console).
#   -Action split : just (re)do the TreadDash-left / iFit-right layout without restarting anything.
# Never touches belt speed or incline. Never restarts iFit except in "start".
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File windows\treadmill.ps1 -Device 192.0.2.50 -Action start
#   (or set $env:TREADDASH_DEVICE once and omit -Device)
param(
    [Parameter(Mandatory = $true)][ValidateSet('start', 'end', 'split')][string]$Action,
    [string]$Device = $env:TREADDASH_DEVICE,
    [string]$Adb = 'adb',
    [string]$Package = 'io.github.kmmarin.treaddash',
    [int]$WaitMinutes = 20
)
$ErrorActionPreference = 'Stop'
# Everything below ends up in an adb shell command line: accept only plain host names, IPs and package names.
if (-not $Device -or $Device -notmatch '^[A-Za-z0-9][A-Za-z0-9.-]*(:\d{1,5})?$') { throw 'set -Device HOST[:PORT] (or $env:TREADDASH_DEVICE)' }
if ($Package -notmatch '^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$') { throw 'bad -Package' }
if ($Device -notmatch ':') { $Device = "${Device}:5555" }
$ifit = 'com.ifit.standalone/crc648e51133e922cfbf3.PermissionsActivity'
$dash = "$Package/io.github.kmmarin.treaddash.Main"
$pkgRe = [regex]::Escape($Package)

function Sh([string]$cmd) { (& $Adb -s $Device shell $cmd | Out-String) }
function Resumed { Sh 'dumpsys activity activities | grep mResumedActivity' }

function Split {
    Sh "am start -S --windowingMode 3 -n $dash" | Out-Null; Start-Sleep 3   # -S: a running TreadDash ignores the split otherwise
    Sh "am start --windowingMode 4 -n $ifit" | Out-Null; Start-Sleep 3
    # Android often leaves the left pane empty: move the TreadDash task into the primary split stack.
    $prim = Sh 'dumpsys activity activities | grep mSplitScreenPrimaryStack'
    $list = Sh 'am stack list'
    if ($prim -match '0 tasks' -and $prim -match 'stackId=(\d+)') {
        $p = $Matches[1]
        if ($list -match "taskId=(\d+): $pkgRe") {
            Sh "am stack move-task $($Matches[1]) $p true" | Out-Null; Start-Sleep 2
        }
    }
    Sh 'am stack resize-docked-stack 0 0 1280 1080 0 0 1280 1080' | Out-Null; Start-Sleep 2
    $after = Sh 'am stack list'
    $ok = $after -match 'com\.ifit\.standalone/\S+ bounds=\[1290,0\]\[1920,1080\]'
    if ($ok) { 'OK: TreadDash left, iFit right third' } else { "WARN: layout not as expected`n$after" }
}

& $Adb connect $Device | Out-Null

switch ($Action) {
    'end' {
        Sh "am force-stop com.ifit.standalone; am force-stop $Package; input keyevent 3" | Out-Null
        Start-Sleep 2
        # never send keyevent 223/26: on this console Android sleep cannot be woken by touch or the console buttons
        'OK: iFit and TreadDash closed, home screen (screen stays on)'
    }
    'split' { Split }
    'start' {
        Sh 'input keyevent 224' | Out-Null; Start-Sleep 1          # wake screen
        Sh 'am force-stop com.ifit.standalone' | Out-Null
        Sh "am start -n $ifit" | Out-Null
        $ready = $false
        for ($i = 0; $i -lt 40 -and -not $ready; $i++) {
            Start-Sleep 1.5
            $ready = (Resumed) -match 'DashboardView|InWorkoutView'
        }
        if (-not $ready) { 'FAIL: iFit did not reach its dashboard in 60 s'; exit 1 }
        'iFit ready (full screen). Waiting for a workout to start...'
        if ($WaitMinutes -le 0) { 'Not waiting (WaitMinutes=0).'; exit 0 }
        $deadline = (Get-Date).AddMinutes($WaitMinutes)
        while ((Get-Date) -lt $deadline) {
            if ((Resumed) -match 'InWorkoutView') {
                Start-Sleep 5                                       # let the workout settle
                Split
                exit 0
            }
            Start-Sleep 5
        }
        "No workout started within $WaitMinutes min; left iFit full screen."
    }
}
