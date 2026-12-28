#!/usr/bin/env bash
# Makes the repository public and publishes Usage Bar 0.2.0, with your own GitHub login.
# Needs the GitHub CLI, signed in once (gh auth login).
set -euo pipefail
repo=VeigaPunk/usage-bar-apk tag=v0.2.0
if gh release view "$tag" -R "$repo" >/dev/null 2>&1; then echo "$tag is already published"; exit 0; fi
dir=$(mktemp -d); trap 'rm -rf "$dir"' EXIT; cd "$dir"
for f in usage-bar-0.2.0.apk SHA256SUMS.txt notes.md; do
  gh api -H 'Accept: application/vnd.github.raw' "repos/$repo/contents/$f?ref=downloads" > "$f"
done
echo '4bbf43df0a7c14721fe596ec8fd3cad29bd307881ec410bb8916d9144e834eff  usage-bar-0.2.0.apk' | sha256sum -c -
gh api -X PATCH "repos/$repo" -F private=false --silent
gh release create "$tag" usage-bar-0.2.0.apk SHA256SUMS.txt -R "$repo" --target main --title 'Usage Bar 0.2.0' --notes-file notes.md --latest
