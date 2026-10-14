#!/usr/bin/env bash
set -euo pipefail
./gradlew :androidApp:connectedFullDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.nuvio.android.LibraryDownloadsUiTest,com.nuvio.android.BoatPeopleUiTest,com.nuvio.android.BoatflixMotionUiTest,com.nuvio.android.BoatflixFrameTimingTest \
  -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true \
  -Pkotlin.compiler.execution.strategy=in-process --max-workers=1 --no-configuration-cache --no-daemon
mkdir -p android-ui-screenshots
adb pull /sdcard/Android/data/com.wgodfather.boatflix.debug/files/fork-ui-qa/. android-ui-screenshots/
