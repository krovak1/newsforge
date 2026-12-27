; Soubor musí zůstat v UTF-8 s BOM, jinak NSIS na Windows rozbije háčky a čárky.
; makensis -DVER=0.1.0 -DSRC=<složka s NewsForge.exe> -DOUT=<soubor.exe> newsforge.nsi
Unicode true
SetCompressor /SOLID lzma
!include "MUI2.nsh"
!include "x64.nsh"
!define REG "Software\Microsoft\Windows\CurrentVersion\Uninstall\NewsForge"
!define EXE "$INSTDIR\NewsForge.exe"

Name "NewsForge ${VER}"
OutFile "${OUT}"
InstallDir "$PROGRAMFILES64\NewsForge"
InstallDirRegKey HKLM "${REG}" "InstallLocation"
RequestExecutionLevel admin
ManifestDPIAware true
VIProductVersion "${VER}.0"
VIAddVersionKey /LANG=0 "ProductName" "NewsForge"
VIAddVersionKey /LANG=0 "FileDescription" "Instalátor aplikace NewsForge"
VIAddVersionKey /LANG=0 "FileVersion" "${VER}"
VIAddVersionKey /LANG=0 "LegalCopyright" "GPL-3.0-or-later"

!define MUI_ICON "newsforge.ico"
!define MUI_UNICON "newsforge.ico"
!define MUI_ABORTWARNING
!define MUI_FINISHPAGE_RUN
!define MUI_FINISHPAGE_RUN_FUNCTION RunApp
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_COMPONENTS
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "Czech"
!insertmacro MUI_LANGUAGE "English"

LangString S_DESK ${LANG_CZECH} "Ikona na ploše"
LangString S_DESK ${LANG_ENGLISH} "Desktop icon"
LangString S_64 ${LANG_CZECH} "NewsForge vyžaduje 64bitové Windows 10 nebo 11."
LangString S_64 ${LANG_ENGLISH} "NewsForge requires 64-bit Windows 10 or 11."

Function .onInit
  ${IfNot} ${RunningX64}
    MessageBox MB_ICONSTOP "$(S_64)" /SD IDOK
    Abort
  ${EndIf}
  SetRegView 64
FunctionEnd
Function un.onInit
  SetRegView 64
FunctionEnd

; Aplikaci spustí Průzkumník, aby neběžela s právy správce po instalátoru.
Function RunApp
  Exec '"$WINDIR\explorer.exe" "${EXE}"'
FunctionEnd

!macro CLOSEAPP
  nsExec::Exec '"$SYSDIR\taskkill.exe" /F /IM NewsForge.exe'
  Pop $0
  Sleep 400
!macroend

Section "NewsForge" SEC_APP
  SectionIn RO
  SetShellVarContext all
  !insertmacro CLOSEAPP
  RMDir /r "$INSTDIR\_internal"
  SetOutPath "$INSTDIR"
  File /r "${SRC}\*.*"
  WriteUninstaller "$INSTDIR\uninstall.exe"
  CreateShortcut "$SMPROGRAMS\NewsForge.lnk" "${EXE}"
  WriteRegStr HKLM "${REG}" "DisplayName" "NewsForge"
  WriteRegStr HKLM "${REG}" "DisplayVersion" "${VER}"
  WriteRegStr HKLM "${REG}" "Publisher" "Marek Chromý"
  WriteRegStr HKLM "${REG}" "DisplayIcon" "${EXE}"
  WriteRegStr HKLM "${REG}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKLM "${REG}" "URLInfoAbout" "https://github.com/krovak1/newsforge"
  WriteRegStr HKLM "${REG}" "UninstallString" '"$INSTDIR\uninstall.exe"'
  WriteRegStr HKLM "${REG}" "QuietUninstallString" '"$INSTDIR\uninstall.exe" /S'
  WriteRegDWORD HKLM "${REG}" "NoModify" 1
  WriteRegDWORD HKLM "${REG}" "NoRepair" 1
  SectionGetSize ${SEC_APP} $0
  WriteRegDWORD HKLM "${REG}" "EstimatedSize" $0
SectionEnd

Section "$(S_DESK)" SEC_DESK
  SetShellVarContext all
  CreateShortcut "$DESKTOP\NewsForge.lnk" "${EXE}"
SectionEnd

Section "Uninstall"
  SetShellVarContext all
  !insertmacro CLOSEAPP
  ; maže se jen to, co nainstaloval instalátor – ne celá zvolená složka
  RMDir /r "$INSTDIR\_internal"
  Delete "${EXE}"
  Delete "$INSTDIR\LICENSE.txt"
  Delete "$INSTDIR\uninstall.exe"
  RMDir "$INSTDIR"
  Delete "$SMPROGRAMS\NewsForge.lnk"
  Delete "$DESKTOP\NewsForge.lnk"
  DeleteRegKey HKLM "${REG}"
SectionEnd
