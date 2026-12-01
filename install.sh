#!/usr/bin/env bash
# Installs the kmpli launcher, which downloads the kmpli binary on first run and verifies it
# against the release's SHA256SUMS before running it.
#
#   curl -fsSL https://raw.githubusercontent.com/chornge/kmpli/main/install.sh | bash
#
# Set KMPLI_INSTALL_DIR to install somewhere other than /usr/local/bin, such as ~/.local/bin.

set -euo pipefail

REPO="chornge/kmpli"
LAUNCHER_URL="https://raw.githubusercontent.com/$REPO/main/kmpli"
INSTALL_DIR="${KMPLI_INSTALL_DIR:-/usr/local/bin}"
TARGET="$INSTALL_DIR/kmpli"

case "$(uname -s)" in
  Darwin | Linux) ;;
  *)
    echo "This installer supports macOS and Linux. On Windows, use install.ps1." >&2
    exit 1
    ;;
esac

tmp=$(mktemp)
trap 'rm -f "$tmp"' EXIT

# Always downloaded, never copied from the current directory: under `curl | bash` that is
# wherever the user happened to be, and whatever sits there would be installed with sudo.
echo "Downloading the kmpli launcher..."
if command -v curl >/dev/null 2>&1; then
  curl -fsSL "$LAUNCHER_URL" -o "$tmp"
elif command -v wget >/dev/null 2>&1; then
  wget -q "$LAUNCHER_URL" -O "$tmp"
else
  echo "curl or wget is required to download the launcher." >&2
  exit 1
fi
head -n 1 "$tmp" | grep -q '^#!' || { echo "The download is not the launcher script; nothing was installed." >&2; exit 1; }

if mkdir -p "$INSTALL_DIR" 2>/dev/null && [ -w "$INSTALL_DIR" ]; then
  install -m 755 "$tmp" "$TARGET"
else
  echo "Writing to $INSTALL_DIR needs administrator rights, so sudo may ask for your password."
  sudo mkdir -p "$INSTALL_DIR"
  sudo install -m 755 "$tmp" "$TARGET"
fi

echo "Installed the kmpli launcher at $TARGET"
echo ""
echo "   The binary is downloaded and checked against its release's SHA256SUMS on first run."
echo "   Run 'kmpli --help' to get started, and 'kmpli --update' to upgrade later."
