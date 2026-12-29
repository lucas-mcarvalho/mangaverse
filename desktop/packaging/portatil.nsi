; MangaVerse.exe para baixar e abrir: um arquivo só, sem instalador.
; O programa fica compactado aqui dentro. Na primeira vez (e quando a versão muda) é aberto em
; %LOCALAPPDATA%\MangaVerse\programa; nas outras, este arquivo só chama o que já está lá.
Unicode true
!include LogicLib.nsh
!include WordFunc.nsh
!include x64.nsh

; outra pasta só para testar sem mexer no programa de quem usa
!ifndef BASE
  !define BASE "$LOCALAPPDATA\MangaVerse"
!endif

Name "MangaVerse"
Caption "MangaVerse"
OutFile "${OUT}"
Icon "icon.ico"
RequestExecutionLevel user
CRCCheck off
AutoCloseWindow true
AllowSkipFiles off
BrandingText " "
ShowInstDetails nevershow
SetCompressor /SOLID lzma
SetCompressorDictSize 64
LoadLanguageFile "${NSISDIR}\Contrib\Language files\PortugueseBR.nlf"
VIProductVersion "${VERSION}.0"
VIAddVersionKey /LANG=1046 "ProductName" "MangaVerse"
VIAddVersionKey /LANG=1046 "FileDescription" "MangaVerse"
VIAddVersionKey /LANG=1046 "FileVersion" "${VERSION}"
VIAddVersionKey /LANG=1046 "ProductVersion" "${VERSION}"
VIAddVersionKey /LANG=1046 "LegalCopyright" "MangaVerse"

SubCaption 3 " - preparando a primeira abertura"
Page instfiles

Var Base
Var Current

Function .onInit
  ${IfNot} ${RunningX64}
    MessageBox MB_ICONSTOP "O MangaVerse precisa do Windows de 64 bits."
    Abort
  ${EndIf}
  StrCpy $Base "${BASE}"
  ; já aberto antes, na mesma versão ou em uma mais nova (atualizada pelo próprio app): vai direto
  ${If} ${FileExists} "$Base\programa\MangaVerse.exe"
  ${AndIf} ${FileExists} "$Base\programa\versao.txt"
    ClearErrors
    FileOpen $0 "$Base\programa\versao.txt" r
    FileRead $0 $Current
    FileClose $0
    ${VersionCompare} "$Current" "${VERSION}" $1
    ${If} $1 != 2
      Exec '"$Base\programa\MangaVerse.exe"'
      Quit
    ${EndIf}
  ${EndIf}
FunctionEnd

Section
  DetailPrint "Preparando o MangaVerse (só nesta vez)…"
  ; monta ao lado e troca no fim: se a energia cair no meio, a versão anterior continua inteira
  RMDir /r "$Base\programa.novo"
  SetOutPath "$Base\programa.novo"
  ClearErrors
  File /r "${FILES}/*"
  ${If} ${Errors}
    MessageBox MB_ICONSTOP "Não foi possível preparar o MangaVerse. Confira se há 600 MB livres no disco e abra de novo."
    Abort
  ${EndIf}
  SetOutPath "$TEMP"

  ; a versão antiga pode ainda estar fechando (atualização pelo app). Nunca é encerrada à força.
  StrCpy $1 0
  again:
  ${If} ${FileExists} "$Base\programa\MangaVerse.exe"
    ClearErrors
    FileOpen $0 "$Base\programa\MangaVerse.exe" a
    ${If} ${Errors}
      IntOp $1 $1 + 1
      Sleep 500
      IntCmp $1 40 0 again
      StrCpy $1 0
      MessageBox MB_RETRYCANCEL|MB_ICONEXCLAMATION "O MangaVerse antigo está aberto. Feche-o (também no ícone perto do relógio) e clique em Repetir." IDRETRY again
      Abort
    ${EndIf}
    FileClose $0
    RMDir /r "$Base\programa"
  ${EndIf}
  ClearErrors
  Rename "$Base\programa.novo" "$Base\programa"
  ${If} ${Errors}
    MessageBox MB_ICONSTOP "Não foi possível preparar o MangaVerse. Reinicie o computador e abra de novo."
    Abort
  ${EndIf}
  Exec '"$Base\programa\MangaVerse.exe"'
SectionEnd
