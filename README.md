# 안돈 서버 (Java / Spring Boot 3.5 / Tomcat 10.1)

Python 안돈 서버(`andon-server`)와 같은 기능을 Java 로 다시 만든 것입니다.
서버 한 대가 군산 4라인 + 익산 7라인(11대 TV)을 맡고, 화면은 시안 D(교대 카드 3개 + 15초 격자, 시간대별 막대 없음)입니다.

| 항목 | 버전 |
|---|---|
| Spring Boot | 3.5.16 (Spring Framework 6.2.19) |
| Java | 17 (운영 /opt/jdk17) |
| Tomcat | 10.1.x (운영 10.1.63, Servlet 6.0) 에 war 배포 |
| 앞단 | Apache httpd 443 → Tomcat (SSE 는 flushpackets=on) |

참고: Spring Boot 3.5 의 무료 지원은 2026-06 에 끝났습니다. 4.x 는 Tomcat 11 이 필요해서 지금 운영 Tomcat 10.1 에는 3.5 가 맞습니다.

## 하는 일

- 15초마다 두 공장 InfluxDB 에서 라인별 생산 카운트를 동시에 읽음 (공장별 시간 제한 8초)
- 공장 조회가 45초 넘게 실패하면 그 공장 라인 TV 에만 "○○공장 생산 데이터 통신 끊김". 복구되면 끊긴 구간을 다시 읽어 채움
- Target(라인별 시간당·교대 목표, OCT, OEE)은 RDB 한 곳에서 5분마다, 그리고 교대가 바뀔 때 읽어 H2 파일 DB 에 캐시. RDB 가 끊겨도 마지막 값으로 동작
- 라인별 화면 데이터를 만들어 SSE 로 TV 에 푸시. TV 는 끊기면 5초 뒤 스스로 다시 붙음

## 주소 (war 의 context 기준)

| 주소 | 내용 |
|---|---|
| `/line/{라인ID}?term=TV이름` | 라인 TV 화면 (GS-01~GS-04, IS-01~IS-07 = HNP1, HNP2, BTF, Assy1, Assy2, Final1, Final2) |
| `/admin` | 상태 화면 (공장 회선, 라인별 실적, 연결된 TV) |
| `/api/lines/{라인ID}/stream` | SSE 스트림 |
| `/api/lines/{라인ID}/snapshot` | 현재 화면 데이터 1회 |
| `/api/lines`, `/api/status` | 라인 목록, 상태 JSON |
| `/health` | 헬스체크 (15초 수집이 돌고 있으면 200) |

A안(별도 인스턴스, ROOT 배포)이면 `https://안돈도메인/line/GS-01`, B안(MMS-DP Tomcat 에 andon.war)이면 `https://mms-dp.domain-sample.net/andon/line/GS-01` 입니다.
화면 HTML 은 자기 주소에서 앞부분을 구해 쓰므로 어느 쪽이든 그대로 동작합니다.

## 소스 구조

```
src/main/java/com/hsl/andon/
  AndonApplication.java        진입점 (war: SpringBootServletInitializer), 외부 설정 파일 위치 결정
  config/AndonProperties.java  설정 (andon.*) 과 검사
  config/AndonConfig.java      서비스 객체 조립, 기동 후 수집 시작, 종료 시 스레드/DB 정리
  shift/Shift, Shifts          교대 계산 (작업일자 = 교대 시작 날짜)
  grid/SnapshotBuilder         화면 데이터 계산 (교대 카드, 15초 격자). 순수 함수
  collector/CountCollector     15초 수집 루프, 공장별 상태, 끊긴 구간 채우기, /api/status
  collector/InfluxV1Source     InfluxDB 1.x (InfluxQL)
  collector/InfluxV2Source     InfluxDB 2.x (Flux, CSV)
  collector/MockCountSource    DB 없이 시연용 가짜 데이터
  collector/CountMath          칸 배열 변환 (increment 합산 / counter 차분)
  target/TargetService         RDB → H2 캐시 동기화, 목표 조회 (exact → previous → default)
  sse/SseHub                   라인별 TV 연결(SseEmitter) 관리와 전송
  web/PageController           /line/{id}, /admin
  web/ApiController            /api/*, /health
src/main/resources/
  application.yml              기본 설정 (mock 데이터로 바로 뜸)
  static/line.html, admin.html 화면 (Python 버전과 같은 화면)
db/                            테이블정의서(xlsx), DB별 DDL (andon_line_target 등)
deploy/andon.yml               운영 설정 예시 (war 밖에 둠)
deploy/apache/                 Apache 설정 예시 (A안 전용 도메인, B안 /andon 경로)
scripts/                       빌드, 설치, 교체, 오프라인 묶음 스크립트
```

