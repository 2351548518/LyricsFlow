param(
    [string]$Device = 'emulator-5554',
    [string]$SdkPath = (Join-Path $env:LOCALAPPDATA 'Android\Sdk'),
    [switch]$IncludeNetwork,
    [switch]$SkipBuild
)

$ErrorActionPreference = 'Stop'
$projectDirectory = Split-Path -Parent $PSScriptRoot
$adbExecutable = Join-Path $SdkPath 'platform-tools\adb.exe'
if (-not (Test-Path -LiteralPath $adbExecutable)) { throw "adb not found: $adbExecutable" }
Push-Location $projectDirectory
try {
    if (-not $SkipBuild) {
        android build :app:assembleDebug -- :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug --console=plain
        if ($LASTEXITCODE -ne 0) { throw 'Build, unit tests, or lint failed.' }
    }
    android install "--device=$Device" --apks=app/build/outputs/apk/debug/app-debug.apk
    if ($LASTEXITCODE -ne 0) { throw 'App installation failed.' }
    android install "--device=$Device" --apks=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
    if ($LASTEXITCODE -ne 0) { throw 'Test installation failed.' }
    # Required by the controlled MediaSession test. This changes the selected QA device only.
    & $adbExecutable -s $Device shell cmd notification allow_listener com.example.lyricsflow/com.example.lyricsflow.playback.MusicNotificationListener
    if ($LASTEXITCODE -ne 0) { throw 'Notification listener setup failed.' }
    $testClasses = 'com.example.lyricsflow.PlaybackIntegrationTest,com.example.lyricsflow.PlayerMetadataTest,com.example.lyricsflow.UiFlowTest,com.example.lyricsflow.ImportSecurityTest,com.example.lyricsflow.CalibrationOffsetTest,com.example.lyricsflow.FlowAppearanceTest,com.example.lyricsflow.TranslationPolicyTest,com.example.lyricsflow.ControlReadabilityTest'
    $testClasses += ',com.example.lyricsflow.GitHubSyncTest,com.example.lyricsflow.GitHubUiTest,com.example.lyricsflow.GitHubNetworkPolicyTest'
    $testClasses += ',com.example.lyricsflow.ReaderPolishTest'
    $testClasses += ',com.example.lyricsflow.LrcLibClientTest,com.example.lyricsflow.LyricScrollTest'
    $testClasses += ',com.example.lyricsflow.AmllClientTest,com.example.lyricsflow.MeshUiTest'
    $testClasses += ',com.example.lyricsflow.ArtworkBlendTest'
    $testClasses += ',com.example.lyricsflow.LrcOriginalCacheTest'
    $testClasses += ',com.example.lyricsflow.SongSelectionTest,com.example.lyricsflow.SongSelectionUiTest'
    $testClasses += ',com.example.lyricsflow.SearchLayoutTest'
    $testClasses += ',com.example.lyricsflow.AuditStateTest,com.example.lyricsflow.AuditUiTest'
    $testClasses += ',com.example.lyricsflow.AppUpdatesTest,com.example.lyricsflow.AppUpdateUiTest,com.example.lyricsflow.FullscreenLyricsTest,com.example.lyricsflow.SettingsRowsTest,com.example.lyricsflow.TranslationProtocolTest,com.example.lyricsflow.PendingExportTest,com.example.lyricsflow.OverlayLifecycleTest'
    $testClasses += ',com.example.lyricsflow.ArtworkRecoveryTest'
    $testClasses += ',com.example.lyricsflow.MusicRequestPolicyTest'
    $testClasses += ',com.example.lyricsflow.RomanizationTest'
    $testClasses += ',com.example.lyricsflow.FontSizesTest'
    $testClasses += ',com.example.lyricsflow.AnnotationAuditTest'
    $testClasses += ',com.example.lyricsflow.BackupCodecTest'
    $testClasses += ',com.example.lyricsflow.SongMotionProtocolTest,com.example.lyricsflow.SongMotionUiTest'
    $expectedCount = 163
    if ($IncludeNetwork) {
        $testClasses += ',com.example.lyricsflow.ProviderIntegrationTest,com.example.lyricsflow.QqDiscoveryTest,com.example.lyricsflow.SearchUiTest,com.example.lyricsflow.AutomaticMatchingTest'
        $testClasses += ',com.example.lyricsflow.LrcLibLiveTest'
        $testClasses += ',com.example.lyricsflow.AmllLiveTest'
        $expectedCount = 180
    }
    $testOutput = & $adbExecutable -s $Device shell am instrument -w -r -e disableAnalytics true -e updateNetwork ($IncludeNetwork.IsPresent.ToString().ToLowerInvariant()) -e class $testClasses com.example.lyricsflow.test/androidx.test.runner.AndroidJUnitRunner
    $runnerExit = $LASTEXITCODE
    $outputDirectory = Join-Path $projectDirectory 'dist\android-qa'
    New-Item -ItemType Directory -Force -Path $outputDirectory | Out-Null
    $deviceName = $Device -replace '[^a-zA-Z0-9_.-]', '_'
    $logFile = Join-Path $outputDirectory "instrumentation-$deviceName.log"
    $testOutput | Set-Content -Encoding utf8 -LiteralPath $logFile
    $textOutput = $testOutput -join "`n"
    Write-Output $textOutput
    # AndroidJUnitRunner includes assumption skips in its OK total.
    $passed = @($testOutput -match '^INSTRUMENTATION_STATUS_CODE: 0\s*$').Count
    $negative = @($testOutput -match '^INSTRUMENTATION_STATUS_CODE: -\d+')
    $expectedSkips = if ($IncludeNetwork) { 0 } else { 1 }
    $offlineSkip = '(?m)^INSTRUMENTATION_STATUS: test=optionalLivePublicReleaseAndAssetDownload\r?\nINSTRUMENTATION_STATUS_CODE: -4\r?$'
    if ($runnerExit -ne 0 -or $textOutput -notmatch "OK \($expectedCount tests\)" -or
        $textOutput -match 'FAILURES!!!|INSTRUMENTATION_FAILED' -or
        $passed -ne ($expectedCount - $expectedSkips) -or $negative.Count -ne $expectedSkips -or
        ($expectedSkips -eq 1 -and $textOutput -notmatch $offlineSkip)) {
        throw "Instrumented tests did not pass on $Device. See $logFile."
    }
    Write-Output "$passed passed, $expectedSkips skipped. Log: $logFile"
} finally {
    Pop-Location
}
