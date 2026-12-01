#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DESKTOP_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
DIST_DIR="$DESKTOP_DIR/dist"
mkdir -p "$DIST_DIR"

if ! command -v rpmbuild >/dev/null 2>&1; then
    echo "ERROR: rpmbuild is not installed on this host. Install rpm-build on Fedora/RHEL and re-run." >&2
    exit 1
fi

TOPDIR="$DESKTOP_DIR/build/rpmbuild"
rm -rf "$TOPDIR"
mkdir -p "$TOPDIR"/{BUILD,RPMS,SOURCES,SPECS,SRPMS}
cp -r "$DESKTOP_DIR/wifilink_desktop" "$TOPDIR/SOURCES/"
cp -r "$DESKTOP_DIR/packaging" "$TOPDIR/SOURCES/"

rpmbuild -bb "$SCRIPT_DIR/wifilink-desktop.spec" --define "_topdir $TOPDIR" --define "_sourcedir $TOPDIR/SOURCES"
find "$TOPDIR/RPMS" -name "*.rpm" -exec cp {} "$DIST_DIR/" \;
echo "RPM package copied to $DIST_DIR"
