#!/usr/bin/env bash
# 안돈 서버 설치 - A안: 기존 Tomcat 10 설치본(CATALINA_HOME)을 같이 쓰고 인스턴스(CATALINA_BASE)만 새로 만든다.
#   기존 MMS-DP 인스턴스(3030/8005)는 건드리지 않는다.
#
# 사용 예 (root):
#   sudo ./scripts/install-instance.sh --war ./andon.war
#   sudo ./scripts/install-instance.sh --war ./andon.war --home /opt/tomcat10 --base /opt/tomcat10/instance2 \
#        --port 3031 --shutdown 8006 --java-home /opt/jdk17 --user tomcat --context ROOT
#
# 다시 실행하면 war 만 바꾸고 server.xml, setenv.sh, conf/andon/andon.yml 은 그대로 둔다 (--force-conf 로 다시 씀).
set -euo pipefail
umask 027

HOME_DIR=/opt/tomcat10
BASE_DIR=/opt/tomcat10/instance2
PORT=3031
SHUTDOWN_PORT=8006
BIND=127.0.0.1          # Apache 가 같은 서버에 있으므로 밖에서 직접 못 들어오게
JAVA_HOME_DIR=/opt/jdk17
RUN_USER=tomcat
CONTEXT=ROOT            # ROOT = 주소 맨 앞(/), andon = /andon
SERVICE=andon-tomcat
HEAP=512m
WAR=""
FORCE_CONF=0
NO_SYSTEMD=0
HERE="$(cd "$(dirname "$0")/.." && pwd)"

usage() { sed -n '2,12p' "$0"; exit 1; }
while [ $# -gt 0 ]; do
  case "$1" in
    --home) HOME_DIR=$2; shift 2;;
    --base) BASE_DIR=$2; shift 2;;
    --port) PORT=$2; shift 2;;
    --shutdown) SHUTDOWN_PORT=$2; shift 2;;
    --bind) BIND=$2; shift 2;;
    --java-home) JAVA_HOME_DIR=$2; shift 2;;
    --user) RUN_USER=$2; shift 2;;
    --context) CONTEXT=$2; shift 2;;
    --service) SERVICE=$2; shift 2;;
    --heap) HEAP=$2; shift 2;;
    --war) WAR=$2; shift 2;;
    --force-conf) FORCE_CONF=1; shift;;
    --no-systemd) NO_SYSTEMD=1; shift;;
    -h|--help) usage;;
    *) echo "알 수 없는 옵션: $1"; usage;;
  esac
done

say() { echo "[andon] $*"; }
die() { echo "[andon] 오류: $*" >&2; exit 1; }

[ "$(id -u)" = 0 ] || die "root 로 실행하세요 (sudo)"
[ -n "$WAR" ] || { for f in "$HERE/andon.war" "$HERE"/dist/andon*.war; do [ -f "$f" ] && WAR=$f; done; }
[ -f "$WAR" ] || die "war 파일이 없습니다. --war 로 지정하세요"
[ -x "$HOME_DIR/bin/catalina.sh" ] || die "Tomcat 설치본이 없습니다: $HOME_DIR/bin/catalina.sh"
[ -x "$JAVA_HOME_DIR/bin/java" ] || die "JDK 가 없습니다: $JAVA_HOME_DIR/bin/java"
JV=$("$JAVA_HOME_DIR/bin/java" -version 2>&1 | grep -oE 'version "[0-9]+' | grep -oE '[0-9]+$' || true)
[ "${JV:-0}" -ge 17 ] || die "JDK 17 이상이 필요합니다 (현재: ${JV:-알 수 없음})"
TV=$("$JAVA_HOME_DIR/bin/java" -cp "$HOME_DIR/lib/catalina.jar" org.apache.catalina.util.ServerInfo 2>/dev/null | grep -oE 'Apache Tomcat/[0-9.]+' || true)
say "Tomcat: ${TV:-확인 불가}, JDK: $JV"
case "$TV" in "Apache Tomcat/10.1."*|"") ;; *) say "경고: Tomcat 10.1.x 가 아닙니다. Spring Boot 3.5 는 Tomcat 10.1 용입니다";; esac
[ "$(readlink -f "$BASE_DIR")" != "$(readlink -f "$HOME_DIR")" ] || die "--base 는 --home 과 달라야 합니다"
id "$RUN_USER" >/dev/null 2>&1 || die "실행 계정이 없습니다: $RUN_USER (기존 Tomcat 실행 계정을 지정하세요)"

