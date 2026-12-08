#!/usr/bin/env bash
# Update an existing Ultron project folder from an ultron-android zip. Works in Termux.
#
#   bash update-from-zip.sh <zip> <project-dir> [--push]
#
# What it does, in order, and says so as it goes:
#   1. checks the zip really is an Ultron project (nothing is touched if not),
#   2. makes a backup tarball of your project folder (without .git and build output),
#   3. replaces ONLY: app/src, app/build.gradle.kts, app/proguard-rules.pro, build.gradle.kts,
#      settings.gradle.kts, gradle/, scripts/, .github/, README.md, .gitignore, gradle.properties,
#   4. leaves everything else alone (.git, local.properties, keystores, your own extra files),
#   5. with --push: git add, commit, push (so GitHub Actions builds the APK).
set -euo pipefail

ZIP="${1:-}"; DEST="${2:-}"; PUSH="${3:-}"
if [ -z "$ZIP" ] || [ -z "$DEST" ]; then
  echo "usage: bash update-from-zip.sh <zip> <project-dir> [--push]" >&2; exit 2
fi
[ -f "$ZIP" ] || { echo "ERROR: zip not found: $ZIP" >&2; exit 1; }
command -v unzip >/dev/null || { echo "ERROR: unzip is missing. Run: pkg install unzip" >&2; exit 1; }

WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
unzip -q "$ZIP" -d "$WORK"
SRC="$(find "$WORK" -maxdepth 2 -name settings.gradle.kts -printf '%h\n' | head -n1)"
if [ -z "$SRC" ] || [ ! -f "$SRC/app/build.gradle.kts" ] || [ ! -d "$SRC/app/src/main" ]; then
  echo "ERROR: that zip does not look like an Ultron Android project. Nothing was changed." >&2; exit 1
fi
echo "zip OK: $(grep -m1 -o 'versionName = "[^"]*"' "$SRC/app/build.gradle.kts" || true)"

mkdir -p "$DEST"
DEST="$(cd "$DEST" && pwd)"
STAMP="$(date +%Y%m%d-%H%M%S)"
BACKUP="$HOME/ultron-backup-$STAMP.tar.gz"
if [ -n "$(ls -A "$DEST" 2>/dev/null)" ]; then
  tar -czf "$BACKUP" -C "$DEST" --exclude=.git --exclude=build --exclude=.gradle . 
  echo "backup written: $BACKUP"
else
  echo "destination is empty: nothing to back up"
fi

# The old and new sources use different package names, so the old source tree is
# replaced as a whole. Anything not in this list is never deleted.
rm -rf "$DEST/app/src"
mkdir -p "$DEST/app" "$DEST/.github/workflows"
cp -a "$SRC/app/src" "$DEST/app/src"
for f in app/build.gradle.kts app/proguard-rules.pro build.gradle.kts settings.gradle.kts \
         gradle.properties .gitignore README.md; do
  [ -f "$SRC/$f" ] && cp -a "$SRC/$f" "$DEST/$f"
done
rm -rf "$DEST/gradle" "$DEST/scripts"
[ -d "$SRC/gradle" ] && cp -a "$SRC/gradle" "$DEST/gradle"
[ -d "$SRC/scripts" ] && cp -a "$SRC/scripts" "$DEST/scripts"
rm -f "$DEST/.github/workflows/build.yml"
cp -a "$SRC/.github/workflows/." "$DEST/.github/workflows/"

echo "updated: $DEST"
echo "files in app/src: $(find "$DEST/app/src" -type f | wc -l)"

if [ "$PUSH" = "--push" ]; then
  command -v git >/dev/null || { echo "ERROR: git is missing. Run: pkg install git" >&2; exit 1; }
  [ -d "$DEST/.git" ] || { echo "ERROR: $DEST is not a git repository, cannot push." >&2; exit 1; }
  cd "$DEST"
  git add -A
  if git diff --cached --quiet; then
    echo "nothing to commit: the project already matches this zip"
  else
    git commit -q -m "Update Ultron to v2 from zip"
    git push
    echo "pushed. Open GitHub -> Actions -> build-apk to download the APK."
  fi
else
  echo "next: cd $DEST && git add -A && git commit -m 'Update Ultron' && git push   (or re-run with --push)"
fi
