# Ferramentas para montar o MangaVerse para Windows a partir do Linux.
FROM eclipse-temurin:21.0.13.1_2-jdk
RUN apt-get update -qq && apt-get install -y -qq --no-install-recommends gcc-mingw-w64-x86-64 nsis unzip curl libgl1 libfontconfig1 libx11-6 >/dev/null && rm -rf /var/lib/apt/lists/*