port_busy() { (command -v ss >/dev/null && ss -ltn | awk '{print $4}' | grep -qE "[:.]$1\$") || return 1; }
FIRST=0; [ -f "$BASE_DIR/conf/server.xml" ] || FIRST=1
if [ $FIRST = 1 ]; then
  for p in "$PORT" "$SHUTDOWN_PORT"; do port_busy "$p" && die "포트 $p 를 이미 쓰고 있습니다 (기존 MMS-DP: 3030/8005)"; done
fi

say "인스턴스 폴더: $BASE_DIR"
mkdir -p "$BASE_DIR"/{bin,conf/andon,logs,temp,webapps,work,data/andon,backup}

# conf: server.xml 을 뺀 나머지는 설치본에서 복사 (이미 있으면 유지)
for f in web.xml context.xml logging.properties catalina.properties catalina.policy jaspic-providers.xml; do
  [ -f "$HOME_DIR/conf/$f" ] && { [ -f "$BASE_DIR/conf/$f" ] && [ $FORCE_CONF = 0 ] || cp -p "$HOME_DIR/conf/$f" "$BASE_DIR/conf/$f"; }
done

if [ ! -f "$BASE_DIR/conf/server.xml" ] || [ $FORCE_CONF = 1 ]; then
  [ -f "$BASE_DIR/conf/server.xml" ] && cp -p "$BASE_DIR/conf/server.xml" "$BASE_DIR/backup/server.xml.$(date +%Y%m%d%H%M%S)"
  say "server.xml 작성 (HTTP $BIND:$PORT, shutdown $SHUTDOWN_PORT)"
  cat > "$BASE_DIR/conf/server.xml" <<XML
<?xml version="1.0" encoding="UTF-8"?>
<!-- 안돈 서버 전용 인스턴스. CATALINA_HOME=$HOME_DIR 공용, CATALINA_BASE=$BASE_DIR -->
<Server port="$SHUTDOWN_PORT" shutdown="SHUTDOWN">
  <Listener className="org.apache.catalina.startup.VersionLoggerListener" />
  <Listener className="org.apache.catalina.core.AprLifecycleListener" />
  <Listener className="org.apache.catalina.core.JreMemoryLeakPreventionListener" />
  <Listener className="org.apache.catalina.mbeans.GlobalResourcesLifecycleListener" />
  <Listener className="org.apache.catalina.core.ThreadLocalLeakPreventionListener" />

  <Service name="Catalina">
    <!-- Apache(443) 가 이 포트로 넘긴다. SSE 연결이 TV 수만큼 계속 열려 있으므로 스레드 여유를 둔다 -->
    <Connector port="$PORT" address="$BIND" protocol="HTTP/1.1"
               connectionTimeout="20000" maxParameterCount="1000"
               maxThreads="200" maxConnections="1000" />

    <Engine name="Catalina" defaultHost="localhost">
      <Host name="localhost" appBase="webapps" unpackWARs="true" autoDeploy="false">
        <Valve className="org.apache.catalina.valves.AccessLogValve" directory="logs"
               prefix="andon_access" suffix=".log" maxDays="30"
               pattern="%{X-Forwarded-For}i %h %l %u %t &quot;%r&quot; %s %b %D" />
      </Host>
    </Engine>
  </Service>
</Server>
XML
fi

if [ ! -f "$BASE_DIR/bin/setenv.sh" ] || [ $FORCE_CONF = 1 ]; then
  say "setenv.sh 작성 (JAVA_HOME=$JAVA_HOME_DIR, heap $HEAP)"
  cat > "$BASE_DIR/bin/setenv.sh" <<SH
# 안돈 인스턴스 전용 환경 (catalina.sh 가 읽음)
JAVA_HOME=$JAVA_HOME_DIR
CATALINA_PID="$BASE_DIR/temp/tomcat.pid"
CATALINA_OPTS="\$CATALINA_OPTS -Xms128m -Xmx$HEAP"
CATALINA_OPTS="\$CATALINA_OPTS -Dandon.config=$BASE_DIR/conf/andon/andon.yml"
CATALINA_OPTS="\$CATALINA_OPTS -Duser.timezone=Asia/Seoul -Dfile.encoding=UTF-8 -Djava.awt.headless=true"
UMASK=0027
SH
fi

