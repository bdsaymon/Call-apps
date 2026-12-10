#!/usr/bin/env sh
set -eu
GRADLE_VERSION="8.9"
if command -v gradle >/dev/null 2>&1 && gradle --version 2>/dev/null | grep -q "Gradle 8.9"; then
  exec gradle "$@"
fi
GRADLE_HOME_DIR="${GRADLE_USER_HOME:-$HOME/.gradle}/smfta-wrapper/gradle-${GRADLE_VERSION}"
GRADLE_BIN="$GRADLE_HOME_DIR/bin/gradle"
if [ ! -x "$GRADLE_BIN" ]; then
  mkdir -p "$(dirname "$GRADLE_HOME_DIR")"
  TMP_DIR="$(mktemp -d)"
  trap 'rm -rf "$TMP_DIR"' EXIT INT TERM
  ARCHIVE="$TMP_DIR/gradle-${GRADLE_VERSION}-bin.zip"
  URL="https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip"
  if command -v curl >/dev/null 2>&1; then curl -fL "$URL" -o "$ARCHIVE"
  elif command -v wget >/dev/null 2>&1; then wget -O "$ARCHIVE" "$URL"
  else echo "curl or wget is required to download Gradle." >&2; exit 1; fi
  if command -v unzip >/dev/null 2>&1; then unzip -q "$ARCHIVE" -d "$TMP_DIR"
  else echo "unzip is required to install Gradle." >&2; exit 1; fi
  mkdir -p "$(dirname "$GRADLE_HOME_DIR")"
  rm -rf "$GRADLE_HOME_DIR"
  mv "$TMP_DIR/gradle-${GRADLE_VERSION}" "$GRADLE_HOME_DIR"
fi
exec "$GRADLE_BIN" "$@"
