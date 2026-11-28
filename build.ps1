param([string[]]$GradleTasks = @('test', 'build', 'packagedCheck'))
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    & java "-Dgradle.user.home=$([IO.Path]::Combine($env:USERPROFILE,'.gradle'))" -classpath 'gradle/wrapper/gradle-wrapper.jar' org.gradle.wrapper.GradleWrapperMain @GradleTasks --no-configuration-cache
    if ($LASTEXITCODE -ne 0) { throw "Gradle failed: $LASTEXITCODE" }
} finally { Pop-Location }