if [ ! -f "$BASE_DIR/conf/andon/andon.yml" ]; then
  # deploy/andon.yml(실제 값, git 에 없음)이 있으면 그것을, 없으면 예시를 복사
  SRC="$HERE/deploy/andon.yml"; [ -f "$SRC" ] || SRC="$HERE/deploy/andon.example.yml"
  say "설정 파일 복사: $SRC → $BASE_DIR/conf/andon/andon.yml (InfluxDB, RDB 값을 확인하세요)"
  cp "$SRC" "$BASE_DIR/conf/andon/andon.yml"
fi

# war 배치 (기존 것은 backup 에)
if [ -f "$BASE_DIR/webapps/$CONTEXT.war" ]; then
  cp -p "$BASE_DIR/webapps/$CONTEXT.war" "$BASE_DIR/backup/$CONTEXT.war.$(date +%Y%m%d%H%M%S)"
fi
rm -rf "${BASE_DIR:?}/webapps/$CONTEXT" "${BASE_DIR:?}/work/Catalina"
cp "$WAR" "$BASE_DIR/webapps/$CONTEXT.war"
say "war 배치: $BASE_DIR/webapps/$CONTEXT.war"

chown -R "$RUN_USER": "$BASE_DIR"
chown root:"$(id -gn "$RUN_USER")" "$BASE_DIR/conf/andon/andon.yml"
chmod 640 "$BASE_DIR/conf/andon/andon.yml"     # 비밀번호가 들어가므로 실행 계정만 읽기
chmod 750 "$BASE_DIR/conf/andon"

if [ $NO_SYSTEMD = 1 ]; then
  say "systemd 없이 시작"
  [ -f "$BASE_DIR/temp/tomcat.pid" ] && su -s /bin/bash "$RUN_USER" -c "CATALINA_HOME=$HOME_DIR CATALINA_BASE=$BASE_DIR $HOME_DIR/bin/shutdown.sh 30 -force" >/dev/null 2>&1 || true
  su -s /bin/bash "$RUN_USER" -c "CATALINA_HOME=$HOME_DIR CATALINA_BASE=$BASE_DIR $HOME_DIR/bin/startup.sh"
else
  UNIT=/etc/systemd/system/$SERVICE.service
  say "systemd 서비스: $SERVICE"
  cat > "$UNIT" <<UNIT
[Unit]
Description=Andon server (Tomcat 10 instance $BASE_DIR)
After=network-online.target
Wants=network-online.target

[Service]
Type=forking
User=$RUN_USER
Group=$(id -gn "$RUN_USER")
Environment=JAVA_HOME=$JAVA_HOME_DIR
Environment=CATALINA_HOME=$HOME_DIR
Environment=CATALINA_BASE=$BASE_DIR
Environment=CATALINA_PID=$BASE_DIR/temp/tomcat.pid
PIDFile=$BASE_DIR/temp/tomcat.pid
ExecStart=$HOME_DIR/bin/startup.sh
ExecStop=$HOME_DIR/bin/shutdown.sh 30 -force
SuccessExitStatus=143
Restart=on-failure
RestartSec=10
TimeoutStartSec=120

[Install]
WantedBy=multi-user.target
UNIT
  systemctl daemon-reload
  systemctl enable "$SERVICE" >/dev/null
  systemctl restart "$SERVICE"
fi

URL="http://$BIND:$PORT"; [ "$CONTEXT" = ROOT ] || URL="$URL/$CONTEXT"
say "기동 확인 중: $URL/health"
for i in $(seq 1 60); do
  if curl -fsS --noproxy '*' "$URL/health" >/dev/null 2>&1; then
    say "완료. $(curl -fsS --noproxy '*' "$URL/health")"
    say "상태 화면: $URL/admin  (Apache 설정 후 https://<안돈 주소>/admin)"
    exit 0
  fi
  sleep 2
done
die "2분 안에 /health 가 응답하지 않습니다. $BASE_DIR/logs/catalina.out 과 logs/andon.log 를 보세요"
