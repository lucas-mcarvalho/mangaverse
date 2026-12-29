#!/bin/bash
# Monta dist/MangaVerse-<versão>.exe, um arquivo só. Só precisa de Docker (roda no Linux ou no WSL).
#   ./build.sh          compila, testa e monta o .exe
#   ./build.sh --rapido sem os testes
set -euo pipefail
cd "$(dirname "$0")"
IMG=mangaverse-desktop-build
CACHE="${XDG_CACHE_HOME:-$HOME/.cache}/mangaverse-desktop"
mkdir -p "$CACHE" dist
docker build -q -t "$IMG" packaging </dev/null >/dev/null
run() { docker run --rm -u "$(id -u):$(id -g)" -v "$PWD/..:/w" -v "$CACHE:/gh" -e GRADLE_USER_HOME=/gh -e HOME=/gh -w /w/desktop "$IMG" "$@" </dev/null; }
[ "${1:-}" = "--rapido" ] || run sh ./gradlew --console=plain -q :app:test -Ptarget=linux-x64
run sh ./gradlew --console=plain -q :app:stage
run bash packaging/pack.sh
ls -lh dist
