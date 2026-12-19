#!/usr/bin/env bash
#
# Builds OpenChessDB as a self-contained application for the system this script runs on (macOS or
# Linux). The Java runtime is packed inside, so the user does not need Java installed.
#
#   dist/package.sh              the application, zipped (macOS) or as a .tar.gz (Linux)
#   dist/package.sh installer    a .dmg (macOS), a .deb or an .rpm (Linux) in addition
#
# Needs a JDK 25 with jpackage on the PATH (or in JAVA_HOME) and Maven. A package can only be built
# on the system it is for; for Windows see package.ps1. The result is in dist/out.
#
# Environment:  MVN_ARGS  extra arguments for Maven, e.g. "-o -DskipTests"
#               SKIP_BUILD=1  package what is in openchessdb-ui/target without running Maven
set -euo pipefail

cd "$(dirname "$0")/.."
ROOT=$PWD
OUT=$ROOT/dist/out
WORK=$ROOT/dist/work
WANT=${1:-app}

JAVA_BIN=${JAVA_HOME:+$JAVA_HOME/bin/}
command -v "${JAVA_BIN}jpackage" >/dev/null || { echo "jpackage not found: install a JDK 25 and put it on the PATH or set JAVA_HOME" >&2; exit 1; }

# Says what is being done and when: the steps below are silent, and a build that stands still
# on a build machine has to show where.
stage() { echo "== $(date +%H:%M:%S) $*"; }

if [ -z "${SKIP_BUILD:-}" ]; then
    stage "Maven: build and tests"
    # shellcheck disable=SC2086
    mvn -q ${MVN_ARGS:-} package
fi
stage "Files of the package"

JAR=$(ls "$ROOT"/openchessdb-ui/target/openchessdb-ui-*.jar | head -n 1)
VERSION=$(basename "$JAR" .jar); VERSION=${VERSION#openchessdb-ui-}; VERSION=${VERSION%-SNAPSHOT}

rm -rf "$WORK" "$OUT"
mkdir -p "$WORK/input" "$WORK/icons" "$OUT"
cp "$JAR" "$WORK/input/"
cp "$ROOT"/openchessdb-ui/target/lib/*.jar "$WORK/input/"
# the licenses, to be read without opening a jar; those of the Java runtime are in its folder "legal"
cp "$ROOT/LICENSE" "$ROOT/THIRD-PARTY.md" "$WORK/input/"
cp -R "$ROOT/licenses" "$WORK/input/licenses"
"${JAVA_BIN}java" -cp "$WORK/input/*" cz.technecium.openchessdb.ui.IconExport "$WORK/icons"

# what goes into the packed Java runtime: only the modules the application uses
MODULES=java.base,java.desktop,java.prefs,java.logging,java.management,java.xml,java.naming,java.net.http
COMMON=(--name OpenChessDB --input "$WORK/input" --main-jar "$(basename "$JAR")" --main-class cz.technecium.openchessdb.OpenChessDB
    --java-options "--enable-native-access=ALL-UNNAMED"
    --vendor "Martin Sobek" --copyright "Copyright (c) 2026 Martin Sobek"
    --description "Chess database" --dest "$OUT")

case "$(uname -s)" in
Darwin)
    ARCH=$(uname -m)
    # macOS does not accept a version that starts with 0
    MAC_VERSION=$VERSION; [ "${VERSION%%.*}" = 0 ] && MAC_VERSION=1.${VERSION#*.}
    MAC=(--add-modules "$MODULES" --app-version "$MAC_VERSION" --icon "$WORK/icons/openchessdb.icns" --mac-package-identifier cz.technecium.openchessdb
        --mac-package-name OpenChessDB)
    stage "jpackage: the application"
    "${JAVA_BIN}jpackage" --type app-image "${COMMON[@]}" "${MAC[@]}"
    stage "zip of the application"
    (cd "$OUT" && ditto -c -k --keepParent OpenChessDB.app "OpenChessDB-$VERSION-macos-$ARCH.zip")
    if [ "$WANT" = installer ]; then
        # Making the disk image asks the Finder to lay its window out, which now and then never
        # answers on a machine nobody is logged in to: it gets three minutes, three times.
        for attempt in 1 2 3; do
            stage "jpackage: the disk image, attempt $attempt"
            rm -f "$OUT"/*.dmg
            "${JAVA_BIN}jpackage" --type dmg "${COMMON[@]}" "${MAC[@]}" &
            JPACKAGE=$!
            # the watch holds no output of the build open, or the step would wait for its sleep to end
            (sleep 180; kill "$JPACKAGE") >/dev/null 2>&1 &
            WATCH=$!
            if wait "$JPACKAGE"; then DONE=1; else DONE=; fi
            kill "$WATCH" 2>/dev/null || true
            [ -n "$DONE" ] && break
            echo "the disk image was not made: it failed, or was stopped after three minutes" >&2
            # what the stopped attempt left behind is in the way of the next one
            pkill -f "hdiutil|osascript" 2>/dev/null || true
            [ "$attempt" = 3 ] && { echo "the disk image could not be made" >&2; exit 1; }
        done
        mv "$OUT/OpenChessDB-$MAC_VERSION.dmg" "$OUT/OpenChessDB-$VERSION-macos-$ARCH.dmg"
    fi
    ;;
Linux)
    ARCH=$(uname -m)
    # The runtime is put together here rather than by jpackage, to leave out the sound library of
    # Java. OpenChessDB makes no sound, and that library would make the .deb depend on the system's ALSA
    # package - which has different names in different releases (libasound2, libasound2t64), so the
    # installation failed wherever the name was not the one of the build machine.
    "${JAVA_BIN}jlink" --add-modules "$MODULES" --strip-debug --no-header-files --no-man-pages \
        --strip-native-commands --output "$WORK/runtime"
    rm -f "$WORK/runtime/lib/libjsound.so"
    LINUX=(--runtime-image "$WORK/runtime" --app-version "$VERSION" --icon "$WORK/icons/openchessdb.png")
    "${JAVA_BIN}jpackage" --type app-image "${COMMON[@]}" "${LINUX[@]}"
    tar -C "$OUT" -czf "$OUT/OpenChessDB-$VERSION-linux-$ARCH.tar.gz" OpenChessDB
    if [ "$WANT" = installer ]; then
        INSTALLER=(--license-file "$ROOT/LICENSE" --linux-shortcut --linux-menu-group "Game;BoardGame" --linux-app-category games --linux-package-name openchessdb)
        if command -v dpkg-deb >/dev/null && command -v fakeroot >/dev/null; then
            "${JAVA_BIN}jpackage" --type deb "${COMMON[@]}" "${LINUX[@]}" "${INSTALLER[@]}"
        elif command -v rpmbuild >/dev/null; then
            "${JAVA_BIN}jpackage" --type rpm "${COMMON[@]}" "${LINUX[@]}" "${INSTALLER[@]}"
        else
            echo "no installer was built: it needs dpkg-deb with fakeroot (.deb) or rpmbuild (.rpm)" >&2
        fi
    fi
    ;;
*)
    echo "unsupported system $(uname -s): on Windows run dist\\package.ps1" >&2
    exit 1
    ;;
esac

rm -rf "$WORK"
echo "Done:"
ls -1 "$OUT"
