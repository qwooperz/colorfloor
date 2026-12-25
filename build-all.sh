#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RELEASE_DIR="$ROOT_DIR/release"
GRADLE_BIN="${GRADLE_BIN:-$ROOT_DIR/gradlew}"
GRADLE_OFFLINE="${GRADLE_OFFLINE:-1}"
MOD_VERSION="$(grep '^mod_version=' "$ROOT_DIR/gradle.properties" | cut -d'=' -f2 | tr -d '\r')"

mkdir -p "$RELEASE_DIR"
rm -f "$RELEASE_DIR"/*.jar

build_one() {
    local label="$1"
    shift
    echo "=== Building Minecraft $label ==="
    if [ "$GRADLE_OFFLINE" = "1" ]; then
        "$GRADLE_BIN" "$@" build --offline
    else
        "$GRADLE_BIN" "$@" build
    fi
}

# Build root project (1.21.1 with bundled FastAsyncWorldEdit jar-in-jar)
build_one "1.21.1"
cp "$ROOT_DIR/build/libs/colorfloor-${MOD_VERSION}+mc1.21.1.jar" "$RELEASE_DIR/"

# Build all sibling version projects
for ver in 1.21.4 1.21.5 1.21.8 1.21.11 26.1.2 26.2 26.3 26.4.1; do
    build_one "$ver" -p "$ROOT_DIR/versions/$ver"
    cp "$ROOT_DIR/versions/$ver/build/libs/colorfloor-${MOD_VERSION}+mc${ver}.jar" "$RELEASE_DIR/"
done

echo ""
echo "=== Built release jars ==="
ls -lh "$RELEASE_DIR/"
