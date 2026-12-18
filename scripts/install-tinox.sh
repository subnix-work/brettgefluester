#!/usr/bin/env bash
# Installs the public Tinox release (compiler, runtime, core modules) on Debian/Ubuntu.
# Used by CI; the Dockerfile does the same steps inline.
set -euo pipefail

TINOX_VERSION="${TINOX_VERSION:-2.9.11}"
TINOX_SHA256="${TINOX_SHA256:-2a6ff44a60f5883a03b9dfb48e826fded993a5b6db549cb00e6ac434a02e4b4f}"
SUDO=""
if [ "$(id -u)" != "0" ]; then SUDO="sudo"; fi

$SUDO apt-get update
$SUDO apt-get install -y --no-install-recommends \
  ca-certificates curl llvm clang libc6-dev libgc-dev zlib1g-dev libssl-dev libpq-dev

tmp="$(mktemp -d)"
curl -fsSL -o "$tmp/tinox.tar.gz" \
  "https://github.com/subnix-work/tinox/releases/download/v${TINOX_VERSION}/tinox-${TINOX_VERSION}-linux-x86_64.tar.gz"
echo "${TINOX_SHA256}  $tmp/tinox.tar.gz" | sha256sum -c -
mkdir -p "$tmp/x"
tar xzf "$tmp/tinox.tar.gz" -C "$tmp/x" --strip-components=1
$SUDO install -m 0755 "$tmp/x/tinox" /usr/local/bin/tinox
$SUDO mkdir -p /usr/share/tinox/core/tinox
$SUDO cp "$tmp/x/runtime.c" "$tmp/x/runtime.h" /usr/share/tinox/
$SUDO rm -rf /usr/share/tinox/core/tinox/core
$SUDO cp -r "$tmp/x/core/core" /usr/share/tinox/core/tinox/core
rm -rf "$tmp"
tinox --version
