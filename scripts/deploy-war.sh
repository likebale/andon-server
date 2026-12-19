#!/usr/bin/env bash
# 새 war 로 교체 (업데이트). 기존 war 는 CATALINA_BASE/backup 에 남긴다.
#
#  A안 (안돈 전용 인스턴스): sudo ./scripts/deploy-war.sh --war andon-20261217.war
#        → instance2/webapps/ROOT.war 교체 후 andon-tomcat 재시작 (MMS-DP 영향 없음)
#  B안 (MMS-DP 와 같은 Tomcat): sudo ./scripts/deploy-war.sh --war andon.war --base /opt/tomcat10/instance1 \
#        --context andon --service "" 
#        → Tomcat 재시작 없이 webapps/andon.war 만 교체 (Host autoDeploy="true" 일 때 자동 재배포).
#          autoDeploy="false" 면 Tomcat 을 재시작해야 하고 그동안 MMS-DP 도 멈춘다.
#
#  되돌리기: sudo ./scripts/deploy-war.sh --war <backup 폴더의 이전 war>
set -euo pipefail
BASE_DIR=/opt/tomcat10/instance2
CONTEXT=ROOT
SERVICE=andon-tomcat
RUN_USER=tomcat
WAR=""
while [ $# -gt 0 ]; do
  case "$1" in
    --base) BASE_DIR=$2; shift 2;;
    --context) CONTEXT=$2; shift 2;;
    --service) SERVICE=$2; shift 2;;
    --user) RUN_USER=$2; shift 2;;
    --war) WAR=$2; shift 2;;
    *) echo "알 수 없는 옵션: $1"; exit 1;;
  esac
done
[ "$(id -u)" = 0 ] || { echo "root 로 실행하세요"; exit 1; }
[ -f "$WAR" ] || { echo "war 파일이 없습니다: $WAR"; exit 1; }
mkdir -p "$BASE_DIR/backup"
TS=$(date +%Y%m%d%H%M%S)
[ -f "$BASE_DIR/webapps/$CONTEXT.war" ] && cp -p "$BASE_DIR/webapps/$CONTEXT.war" "$BASE_DIR/backup/$CONTEXT.war.$TS" \
  && echo "[andon] 이전 war 보관: $BASE_DIR/backup/$CONTEXT.war.$TS"
if [ -n "$SERVICE" ]; then
  systemctl stop "$SERVICE"
  rm -rf "${BASE_DIR:?}/webapps/$CONTEXT" "${BASE_DIR:?}/work/Catalina/localhost/$CONTEXT"
  install -o "$RUN_USER" -m 0644 "$WAR" "$BASE_DIR/webapps/$CONTEXT.war"
  systemctl start "$SERVICE"
else
  # 실행 중인 Tomcat 에 바로 교체 (임시 이름으로 복사한 뒤 mv 해서 반쯤 복사된 war 를 읽지 않게)
  install -o "$RUN_USER" -m 0644 "$WAR" "$BASE_DIR/webapps/.$CONTEXT.war.tmp"
  mv -f "$BASE_DIR/webapps/.$CONTEXT.war.tmp" "$BASE_DIR/webapps/$CONTEXT.war"
fi
echo "[andon] 교체 완료. 1분쯤 뒤 /health 를 확인하세요"
# 오래된 백업 정리 (최근 10개만)
ls -1t "$BASE_DIR/backup/$CONTEXT.war."* 2>/dev/null | tail -n +11 | xargs -r rm -f
