#!/usr/bin/env bash
#
# Builds OpenChessDB as one runnable jar with its libraries inside, for any system that has Java 25:
#
#   java -jar OpenChessDB-2.0.2.jar [database.tby]
#
#   dist/jar.sh
#
# Needs a JDK 25 on the PATH (or in JAVA_HOME) and Maven. The result is in dist/out, beside the
# packages of package.sh; unlike that script, this one leaves what is already there.
#
# Environment:  MVN_ARGS  extra arguments for Maven, e.g. "-o -DskipTests"
#               SKIP_BUILD=1  pack what is in openchessdb-ui/target without running Maven
set -euo pipefail

cd "$(dirname "$0")/.."
ROOT=$PWD
OUT=$ROOT/dist/out
WORK=$ROOT/dist/work-jar

JAVA_BIN=${JAVA_HOME:+$JAVA_HOME/bin/}
command -v "${JAVA_BIN}jar" >/dev/null || { echo "jar not found: install a JDK 25 and put it on the PATH or set JAVA_HOME" >&2; exit 1; }

if [ -z "${SKIP_BUILD:-}" ]; then
    # shellcheck disable=SC2086
    # the service of the lessons (openchessdb-cloud) is no part of the application: it is not built here
    mvn -q -DskipCloud ${MVN_ARGS:-} package
fi

POM_VERSION=$(sed -n 's:.*<version>\(.*\)</version>.*:\1:p' "$ROOT/pom.xml" | head -n 1)
JAR=$ROOT/openchessdb-ui/target/openchessdb-ui-$POM_VERSION.jar
[ -f "$JAR" ] || { echo "$JAR is not there: build the project first" >&2; exit 1; }
VERSION=${POM_VERSION%-SNAPSHOT}

rm -rf "$WORK"
mkdir -p "$WORK/all/META-INF/services" "$WORK/one" "$OUT"

# Which libraries: those the application's jar names in its manifest (a long line of a manifest
# goes on in the next one after a space). The folder of libraries may hold older ones too.
(cd "$WORK/one" && "${JAVA_BIN}jar" xf "$JAR" META-INF/MANIFEST.MF)
CLASS_PATH=$(tr -d '\r' < "$WORK/one/META-INF/MANIFEST.MF" | awk '
    /^Class-Path: / { on = 1; line = substr($0, 13); next }
    on && /^ /      { line = line substr($0, 2); next }
                    { on = 0 }
    END             { print line }')
LIBRARIES=()
for name in $CLASS_PATH; do
    LIBRARIES+=("$ROOT/openchessdb-ui/target/$name")
done
[ ${#LIBRARIES[@]} -gt 0 ] || { echo "the application's jar names no libraries" >&2; exit 1; }

# The libraries first and the application last, so that where two have a file of the same name the
# application's is the one that stays. Lists of service providers are joined, not replaced.
for jar in "${LIBRARIES[@]}" "$JAR"; do
    [ -f "$jar" ] || { echo "$jar is not there" >&2; exit 1; }
    rm -rf "$WORK/one" && mkdir "$WORK/one"
    (cd "$WORK/one" && "${JAVA_BIN}jar" xf "$jar")
    # each library's own module description, signature, index and manifest make no sense in a jar of all
    rm -f "$WORK/one/module-info.class" "$WORK/one/META-INF/versions"/*/module-info.class "$WORK/one/META-INF/MANIFEST.MF" \
        "$WORK/one/META-INF/INDEX.LIST" \
        "$WORK/one/META-INF"/*.SF "$WORK/one/META-INF"/*.RSA "$WORK/one/META-INF"/*.DSA "$WORK/one/META-INF"/*.EC
    if [ -d "$WORK/one/META-INF/services" ]; then
        for service in "$WORK/one/META-INF/services"/*; do
            [ -f "$service" ] || continue
            cat "$service" >> "$WORK/all/META-INF/services/$(basename "$service")"
            echo >> "$WORK/all/META-INF/services/$(basename "$service")"
        done
        rm -rf "$WORK/one/META-INF/services"
    fi
    cp -R "$WORK/one/." "$WORK/all/"
done
cp "$ROOT/LICENSE" "$WORK/all/META-INF/LICENSE"
cp "$ROOT/THIRD-PARTY.md" "$WORK/all/META-INF/THIRD-PARTY.md"
mkdir -p "$WORK/all/META-INF/licenses"
cp "$ROOT"/licenses/* "$WORK/all/META-INF/licenses/"

# Multi-Release: a library has classes of its own for newer Java in META-INF/versions.
cat > "$WORK/manifest" <<EOF
Main-Class: cz.openchessdb.OpenChessDB
Implementation-Title: OpenChessDB
Implementation-Version: $POM_VERSION
Multi-Release: true
Enable-Native-Access: ALL-UNNAMED
Add-Opens: java.prefs/java.util.prefs
EOF

RESULT=$OUT/OpenChessDB-$VERSION.jar
rm -f "$RESULT"
"${JAVA_BIN}jar" --create --file "$RESULT" --manifest "$WORK/manifest" -C "$WORK/all" .
rm -rf "$WORK"
echo "$RESULT"
