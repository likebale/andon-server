#!/usr/bin/env bash
# 인터넷 PC 에서 실행. 폐쇄망으로 가져갈 묶음 두 개를 만든다.
#
#  1) dist/andon-server-java-install-YYYYMMDD.tar.gz  (설치용, 약 35MB)
#     war + 설치 스크립트 + Apache 설정 예시 + 설정 예시 + 문서
#  2) dist/andon-server-java-buildkit-YYYYMMDD.tar.gz (폐쇄망 안에서 소스 수정 후 다시 빌드할 때만 필요)
#     소스 + Maven 3.9 + 빌드에 필요한 라이브러리 전체(.m2repo)
#     폐쇄망에서:  tar xzf ...buildkit...tar.gz && cd andon-server-java && ./scripts/build-offline.sh
#
# 필요: JDK 17+, curl. Maven 은 없으면 이 스크립트가 내려받은 것을 쓴다.
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT=$(pwd)
D=$(date +%Y%m%d)
MVN_VER=3.9.11
mkdir -p dist .tools

# Maven 내려받기 (폐쇄망 빌드 키트에도 넣음)
MVN_TGZ=.tools/apache-maven-$MVN_VER-bin.tar.gz
[ -f "$MVN_TGZ" ] || curl -fL -o "$MVN_TGZ" "https://archive.apache.org/dist/maven/maven-3/$MVN_VER/binaries/apache-maven-$MVN_VER-bin.tar.gz"
[ -d .tools/apache-maven-$MVN_VER ] || tar xzf "$MVN_TGZ" -C .tools
MVN="$ROOT/.tools/apache-maven-$MVN_VER/bin/mvn"

# 프로젝트 전용 저장소(.m2repo)에 의존성과 플러그인을 모두 받으면서 빌드, 시험까지 한 번 돌린다
"$MVN" -B -Dmaven.repo.local="$ROOT/.m2repo" clean package

# 1) 설치 묶음
STAGE=$(mktemp -d)
P=$STAGE/andon-server-java-install
mkdir -p "$P"
cp target/andon.war "$P/andon.war"
cp -r scripts deploy db README.md INSTALL.md "$P/"
(cd "$P" && sha256sum andon.war > andon.war.sha256)
tar czf "dist/andon-server-java-install-$D.tar.gz" -C "$STAGE" andon-server-java-install
rm -rf "$STAGE"

# 2) 빌드 키트
STAGE=$(mktemp -d)
P=$STAGE/andon-server-java
mkdir -p "$P/.tools"
cp -r pom.xml src scripts deploy db README.md INSTALL.md .m2repo "$P/"
cp "$MVN_TGZ" "$P/.tools/"
tar czf "dist/andon-server-java-buildkit-$D.tar.gz" -C "$STAGE" andon-server-java
rm -rf "$STAGE"
ls -la dist/
