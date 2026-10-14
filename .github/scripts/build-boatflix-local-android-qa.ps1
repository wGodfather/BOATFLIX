# Process-local Java workaround; does not change Windows networking or Java installation.
$ErrorActionPreference = 'Stop'
$taskRepo = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$taskRoot = Split-Path $taskRepo -Parent
$taskOutput = Join-Path $taskRepo 'build/local-android-qa'
New-Item -ItemType Directory -Force -Path $taskOutput | Out-Null
$taskPreviousJava = $env:JAVA_HOME
$taskPreviousOptions = $env:JAVA_TOOL_OPTIONS
try {
    $env:JAVA_HOME = Join-Path $taskRoot 'toolchains/jdk/jdk-17.0.20.1+1'
    # JDK's PipeImpl falls back to TCP when its AF_UNIX temporary bind fails.
    # This Windows host cannot connect AF_UNIX pipes. Keep the sentinel path absent.
    $taskSentinel = (Join-Path $taskOutput 'no-unix-socket-directory').Replace('\','/')
    if (Test-Path -LiteralPath $taskSentinel) { throw 'AF_UNIX fallback path unexpectedly exists.' }
    $env:JAVA_TOOL_OPTIONS = "$taskPreviousOptions -Djdk.net.unixdomain.tmpdir=$taskSentinel".Trim()
    Push-Location $taskRepo
    try {
        & ./gradlew.bat :androidApp:assembleFullDebug :androidApp:assembleFullDebugAndroidTest `
            '-Dorg.gradle.jvmargs=-Xmx3072m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=768m -XX:ActiveProcessorCount=4' `
            '-Pkotlin.compiler.execution.strategy=in-process' --max-workers=1 --no-configuration-cache --no-daemon
        if ($LASTEXITCODE -ne 0) { throw 'Android test package build failed.' }
    } finally { Pop-Location }
} finally {
    $env:JAVA_HOME = $taskPreviousJava
    $env:JAVA_TOOL_OPTIONS = $taskPreviousOptions
}
