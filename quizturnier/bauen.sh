#!/bin/bash
# Baut quizturnier.jar (Programm und Webseiten in einer Datei). Braucht nur ein JDK ab 17.
set -e
cd "$(dirname "$0")"
rm -rf build && mkdir -p build/k
javac --release 17 -encoding UTF-8 -d build/k src/quiz/*.java
cp -r web build/k/web
jar --create --file build/quizturnier.jar --main-class quiz.Main -C build/k .
echo "fertig: build/quizturnier.jar"
