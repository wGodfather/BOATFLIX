#!/usr/bin/env bash
# Uploads a transport archive to the draft release of the given tag.
# The draft release replaces Actions artifacts for moving packages and QA results between jobs
# (artifact uploads are blocked once the account's storage quota is spent). The version job of
# the release workflow creates the draft; standalone runs create it here when it is missing.
set -euo pipefail
tag="$1"
file="$2"
test -f "$file"
if ! gh release view "$tag" --repo "$GITHUB_REPOSITORY" >/dev/null 2>&1; then
  gh release create "$tag" --repo "$GITHUB_REPOSITORY" --draft --target "$GITHUB_SHA" \
    --title "BOATFLIX $tag — Windows ve Mobil" --notes-file RELEASE_NOTES_TR.md
fi
gh release upload "$tag" "$file" --repo "$GITHUB_REPOSITORY" --clobber
echo "Uploaded $file to draft release $tag"
