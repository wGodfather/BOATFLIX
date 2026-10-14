"""Repeat existing instrumentation on our isolated Windows AVD, without Gradle."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shlex
import subprocess
import sys
import time

repo = Path(__file__).resolve().parents[2]
parser = argparse.ArgumentParser()
parser.add_argument('--sdk', type=Path, default=repo.parent / 'toolchains/android-sdk')
parser.add_argument('--serial', default='emulator-5580')
parser.add_argument('--output', type=Path, default=repo / 'build/local-android-qa/results')
parser.add_argument('--timing-only', action='store_true')
parser.add_argument('--download-details', action='store_true')
args = parser.parse_args()
args.output.mkdir(parents=True, exist_ok=True)
adb = args.sdk / 'platform-tools/adb.exe'

def run(*command, timeout=90):
    if command[0] == 'shell':
        command = ('shell', ' '.join(shlex.quote(value) for value in command[1:]))
    result = subprocess.run([str(adb), '-s', args.serial, *command],
                            capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=timeout)
    if result.returncode:
        raise RuntimeError(result.stdout + result.stderr)
    return result.stdout

if run('shell', 'getprop', 'ro.boot.qemu.avd_name').strip() != 'BoatflixLight':
    raise RuntimeError('Refusing to run fixture tests on another device or a personal profile')
apk = repo / 'androidApp/build/outputs/apk/full/debug/androidApp-full-debug.apk'
test_apk = repo / 'androidApp/build/outputs/apk/androidTest/full/debug/androidApp-full-debug-androidTest.apk'
for package in (apk, test_apk):
    if not package.is_file():
        raise FileNotFoundError(package)
    print(run('install', '-r', str(package)), flush=True)

runner = 'com.wgodfather.boatflix.debug.test/androidx.test.runner.AndroidJUnitRunner'
classes = ','.join('com.nuvio.android.' + name for name in (
    'LibraryDownloadsUiTest', 'BoatPeopleUiTest', 'BoatflixMotionUiTest', 'BoatflixFrameTimingTest'))
expected_tests = 4
if args.timing_only:
    classes = 'com.nuvio.android.BoatflixFrameTimingTest'
    expected_tests = 1
if args.download_details:
    classes = 'com.nuvio.android.DownloadDetailsUiTest'
    expected_tests = 1
summary = {'sourceCommit': subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=repo, text=True).strip(),
           'physicalDevice': False, 'scope': 'Local hardware-accelerated Android emulator; debug synthetic scrolling is not MatePad FPS',
           'apkSha256': hashlib.sha256(apk.read_bytes()).hexdigest(), 'targets': {}}
(args.output / 'surfaceflinger.txt').write_text(run('shell', 'dumpsys', 'SurfaceFlinger'), encoding='utf-8')

def instrument(destination, expected, extra):
    output = run('shell', 'am', 'instrument', '-w', '-r', '-e', 'disableAnalytics', 'true', *extra, runner, timeout=300)
    destination.write_text(output, encoding='utf-8')
    if not re.search(rf'OK \({expected} tests?\)', output) or 'INSTRUMENTATION_STATUS_CODE: -3' in output:
        raise RuntimeError(f'Instrumentation failed or skipped; see {destination}')

for target in ('phone', 'tablet'):
    print(f'Running {target} checks', flush=True)
    if target == 'phone':
        run('shell', 'wm', 'size', 'reset')
        run('shell', 'wm', 'density', 'reset')
    else:
        run('shell', 'wm', 'size', '1280x800')
        run('shell', 'wm', 'density', '160')
    time.sleep(2)
    directory = args.output / target
    directory.mkdir(exist_ok=True)
    (directory / 'display.txt').write_text(run('shell', 'dumpsys', 'display'), encoding='utf-8')
    instrument(directory / 'instrumentation.txt', expected_tests, ['-e', 'class', classes])
    if args.download_details:
        run('pull', '/sdcard/Android/data/com.wgodfather.boatflix.debug/files/download-details-qa/.', str(directory))
        summary['targets'][target] = {'testsPassed': expected_tests}
    else:
        run('pull', '/sdcard/Android/data/com.wgodfather.boatflix.debug/files/fork-ui-qa/.', str(directory))
        timing = json.loads((directory / 'frame-timings.json').read_text(encoding='utf-8'))
        summary['targets'][target] = {'testsPassed': expected_tests, 'timing': timing}
    print(json.dumps(summary['targets'][target], ensure_ascii=False), flush=True)
    (args.output / 'summary.json').write_text(json.dumps(summary, indent=2), encoding='utf-8')

if args.timing_only:
    print('Both local timing checks passed. Reports: ' + str(args.output), flush=True)
    sys.exit(0)

fixture = args.output / f'episode-fixture-{time.time_ns()}.json'
environment = dict(os.environ, NUVIO_QA_EPISODE_PACK='1', NUVIO_QA_FIXTURE_OUTPUT=str(fixture))
with (args.output / 'episode-seed.log').open('w', encoding='utf-8') as log:
    seed = subprocess.Popen([sys.executable, '-u', str(repo / 'tools/qa_torrent_seed.py')],
                            cwd=repo, env=environment, stdout=log, stderr=subprocess.STDOUT)
    try:
        for _ in range(50):
            if fixture.is_file() and fixture.stat().st_size:
                break
            if seed.poll() is not None:
                raise RuntimeError('Generated torrent seed exited')
            time.sleep(.2)
        data = json.loads(fixture.read_text(encoding='utf-8'))
        options = ['-e', 'class', 'com.nuvio.android.TorrentEpisodePackIntegrationTest']
        for key, value in {'packMagnet': data['magnet'], 'packTracker': data['tracker_url'],
                           'packSha8': data['episodes']['8']['sha256'], 'packSha9': data['episodes']['9']['sha256']}.items():
            options += ['-e', key, value]
        instrument(args.output / 'episode-instrumentation.txt', 1, options)
        summary['episodePackTestsPassed'] = 1
    finally:
        seed.terminate()
        seed.wait(timeout=10)
(args.output / 'crash-log.txt').write_text(run('logcat', '-d', '-b', 'crash'), encoding='utf-8')
(args.output / 'summary.json').write_text(json.dumps(summary, indent=2), encoding='utf-8')
print(f'All {2 * expected_tests + 1} local checks passed. Reports: ' + str(args.output), flush=True)
