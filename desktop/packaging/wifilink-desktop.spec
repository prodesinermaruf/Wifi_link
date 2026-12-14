Name:           wifilink-desktop
Version:        2.0.0
Release:        1%{?dist}
Summary:        WiFiLink Desktop Linux Remote Control Companion
License:        MIT
BuildArch:      noarch
Requires:       python3 >= 3.10, python3-cryptography, libXtst, libX11, pipewire, xdg-desktop-portal, wmctrl, xdotool
Recommends:     gstreamer1-plugins-base, python3-tkinter, python3-zeroconf

%description
WiFiLink Desktop provides permission-based Linux desktop screen sharing
(Wayland PipeWire & X11), mouse/keyboard control, window/process management,
and authenticated file access with the WiFiLink Android application.

%install
mkdir -p %{buildroot}/usr/bin
mkdir -p %{buildroot}/usr/lib/wifilink-desktop/wifilink_desktop
mkdir -p %{buildroot}/usr/share/applications
mkdir -p %{buildroot}/usr/share/icons/hicolor/scalable/apps
mkdir -p %{buildroot}/usr/lib/systemd/user
cp -r %{_sourcedir}/wifilink_desktop/*.py %{buildroot}/usr/lib/wifilink-desktop/wifilink_desktop/
cp %{_sourcedir}/packaging/assets/wifilink-desktop.desktop %{buildroot}/usr/share/applications/
cp %{_sourcedir}/packaging/assets/wifilink-desktop.svg %{buildroot}/usr/share/icons/hicolor/scalable/apps/
cp %{_sourcedir}/packaging/assets/wifilink-desktop.service %{buildroot}/usr/lib/systemd/user/
cat > %{buildroot}/usr/bin/wifilink-desktop <<'EOF'
#!/usr/bin/env bash
export PYTHONPATH="/usr/lib/wifilink-desktop${PYTHONPATH:+:$PYTHONPATH}"
exec python3 -m wifilink_desktop.app "$@"
EOF
chmod 0755 %{buildroot}/usr/bin/wifilink-desktop

%files
/usr/bin/wifilink-desktop
/usr/lib/wifilink-desktop/wifilink_desktop/*.py
/usr/share/applications/wifilink-desktop.desktop
/usr/share/icons/hicolor/scalable/apps/wifilink-desktop.svg
/usr/lib/systemd/user/wifilink-desktop.service
