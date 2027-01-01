#!/usr/bin/env bash
# Publish a WristHub release: ./release.sh 0.3.0
# Release notes = the "## 0.3.0" section of CHANGELOG.md (commit it first); the app shows it after updating.
# Runs the tests, builds the signed release APK (signing/ never leaves this Mac),
# bumps hub/version.properties, tags v<version>, pushes main + tag and creates a GitHub Release.
# Installed phones pick it up within a day (or via «Перевірити» on the main screen).
set -euo pipefail
cd "$(dirname "$0")"

V="${1:?usage: ./release.sh <version>}"
NOTES="$(awk -v v="$V" '/^## /{p = ($2 == v); next} p' CHANGELOG.md | sed -e '/./,$!d')"
[[ -n "$NOTES" ]] || { echo "CHANGELOG.md has no '## $V' section"; exit 1; }
[[ "$V" =~ ^[0-9]+(\.[0-9]+)*$ ]] || { echo "version must look like 0.3.0"; exit 1; }
# The public edition lives on the local branch `public` (remote `public`); development is private (wowkalucky/wowhub).
[[ "$(git branch --show-current)" == "public" ]] || { echo "release from the public branch only"; exit 1; }
[[ -z "$(git status --porcelain)" ]] || { echo "working tree not clean"; exit 1; }
git rev-parse -q --verify "refs/tags/v$V" >/dev/null && { echo "tag v$V exists"; exit 1; }
[[ -f signing/wristhub.properties ]] || { echo "signing/wristhub.properties missing"; exit 1; }

CODE=$(( $(sed -n 's/^versionCode=//p' hub/version.properties) + 1 ))
printf 'versionName=%s\nversionCode=%s\n' "$V" "$CODE" > hub/version.properties

npm test
(cd hub && ./gradlew -q :core:test :app:clean :app:assembleRelease)

mkdir -p dist
APK="dist/wristhub-$V.apk"
cp hub/app/build/outputs/apk/release/app-release.apk "$APK"

git add hub/version.properties
git commit -q -m "release v$V"
git tag -a "v$V" -m "WristHub $V"
git push -q public HEAD:main "v$V"
gh release create --repo wowkalucky/wristhub "v$V" "$APK" --title "WristHub $V" --notes "$NOTES"
echo "released v$V (versionCode $CODE): $APK"
