#!/usr/bin/env bash
# 개발 PC(인터넷 가능, JDK 17+, Maven 3.9+)에서 war 빌드 → dist/andon-YYYYMMDD.war
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -B clean package "$@"
mkdir -p dist
OUT=dist/andon-$(date +%Y%m%d).war
cp target/andon.war "$OUT"
sha256sum "$OUT" > "$OUT.sha256"
echo "빌드 완료: $OUT"
