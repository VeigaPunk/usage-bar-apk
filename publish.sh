#!/usr/bin/env bash
# Makes the repository public and publishes Usage Bar 0.3.0, with your own GitHub login.
# Needs the GitHub CLI, signed in once (gh auth login).
set -euo pipefail
repo=VeigaPunk/usage-bar-apk tag=v0.3.0
if gh release view "$tag" -R "$repo" >/dev/null 2>&1; then echo "$tag is already published"; exit 0; fi
dir=$(mktemp -d); trap 'rm -rf "$dir"' EXIT; cd "$dir"
for f in usage-bar-0.3.0.apk SHA256SUMS.txt notes.md; do
  gh api -H 'Accept: application/vnd.github.raw' "repos/$repo/contents/$f?ref=downloads" > "$f"
done
echo '0976f6a2c4ee33ed31178e0ba4a06304feb9aa5ffcabbabfe1c636726154bf3d  usage-bar-0.3.0.apk' | sha256sum -c -
gh api -X PATCH "repos/$repo" -F private=false --silent
gh release create "$tag" usage-bar-0.3.0.apk SHA256SUMS.txt -R "$repo" --target main --title 'Usage Bar 0.3.0' --notes-file notes.md --latest
