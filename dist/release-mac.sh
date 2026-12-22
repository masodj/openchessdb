#!/usr/bin/env bash
#
# Builds the packages of a release for the Mac this script runs on - the zipped application and the
# disk image - and attaches them to the release on GitHub, in place of the ones of the build
# machine there. For when that machine does not get the disk image done.
#
#   dist/release-mac.sh            the release of the tag the checked-out commit has
#   dist/release-mac.sh v1.9.4     the release of that tag, which has to be checked out
#
# Needs what dist/package.sh needs (a JDK 25 with jpackage, Maven) and the GitHub CLI, logged in
# (gh auth login). The tag has to be pushed first: the workflow on GitHub creates the release.
#
# Environment:  ALLOW_DIRTY=1  build although files of the working tree differ from the tag
#               MVN_ARGS, SKIP_BUILD  as for dist/package.sh
set -euo pipefail

cd "$(dirname "$0")/.."

[ "$(uname -s)" = Darwin ] || { echo "this script is for a Mac" >&2; exit 1; }
command -v gh >/dev/null || { echo "the GitHub CLI (gh) was not found: brew install gh, then gh auth login" >&2; exit 1; }

TAG=${1:-$(git describe --tags --exact-match 2>/dev/null || true)}
[ -n "$TAG" ] || { echo "the checked-out commit has no tag: check the release out (git checkout v1.2.3) or name its tag" >&2; exit 1; }
[ "$(git rev-parse HEAD)" = "$(git rev-parse "$TAG^{commit}" 2>/dev/null)" ] \
    || { echo "the tag $TAG is not what is checked out: git checkout $TAG" >&2; exit 1; }
if [ -z "${ALLOW_DIRTY:-}" ] && [ -n "$(git status --porcelain --untracked-files=no)" ]; then
    echo "files of the working tree differ from $TAG and would get into the packages:" >&2
    git status --short --untracked-files=no >&2
    echo "put them away (git stash), or run with ALLOW_DIRTY=1" >&2
    exit 1
fi
gh release view "$TAG" >/dev/null 2>&1 \
    || { echo "GitHub has no release $TAG yet: push the tag (git push origin $TAG) and wait until the workflow has created it" >&2; exit 1; }

bash dist/package.sh installer

shopt -s nullglob
files=(dist/out/*.zip dist/out/*.dmg)
[ ${#files[@]} -eq 2 ] || { echo "expected the zip and the disk image in dist/out, found: ${files[*]:-nothing}" >&2; exit 1; }
VERSION=${TAG#v}
for f in "${files[@]}"; do
    case "$(basename "$f")" in
        OpenChessDB-"$VERSION"-macos-*) ;;
        *) echo "$(basename "$f") is not of version $VERSION: the poms of this commit say another version than its tag" >&2; exit 1 ;;
    esac
done

echo "== attaching to the release $TAG:"
printf '   %s\n' "${files[@]}"
gh release upload "$TAG" "${files[@]}" --clobber

# The checksums of the release are made by the workflow, from the files the release has when its
# job "Checksums" runs: after this upload that job has to run again.
RUN=$(gh run list --workflow release.yml --branch "$TAG" --limit 1 --json databaseId,status --jq '.[0] | "\(.databaseId) \(.status)"' 2>/dev/null || true)
RUN_ID=${RUN%% *}
if [ -n "$RUN_ID" ] && [ "${RUN#* }" = completed ]; then
    JOB=$(gh run view "$RUN_ID" --json jobs --jq '.jobs[] | select(.name == "Checksums") | .databaseId' 2>/dev/null || true)
    if [ -n "$JOB" ] && gh run rerun --job "$JOB" >/dev/null 2>&1; then
        echo "== the job Checksums of the workflow runs again: SHA256SUMS will be of these files"
        exit 0
    fi
fi
echo "== SHA256SUMS of the release is not of these files yet: when the workflow of $TAG has finished, run its job"
echo "   Checksums again (on GitHub: Actions, the run of $TAG, Re-run jobs), or cancel the run first if it hangs."
