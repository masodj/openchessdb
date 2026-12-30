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
    # the service of the lessons (openchessdb-cloud) is no part of the application: it is not built here
    mvn -q -DskipCloud ${MVN_ARGS:-} package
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
"${JAVA_BIN}java" -cp "$WORK/input/*" cz.openchessdb.ui.IconExport "$WORK/icons"

# what goes into the packed Java runtime: only the modules the application uses
MODULES=java.base,java.desktop,java.prefs,java.logging,java.management,java.xml,java.naming,java.net.http
COMMON=(--name OpenChessDB --input "$WORK/input" --main-jar "$(basename "$JAR")" --main-class cz.openchessdb.OpenChessDB
    --java-options "--enable-native-access=ALL-UNNAMED"
    --java-options "--add-opens=java.prefs/java.util.prefs=ALL-UNNAMED"
    --vendor "Martin Sobek" --copyright "Copyright (c) 2026 Martin Sobek"
    --description "Chess database" --dest "$OUT")

case "$(uname -s)" in
Darwin)
    ARCH=$(uname -m)
    # macOS does not accept a version that starts with 0
    MAC_VERSION=$VERSION; [ "${VERSION%%.*}" = 0 ] && MAC_VERSION=1.${VERSION#*.}
    MAC=(--add-modules "$MODULES" --app-version "$MAC_VERSION" --icon "$WORK/icons/openchessdb.icns" --mac-package-identifier cz.openchessdb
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
            (sleep 180; pkill -P "$JPACKAGE"; kill "$JPACKAGE") >/dev/null 2>&1 &
            WATCH=$!
            if wait "$JPACKAGE"; then DONE=1; else DONE=; fi
            kill "$WATCH" 2>/dev/null || true
            [ -n "$DONE" ] && break
            echo "the disk image was not made: it failed, or was stopped after three minutes" >&2
            [ "$attempt" = 3 ] && { echo "the disk image could not be made" >&2; exit 1; }
        done
        mv "$OUT/OpenChessDB-$MAC_VERSION.dmg" "$OUT/OpenChessDB-$VERSION-macos-$ARCH.dmg"
    fi
    ;;
Linux)
    ARCH=$(uname -m)
    # The runtime is put together here rather than by jpackage, to decide about the sound library of
    # Java. The archive has it: the sounds of the board are heard where the system has ALSA, and the
    # program is silent where it has not. The installer is made without it and gets it afterwards (see
    # below): with it, jpackage would make the .deb depend on the system's ALSA package - which has
    # different names in different releases (libasound2, libasound2t64), so the installation failed
    # wherever the name was not the one of the build machine. An .rpm stays without the sounds.
    "${JAVA_BIN}jlink" --add-modules "$MODULES" --strip-debug --no-header-files --no-man-pages \
        --strip-native-commands --output "$WORK/runtime"
    LINUX=(--runtime-image "$WORK/runtime" --app-version "$VERSION" --icon "$WORK/icons/openchessdb.png")
    "${JAVA_BIN}jpackage" --type app-image "${COMMON[@]}" "${LINUX[@]}"
    # The .tar.gz is the portable program: with this file in its folder, settings, log and downloads
    # stay in the folder "data" beside it. The packages below do not have it.
    echo "With this file here, OpenChessDB keeps its settings, its log and what it downloads in the folder 'data' beside it. Delete the file to have them in the usual places of the system." > "$OUT/OpenChessDB/portable"
    tar -C "$OUT" -czf "$OUT/OpenChessDB-$VERSION-linux-$ARCH.tar.gz" OpenChessDB
    rm -f "$OUT/OpenChessDB/portable"
    cp "$WORK/runtime/lib/libjsound.so" "$WORK/libjsound.so"
    rm -f "$WORK/runtime/lib/libjsound.so"
    if [ "$WANT" = installer ]; then
        INSTALLER=(--license-file "$ROOT/LICENSE" --linux-shortcut --linux-menu-group "Game;BoardGame" --linux-app-category games --linux-package-name openchessdb)
        if command -v dpkg-deb >/dev/null && command -v fakeroot >/dev/null; then
            "${JAVA_BIN}jpackage" --type deb "${COMMON[@]}" "${LINUX[@]}" "${INSTALLER[@]}"
            # The sound library goes into the finished package: made without it, the package does not
            # depend on ALSA, and it only recommends it, under both names. Where ALSA is, the sounds are
            # heard; where it is not, the program is silent. Saying the moves of a game that plays by itself
            # needs a program that speaks - spd-say of speech-dispatcher, or espeak-ng -: recommended as well,
            # never required, since without one the game only plays on in silence.
            for DEB in "$OUT"/*.deb; do
                rm -rf "$WORK/deb"
                dpkg-deb -R "$DEB" "$WORK/deb"
                JAVA_LIB=$(find "$WORK/deb" -name libjava.so -print -quit)
                [ -n "$JAVA_LIB" ] || { echo "the package has no Java runtime to add the sound library to" >&2; exit 1; }
                cp "$WORK/libjsound.so" "$(dirname "$JAVA_LIB")/libjsound.so"
                chmod 644 "$(dirname "$JAVA_LIB")/libjsound.so"
                if grep -q '^Recommends:' "$WORK/deb/DEBIAN/control"; then
                    sed -i 's/^Recommends: \(.*\)$/Recommends: \1, libasound2 | libasound2t64, speech-dispatcher | espeak-ng/' "$WORK/deb/DEBIAN/control"
                else
                    sed -i 's/^\(Depends:.*\)$/\1\nRecommends: libasound2 | libasound2t64, speech-dispatcher | espeak-ng/' "$WORK/deb/DEBIAN/control"
                fi
                grep -q '^Recommends:.*libasound2' "$WORK/deb/DEBIAN/control" \
                    || echo "Recommends: libasound2 | libasound2t64, speech-dispatcher | espeak-ng" >> "$WORK/deb/DEBIAN/control"
                if grep -q '^Depends:.*libasound' "$WORK/deb/DEBIAN/control"; then
                    echo "the package depends on ALSA, which it must not" >&2; exit 1
                fi
                dpkg-deb --root-owner-group -b "$WORK/deb" "$DEB" >/dev/null
            done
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
