#!/usr/bin/env bash
# Publishes a release on GitHub: tests, the signed APK and its checksum, the tag, the notes.
# Usage: tools/release.sh VERSION [--dry-run]
#
# VERSION is the build file's versionName, such as 0.1.0; its notes are the "## VERSION" section
# of CHANGELOG.md. --dry-run stops before the tag, the push and the release.
#
# If the tag was pushed and "gh release create" then failed, this script refuses to run again, as
# the tag exists. Either finish by hand, with the files still in out/ and the notes in a file:
#     gh release create vX.Y.Z out/notefall-X.Y.Z.apk out/notefall-X.Y.Z.apk.sha256 \
#         --verify-tag --title "notefall X.Y.Z" --notes-file NOTES
# (if a release or a draft was half made, "gh release delete vX.Y.Z" first), or remove the tag and
# start over:
#     git push origin :refs/tags/vX.Y.Z && git tag -d vX.Y.Z
set -euo pipefail

cd "$(dirname "$0")/.."

die() {
    echo "release: $*" >&2
    exit 1
}

dry=0
version=
for arg in "$@"; do
    case $arg in
        --dry-run) dry=1 ;;
        -*) die "unknown option $arg" ;;
        *)
            [[ -z $version ]] || die "usage: release.sh VERSION [--dry-run]"
            version=$arg
            ;;
    esac
done
[[ -n $version ]] || die "usage: release.sh VERSION [--dry-run]"
tag=v$version
apk=out/notefall-$version.apk

[[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || die "$version is not a version X.Y.Z"
[[ -z $(git status --porcelain) ]] || die "the tree has uncommitted changes"
declared=$(sed -n 's/^ *versionName = "\(.*\)"/\1/p' app/build.gradle.kts)
[[ $version == "$declared" ]] || die "the build file's versionName is $declared, not $version"
code=$(sed -n 's/^ *versionCode = \([0-9]*\)$/\1/p' app/build.gradle.kts)
IFS=. read -r major minor patch <<<"$version"
expected=$((10#$major * 10000 + 10#$minor * 100 + 10#$patch))
[[ $code == "$expected" ]] || die "the build file's versionCode is $code, not $expected"
! git rev-parse -q --verify "refs/tags/$tag" >/dev/null || die "tag $tag exists already"
notes=$(awk -v version="$version" '/^## / { inside = ($2 == version); next } inside' CHANGELOG.md)
[[ -n ${notes//[[:space:]]/} ]] || die "CHANGELOG.md has no section for $version"

sdk=${ANDROID_HOME:-}
[[ -n $sdk || ! -f local.properties ]] || sdk=$(sed -n 's/^sdk\.dir=//p' local.properties)
sdk=${sdk:-$HOME/Android/Sdk}
apksigner=$(find "$sdk/build-tools" -maxdepth 2 -name apksigner 2>/dev/null | sort -V | tail -n 1)
[[ -n $apksigner ]] || die "apksigner not found in $sdk/build-tools"
if [[ $dry == 0 ]]; then
    command -v gh >/dev/null || die "gh not found"
    gh auth status >/dev/null 2>&1 || die "gh is not logged in"
fi

# What is released must be what is published on main.
head=$(git rev-parse HEAD)
unpublished=
if ! git fetch origin; then
    unpublished="origin could not be fetched"
elif [[ $head != "$(git rev-parse -q --verify refs/remotes/origin/main)" ]]; then
    unpublished="HEAD is not origin/main"
fi
if [[ -n $unpublished ]]; then
    [[ $dry == 1 ]] || die "$unpublished"
    echo "release: warning: $unpublished" >&2
fi

make test
make release
[[ -f $apk ]] || die "no signed APK: is the signing properties file there?"
certificates=$("$apksigner" verify --print-certs "$apk") || die "the signature does not verify"
signed=$(sed -n 's/.*certificate SHA-256 digest: //p' <<<"$certificates" | sort -u)
[[ $signed == "$(<tools/release-cert.sha256)" ]] ||
    die "the APK is signed with another certificate than tools/release-cert.sha256 names: $signed"
(cd out && sha256sum "notefall-$version.apk" >"notefall-$version.apk.sha256")

# The build must not have changed what the tag will point at.
[[ -z $(git status --porcelain) ]] || die "the build changed the tree"
[[ $(git rev-parse HEAD) == "$head" ]] || die "HEAD moved during the build"

if [[ $dry == 1 ]]; then
    echo "Dry run. Built $apk and $apk.sha256. Would now:"
    echo "  create the annotated tag $tag at $(git rev-parse --short "$head")"
    echo "  push it to origin"
    echo "  run gh release create $tag with both files and these notes:"
    sed 's/^/    /' <<<"$notes"
    exit 0
fi

git tag -a "$tag" -m "notefall $version" "$head"
git push origin "$tag"
gh release create "$tag" "$apk" "$apk.sha256" --verify-tag --title "notefall $version" --notes-file - <<<"$notes"
