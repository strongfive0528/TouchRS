param(
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$GradleArgs
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$envDir = Join-Path $root '.env'

$env:JAVA_HOME = 'F:\Java17'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
$env:GRADLE_USER_HOME = Join-Path $envDir 'gradle-home'
$env:ANDROID_USER_HOME = Join-Path $envDir 'android-user-home'
$env:TEMP = Join-Path $envDir 'tmp'
$env:TMP = Join-Path $envDir 'tmp'
$env:HTTP_PROXY = 'http://127.0.0.1:45993'
$env:HTTPS_PROXY = 'http://127.0.0.1:45993'

$userHome = Join-Path $envDir 'user-home'
$tmpDir = Join-Path $envDir 'tmp'
$env:GRADLE_OPTS = "-Duser.home=$userHome -Djava.io.tmpdir=$tmpDir -Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=45993 -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=45993 -Xmx2048m"

Push-Location $root
try {
    & "$root\gradlew.bat" --no-daemon @GradleArgs
    exit $LASTEXITCODE
} finally {
    Pop-Location
}
