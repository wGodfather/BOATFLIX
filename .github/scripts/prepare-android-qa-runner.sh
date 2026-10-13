#!/usr/bin/env bash
set -euo pipefail
if [[ "${GITHUB_ACTIONS:-}" != true || "${RUNNER_ENVIRONMENT:-}" != github-hosted || "${RUNNER_OS:-}" != Linux ]]; then
  echo 'Android runner cleanup is restricted to disposable hosted Linux CI.' >&2
  exit 1
fi
# These toolchains are unused by BOATFLIX. Keep Android SDK/NDK, Java, Node and Gradle intact.
for path in /usr/share/dotnet /opt/ghc /usr/local/share/boost /opt/hostedtoolcache/CodeQL; do
  if [[ -d "$path" ]]; then sudo rm -rf -- "$path"; fi
done
df -h /
