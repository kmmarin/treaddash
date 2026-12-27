# Builds TreadDash without Gradle (aapt2 + javac + d8 + zipalign + apksigner) and runs the core tests first.
#   powershell -NoProfile -ExecutionPolicy Bypass -File app\build.ps1 [-NoTest] [-Package com.example.dash]
#              [-Sdk C:\android-sdk] [-Keystore my.jks -KeyAlias me]  (keystore passwords from $env:TREADDASH_KS_PASS)
# Needs: JDK 17 (java/javac on PATH or $env:JAVA_HOME), Android SDK with build-tools and one platform (API 28+).
# Output: app\build\treaddash.apk. Without -Keystore it signs with the standard Android debug keystore
# (%USERPROFILE%\.android\debug.keystore, created with keytool if missing).
param(
    [switch]$NoTest,
    [string]$Package = 'io.github.kmmarin.treaddash',
    [string]$Sdk = $(if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { $env:ANDROID_SDK_ROOT }),
    [string]$Keystore = '',
    [string]$KeyAlias = 'androiddebugkey',
    [switch]$Help
)
$ErrorActionPreference = 'Stop'
if ($Help) { Get-Content $PSCommandPath -TotalCount 6; exit 0 }
$here = $PSScriptRoot
if ($Package -notmatch '^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$') { throw "bad -Package $Package" }
if ($env:JAVA_HOME) { $env:Path = "$env:JAVA_HOME\bin;$env:Path" }
if (-not (Get-Command javac -ErrorAction SilentlyContinue)) { throw 'javac not found: install JDK 17 and set JAVA_HOME' }

$ver = @{ versionCode = '1'; versionName = '0.0-dev' }
if (Test-Path "$here\version.properties") {
    foreach ($l in Get-Content "$here\version.properties") { if ($l -match '^(\w+)=(.+)$') { $ver[$Matches[1]] = $Matches[2].Trim() } }
}
$b = Join-Path $here 'build'
if (Test-Path $b) { Remove-Item $b -Recurse -Force -Confirm:$false }
New-Item -ItemType Directory -Force "$b\classes", "$b\dex", "$b\test" | Out-Null

if (-not $NoTest) {
    # the core has no Android imports: compile it with the plain JDK and run the tests on the synthetic sample log
    $core = (Get-ChildItem "$here\src\io\github\kmmarin\treaddash\core" -Filter *.java).FullName
    & javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -d "$b\test" ($core + "$here\test\SampleTest.java")
    if ($LASTEXITCODE) { throw 'javac (tests)' }
    $log = (Get-ChildItem "$here\..\samples" -Filter '*_logs.txt' | Select-Object -First 1).FullName
    & java -cp "$b\test" SampleTest $log "$here\examples"
    if ($LASTEXITCODE) { throw 'core tests failed' }
}

if (-not $Sdk -or -not (Test-Path $Sdk)) { throw 'Android SDK not found: pass -Sdk or set ANDROID_HOME' }
$bt = (Get-ChildItem "$Sdk\build-tools" -Directory | Sort-Object { [version]($_.Name -replace '[^\d.].*$', '') } | Select-Object -Last 1).FullName
$plat = (Get-ChildItem "$Sdk\platforms" -Directory -Filter 'android-*' | Sort-Object { [int]($_.Name -replace '\D', '') } | Select-Object -Last 1).FullName
$jar = "$plat\android.jar"
if (-not (Test-Path $jar)) { throw "no android.jar under $Sdk\platforms" }
"build-tools: $bt"; "platform:    $plat"

& "$bt\aapt2.exe" compile --dir "$here\res" -o "$b\res.zip"; if ($LASTEXITCODE) { throw 'aapt2 compile' }
$link = @('link', '-I', $jar, '--manifest', "$here\AndroidManifest.xml", '-o', "$b\base.apk", "$b\res.zip",
          '--min-sdk-version', '24', '--target-sdk-version', '28',
          '--version-code', $ver.versionCode, '--version-name', $ver.versionName)
if ($Package -ne 'io.github.kmmarin.treaddash') { $link += @('--rename-manifest-package', $Package) }
& "$bt\aapt2.exe" @link; if ($LASTEXITCODE) { throw 'aapt2 link' }
& javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath $jar -d "$b\classes" (Get-ChildItem "$here\src" -Recurse -Filter *.java).FullName
if ($LASTEXITCODE) { throw 'javac' }
# class list in an argument file: cmd.exe (d8.bat) has an 8 KB command-line limit
[IO.File]::WriteAllLines("$b\classes.txt", [string[]](Get-ChildItem "$b\classes" -Recurse -Filter *.class).FullName)
& "$bt\d8.bat" --min-api 24 --lib $jar --output "$b\dex" "@$b\classes.txt"
if ($LASTEXITCODE) { throw 'd8' }
# add classes.dex to the APK (jar from the JDK, no extra tools needed)
Push-Location "$b\dex"; & jar uf "$b\base.apk" classes.dex; $rc = $LASTEXITCODE; Pop-Location
if ($rc) { throw 'jar (add classes.dex)' }
& "$bt\zipalign.exe" -f -p 4 "$b\base.apk" "$b\aligned.apk"; if ($LASTEXITCODE) { throw 'zipalign' }

if (-not $Keystore) {
    $Keystore = Join-Path $env:USERPROFILE '.android\debug.keystore'
    $KeyAlias = 'androiddebugkey'; $env:TREADDASH_KS_PASS = 'android'      # the well-known public debug password
    if (-not (Test-Path $Keystore)) {
        New-Item -ItemType Directory -Force (Split-Path $Keystore) | Out-Null
        & keytool -genkeypair -keystore $Keystore -storepass android -keypass android -alias androiddebugkey `
            -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Android Debug,O=Android,C=US'
        if ($LASTEXITCODE) { throw 'keytool' }
    }
}
if (-not $env:TREADDASH_KS_PASS) { throw 'set $env:TREADDASH_KS_PASS for your keystore' }
& "$bt\apksigner.bat" sign --ks $Keystore --ks-key-alias $KeyAlias --ks-pass env:TREADDASH_KS_PASS --key-pass env:TREADDASH_KS_PASS --out "$b\treaddash.apk" "$b\aligned.apk"
if ($LASTEXITCODE) { throw 'apksigner' }
"built $b\treaddash.apk ($((Get-Item "$b\treaddash.apk").Length) bytes, $Package $($ver.versionName))"
