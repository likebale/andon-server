# 안돈 DB (Target 과 기준정보)

대상 DB: **MySQL 8.0.16 이상** (utf8mb4, InnoDB). CHECK 제약은 8.0.16 부터 실제로 동작합니다.

| 파일 | 내용 |
|---|---|
| `안돈_테이블정의서.xlsx` | 테이블정의서 (표지, 테이블 목록, 테이블 5개, 코드값, 소스 연동, 타입, DDL) |
| `ddl/mysql.sql` | MySQL 8 DDL + 기초 데이터 + 읽기 전용 계정 예시 |
| `gen/` | 위 파일을 만드는 스크립트 (spec.py 를 고치고 `python3 gen/ddl.py && python3 gen/xlsx.py`, openpyxl 필요) |

- 안돈 서버가 읽는 테이블은 `andon_line_target` 하나 (andon.yml `andon.target.query`). 라인별 고정값(시간당, 교대, OCT, OEE)이고 값이 바뀌면 UPDATE 합니다.
- 안돈 서버 설정 (andon.yml `andon.target`):
  - `url`: `jdbc:mysql://<호스트>:3306/<스키마>?serverTimezone=UTC&characterEncoding=UTF-8`
  - SSL 없이 접속해 `Public Key Retrieval is not allowed` 가 나오면 URL 에 `&allowPublicKeyRetrieval=true&useSSL=false` 를 붙입니다.
  - 드라이버는 `mysql-connector-j` (war 에 포함).
- 엑셀 `Target기준값` 시트에 받은 값과 계산식(3600/OCT×OEE 등) 비교가 있습니다. Final2 시간당은 계산 190, 표 185 로 차이가 있어 확인이 필요합니다.
- `andon_site`, `andon_line`, `andon_shift`, `andon_tv` 는 기준정보 관리용. 현재 소스는 같은 정보를 andon.yml 에서 읽는다.
- 2026-12-17 같은 DDL 을 MariaDB 11 에서 실행하고 안돈 서버(sql 모드)로 조회해 확인함. MySQL 8 실서버 연결 시험은 아직 하지 않음.
