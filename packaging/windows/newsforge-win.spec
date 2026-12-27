# PyInstaller: NewsForge.exe ve složce (pro instalátor a zip) a přenosný program v jediném .exe.
import os
import re

import certifi
from PyInstaller.utils.win32.versioninfo import (FixedFileInfo, StringFileInfo, StringStruct, StringTable, VarFileInfo,
                                                 VarStruct, VSVersionInfo)

ROOT = os.path.abspath(os.path.join(SPECPATH, "..", ".."))
with open(os.path.join(ROOT, "newsforge_app", "config.py"), encoding="utf-8") as f:
    VER = re.search(r'VERSION = "([^"]+)"', f.read()).group(1)
NUM = tuple((list(map(int, VER.split("."))) + [0] * 4)[:4])
ICON = os.path.join(SPECPATH, "newsforge.ico")

info = VSVersionInfo(ffi=FixedFileInfo(filevers=NUM, prodvers=NUM), kids=[
    StringFileInfo([StringTable("040504B0", [StringStruct(k, v) for k, v in (
        ("CompanyName", "Marek Chromý"), ("FileDescription", "NewsForge"), ("FileVersion", VER),
        ("LegalCopyright", "GPL-3.0-or-later"), ("OriginalFilename", "NewsForge.exe"), ("ProductName", "NewsForge"),
        ("ProductVersion", VER))])]), VarFileInfo([VarStruct("Translation", [0x0405, 1200])])])

APP = os.path.join(ROOT, "newsforge_app")
a = Analysis([os.path.join(ROOT, "newsforge.py")], pathex=[ROOT],
             datas=[(os.path.join(APP, "newsforge.svg"), "newsforge_app"), (os.path.join(APP, "data", "*.json"), "newsforge_app/data"), (certifi.where(), "certifi")],
             hiddenimports=["certifi"],
             excludes=["tkinter", "unittest", "pydoc", "test", "numpy", "PyQt6.QtQml", "PyQt6.QtQuick", "PyQt6.QtPdf", "PyQt6.QtMultimedia"])
a.binaries = [b for b in a.binaries if os.path.basename(b[0]).lower() != "opengl32sw.dll"]
a.datas = [d for d in a.datas if "translations" not in d[0].replace("\\", "/") or os.path.basename(d[0]) == "qtbase_cs.qm"]
pyz = PYZ(a.pure)
exe = EXE(pyz, a.scripts, exclude_binaries=True, name="NewsForge", console=False, icon=ICON, version=info, upx=False)
COLLECT(exe, a.binaries, a.datas, name="NewsForge", upx=False)
EXE(pyz, a.scripts, a.binaries, a.datas, name=f"NewsForge-{VER}-portable", console=False, icon=ICON, version=info, upx=False)
