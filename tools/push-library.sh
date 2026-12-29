#!/usr/bin/env bash
# Copies a song library onto a connected device, where notefall reads it.
# Usage: tools/push-library.sh [-s SERIAL] LIBRARY_DIR
#
# The app comes with no songs. LIBRARY_DIR holds your own MIDI files, laid out as
#   index.json                 {"packs": [{"id", "title", "level", "songCount", "manifestUrl"}]}
#   packs/<id>/manifest.json   {"songs": [{"id", "file", "title", "difficulty", "duration", ...}]}
#   packs/<id>/...             the song files, at the paths "file" gives relative to the pack
# "manifestUrl" is relative to LIBRARY_DIR. docs/design.md has every field.
set -euo pipefail

files=/sdcard/Android/data/pro.ox1ab.notefall/files
dest=$files/library

die() {
    echo "push-library: $*" >&2
    exit 1
}

serial=()
if [[ ${1-} == -s ]]; then
    [[ $# -ge 2 ]] || die "-s needs a serial"
    serial=(-s "$2")
    shift 2
fi
[[ $# -eq 1 ]] || die "usage: push-library.sh [-s SERIAL] LIBRARY_DIR"
src=$1
src=${src%/}
[[ -f $src/index.json ]] || die "no index.json in $src"

adb=$(command -v adb || true)
for candidate in "${ANDROID_HOME:+$ANDROID_HOME/platform-tools/adb}" "$HOME/Android/Sdk/platform-tools/adb"; do
    [[ -z $adb && -n $candidate && -x $candidate ]] && adb=$candidate
done
[[ -n $adb ]] || die "adb not found"

run() {
    "$adb" ${serial[@]+"${serial[@]}"} "$@"
}

sync=()
help=$("$adb" help 2>&1 || true)
[[ $help == *--sync* ]] && sync=(--sync)

# On Android 11+ adb push may not create directories under Android/data, so make them first.
# Each is quoted for the device's shell; an apostrophe ends the quotes, stands escaped and reopens them.
quote="'"
escaped="'\\''"
dirs=()
while IFS= read -r -d '' dir; do
    dir=$dest${dir#"$src"}
    dirs+=("'${dir//$quote/"$escaped"}'")
done < <(find -L "$src" -type d -print0)
run shell mkdir -p "${dirs[@]}"
# "/." pushes the directory's contents, whether or not the destination already exists.
run push ${sync[@]+"${sync[@]}"} "$src/." "$dest"
# What adb creates belongs to the shell user and is closed to others, the app among them.
run shell "find $files -user shell -exec chmod o+rX {} +"

count=$(find -L "$src" -type f -name '*.mid' | wc -l)
echo "Pushed $((count)) .mid files to $dest"
