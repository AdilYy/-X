param(
    [Parameter(Mandatory = $true)][string]$Serial,
    [ValidateSet('wechat', 'qq')][string]$HostId = 'wechat',
    [ValidateSet('legacy', 'optimized', 'memory')][string]$Mode = 'optimized',
    [string]$ProjectRoot,
    [string]$GradleCache = 'D:\Software\Work\Tools\gradle',
    [string]$Jdk = 'D:\Software\Work\Tools\JDK-21',
    [string]$Sdk = 'D:\Software\Work\Tools\Android-SDK'
)
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new()
Add-Type -AssemblyName System.IO.Compression.FileSystem
$root = if ($ProjectRoot) { $ProjectRoot } else { Split-Path $PSScriptRoot -Parent }
$toolsDir = Join-Path $root 'tools'
$output = Join-Path $root 'build\dexkit-review'
New-Item -ItemType Directory -Path $output -Force | Out-Null
$cache = Join-Path $GradleCache 'caches\modules-2\files-2.1'
function Find-Jar([string]$Module, [string]$Version) {
    $file = Get-ChildItem -LiteralPath (Join-Path $cache "$Module\$Version") -Recurse -Filter '*.jar' | Select-Object -First 1
    if (-not $file) { throw "Missing cached dependency: $Module $Version" }
    return $file.FullName
}
$compiler = @(
    (Find-Jar 'org.jetbrains.kotlin\kotlin-compiler-embeddable' '2.4.20'),
    (Find-Jar 'org.jetbrains.kotlin\kotlin-stdlib' '2.4.20'),
    (Find-Jar 'org.jetbrains.kotlin\kotlin-script-runtime' '2.4.20'),
    (Find-Jar 'org.jetbrains.kotlin\kotlin-reflect' '2.4.20'),
    (Find-Jar 'org.jetbrains\annotations' '13.0'),
    (Find-Jar 'org.jetbrains.kotlinx\kotlinx-coroutines-core-jvm' '1.10.2'),
    (Find-Jar 'org.jetbrains.intellij.deps\trove4j' '1.0.20200330')
)
$aar = (Get-ChildItem -LiteralPath (Join-Path $cache 'org.luckypray\dexkit\2.3.0') -Recurse -Filter '*.aar' | Select-Object -First 1).FullName
$aarDir = Join-Path $output 'dexkit-aar'
if (-not (Test-Path $aarDir)) { [System.IO.Compression.ZipFile]::ExtractToDirectory($aar, $aarDir) }
$moduleJar = Join-Path $root 'app\build\intermediates\compile_app_classes_jar\debug\bundleDebugClassesToCompileJar\classes.jar'
$apk = Join-Path $root 'app\build\outputs\apk\debug\app-debug.apk'
if (-not (Test-Path $moduleJar)) { throw 'Run tools/test-debug.sh first.' }
$androidJar = Join-Path $Sdk 'platforms\android-37.2\android.jar'
$dexkitJar = Join-Path $aarDir 'classes.jar'
$benchmarkJar = Join-Path $output 'dexkit-benchmark.jar'
$benchmarkDex = Join-Path $output 'dexkit-benchmark.zip'
$classpath = @($moduleJar, $dexkitJar, $androidJar, $compiler[1], $compiler[4]) -join ';'
& (Join-Path $Jdk 'bin\java.exe') -cp ($compiler -join ';') org.jetbrains.kotlin.cli.jvm.K2JVMCompiler `
    -no-stdlib -no-reflect -jvm-target 21 -classpath $classpath "-Xfriend-paths=$moduleJar" `
    -d $benchmarkJar (Join-Path $toolsDir 'benchmark\DexKitBenchmark.kt')
if ($LASTEXITCODE -ne 0) { throw 'Benchmark Kotlin compilation failed.' }
& (Join-Path $Jdk 'bin\java.exe') -cp (Join-Path $Sdk 'build-tools\37.0.0\lib\d8.jar') com.android.tools.r8.D8 `
    --min-api 27 --lib $androidJar --classpath $moduleJar --classpath $dexkitJar --classpath $compiler[1] `
    --output $benchmarkDex $benchmarkJar
if ($LASTEXITCODE -ne 0) { throw 'Benchmark DEX compilation failed.' }
$adb = Join-Path $Sdk 'platform-tools\adb.exe'
$packageName = if ($HostId -eq 'wechat') { 'com.tencent.mm' } else { 'com.tencent.mobileqq' }
$apkLine = @(& $adb -s $Serial shell pm path $packageName) | Where-Object { $_ -match '^package:.*base\.apk' } | Select-Object -First 1
if (-not $apkLine) { throw 'Installed host APK not found.' }
$hostApk = $apkLine.Trim().Substring(8)
$metadata = @(& $adb -s $Serial shell dumpsys package $packageName) -join "`n"
if ($metadata -notmatch 'versionCode=(\d+)') { throw 'Host versionCode not found.' }
$versionCode = $Matches[1]
$remote = '/data/local/tmp/x-dexkit-review'
& $adb -s $Serial shell mkdir -p $remote
foreach ($file in @($benchmarkDex, $apk, (Join-Path $aarDir 'jni\arm64-v8a\libdexkit.so'),
        (Join-Path $root "app\src\main\assets\anchors\$HostId.json"))) {
    & $adb -s $Serial push $file "$remote/"
    if ($LASTEXITCODE -ne 0) { throw "Cannot stage benchmark input: $file" }
}
$reportName = "$HostId-$versionCode-$($Serial.Replace(':', '_'))-$Mode.json"
& $adb -s $Serial shell "CLASSPATH=$remote/dexkit-benchmark.zip`:$remote/app-debug.apk app_process /system/bin com.x.dex.DexKitBenchmark $remote/libdexkit.so '$hostApk' $remote/$HostId.json $versionCode $Mode $remote/$reportName"
if ($LASTEXITCODE -ne 0) { throw 'Device benchmark failed.' }
& $adb -s $Serial pull "$remote/$reportName" (Join-Path $output $reportName)
if ($LASTEXITCODE -ne 0) { throw 'Cannot retrieve benchmark results.' }
Get-Content -LiteralPath (Join-Path $output $reportName) -Raw -Encoding UTF8 | ConvertFrom-Json |
    Select-Object mode,model,sdk,versionCode,rules,dex,openMs,totalMs,memoryBefore,memoryAfterClose |
    ConvertTo-Json -Depth 4
