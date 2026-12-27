Name:           newsforge
Version:        1.2.1
Release:        1%{?dist}
Summary:        NewsForge – české a slovenské zprávy na jednom místě
License:        GPL-3.0-or-later
URL:            https://github.com/krovak1/newsforge
Source0:        newsforge-%{version}.tar.gz
BuildArch:      noarch
Requires:       python3 python3-pyqt6 qt6-qtsvg qt6-qtimageformats
Recommends:     python3-certifi

%description
Čtečka zpráv z veřejných RSS kanálů českých a slovenských médií. Stejné zprávy
spojuje dohromady, třídí je do kategorií a přes OneDrive nebo pCloud má společné
uložené zprávy a nastavení s verzí pro Android.

%prep
%autosetup

%build

%install
bash packaging/install-files.sh %{buildroot}

%files
%{_bindir}/newsforge
%{_datadir}/newsforge
%{_datadir}/applications/newsforge.desktop
%{_datadir}/icons/hicolor/scalable/apps/newsforge.svg
%{_datadir}/pixmaps/newsforge.svg

%post
gtk-update-icon-cache -q %{_datadir}/icons/hicolor 2>/dev/null || :
update-desktop-database -q 2>/dev/null || :

%changelog
* Sun Dec 27 2026 Marek Chromý <marekchromy@seznam.cz> - 1.2.1-1
- První vydání
