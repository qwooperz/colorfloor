#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RELEASE_DIR="$ROOT_DIR/release"
GRADLE_BIN="${GRADLE_BIN:-$ROOT_DIR/gradlew}"
GRADLE_OFFLINE="${GRADLE_OFFLINE:-1}"
FORGE_JAVA_HOME="${FORGE_JAVA_HOME:-/usr/lib/jvm/java-21-openjdk}"
MOD_VERSION="$(grep '^mod_version=' "$ROOT_DIR/gradle.properties" | cut -d'=' -f2 | tr -d '\r')"

mkdir -p "$RELEASE_DIR"
rm -f "$RELEASE_DIR"/*.jar

build_fabric() {
    local label="$1"
    shift
    echo "=== Building Fabric Minecraft $label ==="
    if [ "$GRADLE_OFFLINE" = "1" ]; then
        "$GRADLE_BIN" "$@" build --offline
    else
        "$GRADLE_BIN" "$@" build
    fi
}

# Build root Fabric project (1.21.1 with bundled FastAsyncWorldEdit jar-in-jar)
build_fabric "1.21.1"
cp "$ROOT_DIR/build/libs/colorfloor-fabric-${MOD_VERSION}+mc1.21.1.jar" "$RELEASE_DIR/"

# Build all sibling Fabric version projects
for ver in 1.21.4 1.21.5 1.21.8 1.21.11 26.1.2 26.2 26.3 26.4.1; do
    build_fabric "$ver" -p "$ROOT_DIR/versions/$ver"
    cp "$ROOT_DIR/versions/$ver/build/libs/colorfloor-fabric-${MOD_VERSION}+mc${ver}.jar" "$RELEASE_DIR/"
done

# Build Forge 1.20.1 using its Gradle 8.8 wrapper and Java 21 (compiles to Java 17 bytecode)
echo "=== Building Forge Minecraft 1.20.1 ==="
FORGE_FLAGS=""
if [ "$GRADLE_OFFLINE" = "1" ]; then
    FORGE_FLAGS="--offline"
fi
if [ -d "$FORGE_JAVA_HOME" ]; then
    JAVA_HOME="$FORGE_JAVA_HOME" "$ROOT_DIR/forge/1.20.1/gradlew" -p "$ROOT_DIR/forge/1.20.1" build $FORGE_FLAGS
else
    "$ROOT_DIR/forge/1.20.1/gradlew" -p "$ROOT_DIR/forge/1.20.1" build $FORGE_FLAGS
fi
cp "$ROOT_DIR/forge/1.20.1/build/libs/colorfloor-forge-${MOD_VERSION}+mc1.20.1.jar" "$RELEASE_DIR/"

echo ""
echo "=== Built release jars ==="
ls -lh "$RELEASE_DIR/"
