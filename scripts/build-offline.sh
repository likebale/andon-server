#!/usr/bin/env bash
# 폐쇄망 안에서 빌드 (빌드 키트를 푼 폴더에서 실행). 인터넷 접속 없이 .m2repo 만 쓴다.
# 필요: JDK 17+ (JAVA_HOME 또는 PATH). 예: JAVA_HOME=/opt/jdk17 ./scripts/build-offline.sh
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT=$(pwd)
TGZ=$(ls .tools/apache-maven-*-bin.tar.gz | head -1)
DIR=.tools/$(basename "$TGZ" -bin.tar.gz)
[ -d "$DIR" ] || tar xzf "$TGZ" -C .tools
"$DIR/bin/mvn" -B -o -Dmaven.repo.local="$ROOT/.m2repo" clean package "$@"
mkdir -p dist
cp target/andon.war "dist/andon-$(date +%Y%m%d).war"
echo "빌드 완료: dist/andon-$(date +%Y%m%d).war"