Python 버전과 대응: `config.py`→AndonProperties, `shift.py`→Shifts, `grid.py`→SnapshotBuilder, `engine.py`→CountCollector+SseHub,
`sources/counts.py`→collector/*, `sources/targets.py`→target/*, `main.py`→web/*. 화면 JSON 키는 Python 과 같습니다.

## 설정

war 안 `application.yml` 이 기본값이고, war 밖 `andon.yml` 이 덮어씁니다. 찾는 순서:

1. JVM 옵션 `-Dandon.config=/경로/andon.yml`
2. 환경변수 `ANDON_CONFIG`
3. `${catalina.base}/conf/andon/andon.yml` (Tomcat 인스턴스별)
4. `./config/andon.yml`

`spring.config.*` 같은 JVM 전체 속성은 쓰지 않으므로 B안처럼 같은 Tomcat 에 다른 Spring 앱이 있어도 설정이 섞이지 않습니다.
InfluxDB 토큰, RDB 비밀번호는 이 파일에만 적고 권한을 640 으로 둡니다.

주요 항목:

- `andon.sites[].influx.mode`: `mock` | `v1` | `v2`, `url`, 계정, `measurement` / `field` / `line-tag`, `count-mode` (`increment` | `counter`)
- `andon.target.mode`: `mock` | `sql`, `url` (JDBC URL), `username`, `password`, `query` (바인드 없음, 결과 컬럼 `line_id`, `hourly_target`, 선택 `shift_target`, `oct_sec`, `oee_pct`). Target 은 라인별 고정값(andon_line_target)이며 바뀌면 UPDATE, 다음 동기화(기본 5분)에 반영
- 라인별 기본값: `hourly-target-default`, `shift-target-default`, `oct-sec`, `oee-pct` (DB 에 없을 때 사용). OCT 가 15초보다 길면 빨강 기준이 ceil(OCT/15)칸으로 늘어남
- JDBC 드라이버: Target RDB 는 MySQL 8.x. war 에 mysql-connector-j 만 넣음 (URL: jdbc:mysql://<호스트>:3306/<스키마>?serverTimezone=UTC&characterEncoding=UTF-8)
- 라인: `id`, `name`, `influx-tag`, `hourly-target-default`, `red-after-empty-slots` (사이클 타임이 15초보다 긴 라인)

## 빌드와 시험

```bash
mvn clean package          # 시험 13개 실행 후 target/andon.war
java -jar target/andon.war # 개발 PC 에서 바로 실행 (내장 Tomcat, http://localhost:8080/admin)
```

설치는 [INSTALL.md](INSTALL.md) 를 보세요.

## 확인한 것 (2026-12-17)

- 단위 시험 13개 통과 (라인 고정 Target, sql 모드, OCT 빨강 기준 포함) (교대, 격자 색, 교대 카드 숫자, counter 차분, mock, InfluxDB v1 질의·응답, v2 CSV, 한 공장 끊김/복구, 내장 Tomcat 으로 화면·API·SSE·한글)
- Rocky Linux 8.10 + Temurin JDK 17 + Tomcat 10.1.63 에서
  - A안: `install-instance.sh` 로 instance2(3031/8006) 생성, 외부 andon.yml 적용, 기존 instance1(3030/8005) 영향 없음
  - B안: 가짜 MMS-DP 가 도는 instance1 에 andon.war 를 재시작 없이 배포, `/andon/...` 동작, MMS-DP 응답 유지
  - Apache httpd 2.4 (컨테이너) 를 앞에 두고 https 로 A안/B안 화면, 리다이렉트, SSE 실시간 전달 확인
- 실제 InfluxDB, RDB, RHEL 8 의 SELinux 와 systemd 는 시험하지 못함 (mock 과 가짜 InfluxDB 응답으로만 확인)

## 아직 정해지지 않은 것 (설정으로 빼 둠)

- 배치: A안(별도 인스턴스, 권장) / B안(MMS-DP Tomcat 에 context 추가)
- 안돈 접속 주소(도메인 또는 경로), TV 단말의 사내 인증서 신뢰
- 교대 시각, InfluxDB 버전과 데이터 모양, Target 테이블과 단위, 실제 RDB 종류
