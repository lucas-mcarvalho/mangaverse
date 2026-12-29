#!/bin/bash
# Roda dentro do contêiner (ver ../build.sh): Java reduzido para Windows + executável, tudo num arquivo só.
set -euo pipefail
JDK_URL='https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13.1%2B2/OpenJDK21U-jdk_x64_windows_hotspot_21.0.13.1_2.zip'
JDK_SHA=bbebea1469996b276683c9299c227b294f85c847039c82633218186a4ad4fbf2
MODULES=java.base,java.desktop,java.instrument,java.logging,java.management,java.naming,java.net.http,java.prefs,java.scripting,java.sql,java.xml,jdk.accessibility,jdk.charsets,jdk.crypto.ec,jdk.crypto.mscapi,jdk.localedata,jdk.management,jdk.unsupported,jdk.zipfs
V=$(cat app/build/version.txt)
OUT=app/build/windows
JDK=/gh/jdk-win-$JDK_SHA

if [ ! -d "$JDK" ]; then
  curl -fsSL -o /tmp/jdk.zip "$JDK_URL"
  echo "$JDK_SHA  /tmp/jdk.zip" | sha256sum -c --quiet
  rm -rf "$JDK.tmp"; mkdir -p "$JDK.tmp"
  unzip -q /tmp/jdk.zip -d "$JDK.tmp"
  mv "$JDK.tmp"/*/ "$JDK"; rm -rf "$JDK.tmp" /tmp/jdk.zip
fi

rm -rf "$OUT"; mkdir -p "$OUT/app"
jlink --module-path "$JDK/jmods" --add-modules "$MODULES" --include-locales=pt-BR,en --strip-debug --no-header-files --no-man-pages --compress=zip-0 --output "$OUT/runtime"
# em bin/ ficam só as bibliotecas: os .exe do Java não são usados
rm -f "$OUT"/runtime/bin/*.exe
cp app/build/stage/*.jar "$OUT/app/"
cp app/build/classpath.txt "$OUT/app/"

W=$(mktemp -d); cp packaging/{launcher.c,launcher.rc,launcher.manifest,icon.ico} "$W"
( cd "$W"
  x86_64-w64-mingw32-windres "-DVERSION_COMMAS=${V//./,},0" "-DVERSION_TEXT=\\\"$V\\\"" launcher.rc -O coff -o rc.o
  # 8 MB de pilha: o main() do Java roda na thread principal
  x86_64-w64-mingw32-gcc -O2 -s -municode -mwindows -static -Wl,--stack,8388608 -I"$JDK/include" -I"$JDK/include/win32" launcher.c rc.o -o MangaVerse.exe -lole32 -lshell32 )
cp "$W/MangaVerse.exe" "$OUT/"
cp packaging/LICENCAS.txt "$OUT/"
printf %s "$V" > "$OUT/versao.txt"
[ "${1:-}" = "--so-pasta" ] || makensis -V2 -INPUTCHARSET UTF8 "-DVERSION=$V" "-DFILES=$PWD/$OUT" "-DOUT=$PWD/dist/MangaVerse-$V.exe" packaging/portatil.nsi
