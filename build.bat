@echo off
rem NewsForge - sestaveni pro Windows: dist\NewsForge-X.Y.Z-portable.exe, -portable.zip a dist\NewsForge-X.Y.Z-setup.exe
rem Potreba: Python 3.12+ (python.org) a NSIS pro instalator (winget install NSIS.NSIS).
setlocal
chcp 65001 >nul
cd /d "%~dp0"
where python >nul 2>&1 || ( echo Chybi Python: winget install Python.Python.3.13 & exit /b 1 )
python -c "import sys;sys.exit(sys.version_info<(3,12))" || ( echo Je potreba Python 3.12 nebo novejsi. & exit /b 1 )
python -c "import PyQt6,PyInstaller,certifi" >nul 2>&1 || python -m pip install PyQt6 pyinstaller certifi || exit /b 1
for /f %%v in ('python -c "import sys;sys.path.insert(0,'.');from newsforge_app.config import VERSION;print(VERSION)"') do set VER=%%v
if "%VER%"=="" ( echo Nelze precist verzi & exit /b 1 )
echo == NewsForge %VER%
if exist build rmdir /s /q build
if exist dist\NewsForge rmdir /s /q dist\NewsForge
python -m PyInstaller --noconfirm --clean --distpath dist --workpath build packaging\windows\newsforge-win.spec || exit /b 1
copy /y LICENSE dist\NewsForge\LICENSE.txt >nul
python -c "import shutil;shutil.make_archive(r'dist\NewsForge-%VER%-portable','zip','dist','NewsForge')" || exit /b 1
echo OK dist\NewsForge-%VER%-portable.exe
echo OK dist\NewsForge-%VER%-portable.zip
set NSIS=
for %%p in ("%ProgramFiles(x86)%\NSIS\makensis.exe" "%ProgramFiles%\NSIS\makensis.exe") do if exist %%p set NSIS=%%p
if not defined NSIS ( echo NSIS neni nainstalovany - instalator se nesestavil ^(winget install NSIS.NSIS^). & exit /b 0 )
%NSIS% /V2 /INPUTCHARSET UTF8 /DVER=%VER% "/DSRC=%CD%\dist\NewsForge" "/DOUT=%CD%\dist\NewsForge-%VER%-setup.exe" packaging\windows\newsforge.nsi || exit /b 1
echo OK dist\NewsForge-%VER%-setup.exe
endlocal
