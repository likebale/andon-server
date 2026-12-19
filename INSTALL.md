# 설치 안내 (RHEL 8, 폐쇄망)

전제: 운영 서버에 JDK 17 (`/opt/jdk17`, 압축 설치), Tomcat 10.1.63 설치본 (`/opt/tomcat10`), Apache httpd(443) 가 이미 있고
기존 MMS-DP 가 `instance1` (HTTP 3030, shutdown 8005) 로 돌고 있습니다. 경로가 다르면 스크립트 옵션으로 바꿉니다.

## 1. 인터넷 PC 에서 묶음 만들기

```bash
./scripts/make-offline-kit.sh
```

`dist/` 에 두 파일이 생깁니다.

| 파일 | 용도 |
|---|---|
| `andon-server-java-install-YYYYMMDD.tar.gz` | 설치용. war + 스크립트 + 설정 예시 + 문서 |
| `andon-server-java-buildkit-YYYYMMDD.tar.gz` | 폐쇄망 안에서 소스를 고쳐 다시 빌드할 때만. 소스 + Maven + 라이브러리 전체 |

war 하나만 필요하면 `./scripts/build.sh` → `dist/andon-YYYYMMDD.war`.

## 2-A. A안: 안돈 전용 Tomcat 인스턴스 (권장)

기존 Tomcat 설치본을 같이 쓰고 `instance2` 를 새로 만듭니다. MMS-DP 는 건드리지 않습니다.

```bash
tar xzf andon-server-java-install-YYYYMMDD.tar.gz && cd andon-server-java-install
sudo ./scripts/install-instance.sh --war ./andon.war \
     --home /opt/tomcat10 --base /opt/tomcat10/instance2 \
     --port 3031 --shutdown 8006 --java-home /opt/jdk17 --user tomcat
```

하는 일: instance2 폴더 생성, `server.xml` (127.0.0.1:3031, shutdown 8006), `bin/setenv.sh` (JDK, 메모리 512MB, 설정 파일 위치),
`conf/andon/andon.yml` (예시, 권한 640), `webapps/ROOT.war`, systemd 서비스 `andon-tomcat` 등록·시작, `/health` 확인.

그다음:

1. `/opt/tomcat10/instance2/conf/andon/andon.yml` 에 InfluxDB(공장별), RDB, 교대 시각, 라인 이름/태그를 넣고
   `sudo systemctl restart andon-tomcat`
2. Apache: `deploy/apache/andon-vhost-A.conf` 를 `/etc/httpd/conf.d/andon.conf` 로 복사, 도메인과 인증서 경로 수정
   ```bash
   sudo semanage port -a -t http_port_t -p tcp 3031   # SELinux: Apache → 3031 허용 (이미 3030 을 이렇게 열었다면 같은 방식)
   sudo apachectl configtest && sudo systemctl reload httpd
   ```
3. 브라우저로 `https://<안돈 도메인>/admin` 확인, TV 는 `https://<안돈 도메인>/line/GS-01?term=TV-GS-01`

업데이트: `sudo ./scripts/deploy-war.sh --war andon-YYYYMMDD.war` (이전 war 는 `instance2/backup/` 에 보관, 되돌릴 때 그 파일로 다시 실행)

## 2-B. B안: MMS-DP 와 같은 Tomcat 에 /andon 으로

```bash
sudo mkdir -p /opt/tomcat10/instance1/conf/andon
sudo cp deploy/andon.yml /opt/tomcat10/instance1/conf/andon/andon.yml   # 값 채우기
sudo chown root:tomcat /opt/tomcat10/instance1/conf/andon/andon.yml && sudo chmod 640 /opt/tomcat10/instance1/conf/andon/andon.yml
sudo ./scripts/deploy-war.sh --war ./andon.war --base /opt/tomcat10/instance1 --context andon --service ""
```

- 설정 파일은 `${catalina.base}/conf/andon/andon.yml` 에서 자동으로 찾으므로 setenv.sh 수정은 필요 없습니다.
- Host 가 `autoDeploy="true"` 면 Tomcat 재시작 없이 배포됩니다. `false` 면 Tomcat 재시작이 필요하고 그동안 MMS-DP 도 멈춥니다.
- Apache: `deploy/apache/andon-path-B.conf` 의 줄들을 mms-dp VirtualHost 안, 기존 `ProxyPass /` 보다 위에 넣습니다.
- 안돈 수집 스레드와 TV 11대의 SSE 연결이 MMS-DP 와 같은 JVM 메모리, 스레드를 나눠 씁니다.

## 3. Apache 와 SSE

화면은 SSE(오래 열린 HTTP 연결)로 15초마다 데이터를 받습니다. Apache 에서 꼭 필요한 것:

- 스트림 주소에 `flushpackets=on` (버퍼링하면 화면이 멈춘 것처럼 보임), `timeout=3600`
- 스트림 주소는 압축하지 않음 (`no-gzip`)
- 서버는 30분마다 연결을 한 번 닫고 브라우저가 5초 안에 다시 붙습니다 (`andon.sse-timeout-min`)

## 4. 폐쇄망 안에서 다시 빌드 (필요할 때만)

```bash
tar xzf andon-server-java-buildkit-YYYYMMDD.tar.gz && cd andon-server-java
JAVA_HOME=/opt/jdk17 ./scripts/build-offline.sh       # 인터넷 없이 → dist/andon-YYYYMMDD.war
```

## 5. 로그와 점검

| 파일 | 내용 |
|---|---|
| `<인스턴스>/logs/andon.log` | 안돈 로그 (일별 회전, 30일) |
| `<인스턴스>/logs/catalina.out` | Tomcat 로그 (안돈은 경고 이상만) |
| `<인스턴스>/logs/andon_access.*.log` | 접속 기록 (A안) |
| `<인스턴스>/data/andon/andon-cache.mv.db` | Target 캐시 (지워도 다음 동기화 때 다시 생김) |

- `curl -s http://127.0.0.1:3031/health` → `{"ok":true, ..., "sites_online":{"GS":true,"IS":true}}`
- 공장 회선이 끊기면 andon.log 에 `[IS IS-01] 카운트 조회 실패` 가 한 번 남고, 복구되면 `카운트 조회 복구`
- 방화벽: 서버 → 공장 InfluxDB 8086, 서버 → RDB 포트, TV → Apache 443
