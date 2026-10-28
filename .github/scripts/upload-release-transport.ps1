param(
    [Parameter(Mandatory = $true)][string]$Tag,
    [Parameter(Mandatory = $true)][string]$File
)
# Uploads a transport archive to the draft release of the given tag (see upload-release-transport.sh).
$ErrorActionPreference = 'Stop'
if (-not (Test-Path -LiteralPath $File)) { throw "Transport archive missing: $File" }
gh release view $Tag --repo $env:GITHUB_REPOSITORY *> $null
if ($LASTEXITCODE -ne 0) {
    gh release create $Tag --repo $env:GITHUB_REPOSITORY --draft --target $env:GITHUB_SHA `
        --title "BOATFLIX $Tag — Windows ve Mobil" --notes-file RELEASE_NOTES_TR.md
    if ($LASTEXITCODE -ne 0) { throw "Draft release could not be created: $Tag" }
}
gh release upload $Tag $File --repo $env:GITHUB_REPOSITORY --clobber
if ($LASTEXITCODE -ne 0) { throw "Upload failed: $File" }
Write-Output "Uploaded $File to draft release $Tag"
