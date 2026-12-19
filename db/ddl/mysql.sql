-- 안돈 서버 테이블 DDL (MySQL 8.0.16 이상 (utf8mb4))
-- 생성: db/ 테이블정의서와 같은 사양에서 만듦. 작성일 2026-12-17
-- 안돈 서버가 실제로 읽는 테이블은 andon_line_target 하나 (라인별 고정 목표). 나머지는 기준정보 관리용 (현재 소스는 andon.yml 사용)
-- 대상 스키마를 먼저 선택하세요: USE <스키마>;

-- 1. andon_site : 공장 - 공장(사이트) 기준정보. 공장마다 InfluxDB 가 따로 있다.
CREATE TABLE andon_site (
    site_code               VARCHAR(10) NOT NULL COMMENT '공장코드 - GS=군산, IS=익산',
    site_name               VARCHAR(50) NOT NULL COMMENT '공장명 - 화면, 상태 화면에 보이는 이름',
    influx_version          VARCHAR(5) NULL COMMENT 'InfluxDB 버전 - v1 | v2 (참고용)',
    influx_url              VARCHAR(200) NULL COMMENT 'InfluxDB 주소 - 예: http://10.10.0.10:8086 (참고용, 토큰·비밀번호는 DB에 두지 않음)',
    sort_no                 INT DEFAULT 0 NOT NULL COMMENT '정렬순서 - 화면 정렬',
    use_yn                  CHAR(1) DEFAULT 'Y' NOT NULL COMMENT '사용여부 - Y | N',
    remark                  VARCHAR(200) NULL COMMENT '비고',
    created_at              DATETIME DEFAULT CURRENT_TIMESTAMP NOT NULL COMMENT '생성일시 - 행을 만든 시각',
    created_by              VARCHAR(30) NULL COMMENT '생성자 - 등록한 사용자 ID',
    updated_at              DATETIME NULL COMMENT '수정일시 - 마지막 수정 시각',
    updated_by              VARCHAR(30) NULL COMMENT '수정자 - 마지막 수정 사용자 ID',
    CONSTRAINT pk_andon_site PRIMARY KEY (site_code),
    CONSTRAINT ck_andon_site_use CHECK (use_yn IN ('Y','N'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='공장';

-- 2. andon_line : 라인 - 생산라인 기준정보. 라인 하나 = 안돈 TV 하나.
CREATE TABLE andon_line (
    line_code               VARCHAR(20) NOT NULL COMMENT '라인코드 - GS-01~GS-04, IS-01~IS-07. TV 주소 /line/{line_code}',
    site_code               VARCHAR(10) NOT NULL COMMENT '공장코드 - 소속 공장',
    line_name               VARCHAR(50) NOT NULL COMMENT '라인명 - 화면 상단 제목',
    equipment_name          VARCHAR(100) NULL COMMENT '설비명 - 화면에 같이 보일 설비 이름',
    influx_tag              VARCHAR(50) NULL COMMENT 'InfluxDB 태그값 - InfluxDB line 태그 값. 비우면 line_code',
    red_after_empty_slots   INT DEFAULT 1 NOT NULL COMMENT '빨강 기준 빈 칸 수 - 최소값. 서버는 이 값과 올림(OCT/15초) 중 큰 값을 씀 (OCT 20.3초 → 2칸)',
    sort_no                 INT DEFAULT 0 NOT NULL COMMENT '정렬순서',
    use_yn                  CHAR(1) DEFAULT 'Y' NOT NULL COMMENT '사용여부 - Y | N',
    remark                  VARCHAR(200) NULL COMMENT '비고',
    created_at              DATETIME DEFAULT CURRENT_TIMESTAMP NOT NULL COMMENT '생성일시 - 행을 만든 시각',
    created_by              VARCHAR(30) NULL COMMENT '생성자 - 등록한 사용자 ID',
    updated_at              DATETIME NULL COMMENT '수정일시 - 마지막 수정 시각',
    updated_by              VARCHAR(30) NULL COMMENT '수정자 - 마지막 수정 사용자 ID',
    CONSTRAINT pk_andon_line PRIMARY KEY (line_code),
    CONSTRAINT fk_andon_line_site FOREIGN KEY (site_code) REFERENCES andon_site (site_code),
    CONSTRAINT ck_andon_line_use CHECK (use_yn IN ('Y','N')),
    CONSTRAINT ck_andon_line_red CHECK (red_after_empty_slots >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='라인';
CREATE INDEX ix_andon_line_site ON andon_line (site_code, sort_no);

-- 3. andon_line_target : 라인 Target - 라인별 고정 목표. 날짜, 교대와 상관없이 같은 값을 쓰고, 바뀌면 이 행을 UPDATE 한다.
CREATE TABLE andon_line_target (
    line_code               VARCHAR(20) NOT NULL COMMENT '라인코드 - 결과 컬럼 line_id 로 돌려줌',
    hourly_target           INT NOT NULL COMMENT '시간당 목표 - Qty per Time (개/h). 시간대별 막대, 시간별 행의 목표',
    shift_target            INT NOT NULL COMMENT '교대 목표 - Qty per Shift (개/8h). 교대 카드 목표. 진행 중인 교대는 경과 비율만큼 (4시간 지나면 절반)',
    oct_sec                 DECIMAL(6,1) NULL COMMENT 'OCT(초) - 설비 사이클 타임. 화면 하단 표시, 빨강 기준 칸 수 계산 (올림(OCT/15))',
    oee_pct                 DECIMAL(5,1) NULL COMMENT 'OEE(%) - 목표 OEE, % 값 그대로 (70.1). 100 초과 가능 (Final 106.4)',
    use_yn                  CHAR(1) DEFAULT 'Y' NOT NULL COMMENT '사용여부 - N 이면 서버가 andon.yml 기본값 사용',
    remark                  VARCHAR(200) NULL COMMENT '비고 - 변경 사유 등',
    created_at              DATETIME DEFAULT CURRENT_TIMESTAMP NOT NULL COMMENT '생성일시 - 행을 만든 시각',
    created_by              VARCHAR(30) NULL COMMENT '생성자 - 등록한 사용자 ID',
    updated_at              DATETIME NULL COMMENT '수정일시 - 마지막 수정 시각',
    updated_by              VARCHAR(30) NULL COMMENT '수정자 - 마지막 수정 사용자 ID',
    CONSTRAINT pk_andon_line_target PRIMARY KEY (line_code),
    CONSTRAINT fk_andon_line_target_line FOREIGN KEY (line_code) REFERENCES andon_line (line_code),
    CONSTRAINT ck_line_target_val CHECK (hourly_target >= 0 AND shift_target >= 0),
    CONSTRAINT ck_line_target_oct CHECK (oct_sec IS NULL OR oct_sec > 0),
    CONSTRAINT ck_line_target_oee CHECK (oee_pct IS NULL OR oee_pct >= 0),
    CONSTRAINT ck_line_target_use CHECK (use_yn IN ('Y','N'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='라인 Target';

-- 4. andon_shift : 교대 - 공장별 교대 기준. 교대 길이는 8시간, 3교대.
CREATE TABLE andon_shift (
    site_code               VARCHAR(10) NOT NULL COMMENT '공장코드',
    shift_no                INT NOT NULL COMMENT '교대번호 - 1, 2, 3',
    shift_name              VARCHAR(20) NOT NULL COMMENT '교대명 - 1교대, 2교대, 3교대',
    start_time              CHAR(5) NOT NULL COMMENT '시작시각 - ''HH:MM'' (예: 07:00, 15:00, 23:00)',
    shift_hours             INT DEFAULT 8 NOT NULL COMMENT '교대시간(h)',
    use_yn                  CHAR(1) DEFAULT 'Y' NOT NULL COMMENT '사용여부 - Y | N',
    created_at              DATETIME DEFAULT CURRENT_TIMESTAMP NOT NULL COMMENT '생성일시 - 행을 만든 시각',
    created_by              VARCHAR(30) NULL COMMENT '생성자 - 등록한 사용자 ID',
    updated_at              DATETIME NULL COMMENT '수정일시 - 마지막 수정 시각',
    updated_by              VARCHAR(30) NULL COMMENT '수정자 - 마지막 수정 사용자 ID',
    CONSTRAINT pk_andon_shift PRIMARY KEY (site_code, shift_no),
    CONSTRAINT fk_andon_shift_site FOREIGN KEY (site_code) REFERENCES andon_site (site_code),
    CONSTRAINT ck_andon_shift_no CHECK (shift_no BETWEEN 1 AND 9),
    CONSTRAINT ck_andon_shift_use CHECK (use_yn IN ('Y','N')),
    CONSTRAINT ck_andon_shift_hrs CHECK (shift_hours BETWEEN 1 AND 24)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='교대';

-- 5. andon_tv : TV 단말 - 현장 TV(키오스크 PC) 관리. 상태 화면에 보이는 term 값과 맞춘다.
CREATE TABLE andon_tv (
    term_id                 VARCHAR(30) NOT NULL COMMENT '단말ID - TV 주소의 ?term= 값 (예: TV-GS-01)',
    line_code               VARCHAR(20) NOT NULL COMMENT '라인코드 - 이 TV 가 보여주는 라인',
    ip_addr                 VARCHAR(45) NULL COMMENT 'IP 주소 - /admin 의 연결 IP 와 대조',
    location_desc           VARCHAR(100) NULL COMMENT '설치 위치',
    device_model            VARCHAR(100) NULL COMMENT '장비 모델 - TV, 미니PC 모델',
    use_yn                  CHAR(1) DEFAULT 'Y' NOT NULL COMMENT '사용여부 - Y | N',
    remark                  VARCHAR(200) NULL COMMENT '비고',
    created_at              DATETIME DEFAULT CURRENT_TIMESTAMP NOT NULL COMMENT '생성일시 - 행을 만든 시각',
    created_by              VARCHAR(30) NULL COMMENT '생성자 - 등록한 사용자 ID',
    updated_at              DATETIME NULL COMMENT '수정일시 - 마지막 수정 시각',
    updated_by              VARCHAR(30) NULL COMMENT '수정자 - 마지막 수정 사용자 ID',
    CONSTRAINT pk_andon_tv PRIMARY KEY (term_id),
    CONSTRAINT fk_andon_tv_line FOREIGN KEY (line_code) REFERENCES andon_line (line_code),
    CONSTRAINT ck_andon_tv_use CHECK (use_yn IN ('Y','N'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='TV 단말';
CREATE INDEX ix_andon_tv_line ON andon_tv (line_code);

-- ───────── 기초 데이터 (실제 값으로 바꿔서 사용) ─────────
INSERT INTO andon_site (site_code, site_name, influx_version, influx_url, sort_no, use_yn, created_by) VALUES ('GS', '군산공장', 'v2', 'http://10.10.0.10:8086', 1, 'Y', 'init');
INSERT INTO andon_site (site_code, site_name, influx_version, influx_url, sort_no, use_yn, created_by) VALUES ('IS', '익산공장', 'v2', 'http://10.20.0.10:8086', 2, 'Y', 'init');
INSERT INTO andon_shift (site_code, shift_no, shift_name, start_time, shift_hours, use_yn, created_by) VALUES ('GS', 1, '1교대', '07:00', 8, 'Y', 'init');
INSERT INTO andon_shift (site_code, shift_no, shift_name, start_time, shift_hours, use_yn, created_by) VALUES ('GS', 2, '2교대', '15:00', 8, 'Y', 'init');
INSERT INTO andon_shift (site_code, shift_no, shift_name, start_time, shift_hours, use_yn, created_by) VALUES ('GS', 3, '3교대', '23:00', 8, 'Y', 'init');
INSERT INTO andon_shift (site_code, shift_no, shift_name, start_time, shift_hours, use_yn, created_by) VALUES ('IS', 1, '1교대', '07:00', 8, 'Y', 'init');
INSERT INTO andon_shift (site_code, shift_no, shift_name, start_time, shift_hours, use_yn, created_by) VALUES ('IS', 2, '2교대', '15:00', 8, 'Y', 'init');
INSERT INTO andon_shift (site_code, shift_no, shift_name, start_time, shift_hours, use_yn, created_by) VALUES ('IS', 3, '3교대', '23:00', 8, 'Y', 'init');
-- 군산 4라인은 이름 미정 (임시). 익산 influx_tag 는 아직 모름 (임시로 라인코드)
INSERT INTO andon_line (line_code, site_code, line_name, influx_tag, red_after_empty_slots, sort_no, use_yn, created_by) VALUES ('GS-01', 'GS', '군산 1라인', 'GS-01', 1, 1, 'Y', 'init');
INSERT INTO andon_line (line_code, site_code, line_name, influx_tag, red_after_empty_slots, sort_no, use_yn, created_by) VALUES ('GS-02', 'GS', '군산 2라인', 'GS-02', 1, 2, 'Y', 'init');
INSERT INTO andon_line (line_code, site_code, line_name, influx_tag, red_after_empty_slots, sort_no, use_yn, created_by) VALUES ('GS-03', 'GS', '군산 3라인', 'GS-03', 1, 3, 'Y', 'init');
INSERT INTO andon_line (line_code, site_code, line_name, influx_tag, red_after_empty_slots, sort_no, use_yn, created_by) VALUES ('GS-04', 'GS', '군산 4라인', 'GS-04', 1, 4, 'Y', 'init');
INSERT INTO andon_line (line_code, site_code, line_name, influx_tag, red_after_empty_slots, sort_no, use_yn, created_by) VALUES ('IS-01', 'IS', 'HNP1', 'IS-01', 1, 1, 'Y', 'init');
INSERT INTO andon_line (line_code, site_code, line_name, influx_tag, red_after_empty_slots, sort_no, use_yn, created_by) VALUES ('IS-02', 'IS', 'HNP2', 'IS-02', 1, 2, 'Y', 'init');
INSERT INTO andon_line (line_code, site_code, line_name, influx_tag, red_after_empty_slots, sort_no, use_yn, created_by) VALUES ('IS-03', 'IS', 'BTF', 'IS-03', 1, 3, 'Y', 'init');
INSERT INTO andon_line (line_code, site_code, line_name, influx_tag, red_after_empty_slots, sort_no, use_yn, created_by) VALUES ('IS-04', 'IS', 'Assy1', 'IS-04', 1, 4, 'Y', 'init');
INSERT INTO andon_line (line_code, site_code, line_name, influx_tag, red_after_empty_slots, sort_no, use_yn, created_by) VALUES ('IS-05', 'IS', 'Assy2', 'IS-05', 1, 5, 'Y', 'init');
INSERT INTO andon_line (line_code, site_code, line_name, influx_tag, red_after_empty_slots, sort_no, use_yn, created_by) VALUES ('IS-06', 'IS', 'Final1', 'IS-06', 1, 6, 'Y', 'init');
INSERT INTO andon_line (line_code, site_code, line_name, influx_tag, red_after_empty_slots, sort_no, use_yn, created_by) VALUES ('IS-07', 'IS', 'Final2', 'IS-07', 1, 7, 'Y', 'init');
INSERT INTO andon_tv (term_id, line_code, use_yn, created_by) VALUES ('TV-GS-01', 'GS-01', 'Y', 'init');
INSERT INTO andon_tv (term_id, line_code, use_yn, created_by) VALUES ('TV-GS-02', 'GS-02', 'Y', 'init');
INSERT INTO andon_tv (term_id, line_code, use_yn, created_by) VALUES ('TV-GS-03', 'GS-03', 'Y', 'init');
INSERT INTO andon_tv (term_id, line_code, use_yn, created_by) VALUES ('TV-GS-04', 'GS-04', 'Y', 'init');
INSERT INTO andon_tv (term_id, line_code, use_yn, created_by) VALUES ('TV-IS-01', 'IS-01', 'Y', 'init');
INSERT INTO andon_tv (term_id, line_code, use_yn, created_by) VALUES ('TV-IS-02', 'IS-02', 'Y', 'init');
INSERT INTO andon_tv (term_id, line_code, use_yn, created_by) VALUES ('TV-IS-03', 'IS-03', 'Y', 'init');
INSERT INTO andon_tv (term_id, line_code, use_yn, created_by) VALUES ('TV-IS-04', 'IS-04', 'Y', 'init');
INSERT INTO andon_tv (term_id, line_code, use_yn, created_by) VALUES ('TV-IS-05', 'IS-05', 'Y', 'init');
INSERT INTO andon_tv (term_id, line_code, use_yn, created_by) VALUES ('TV-IS-06', 'IS-06', 'Y', 'init');
INSERT INTO andon_tv (term_id, line_code, use_yn, created_by) VALUES ('TV-IS-07', 'IS-07', 'Y', 'init');
-- andon_line_target: 익산 7라인 (전달받은 표, 2026-12-17). 군산은 값을 받으면 같은 형식으로 INSERT
INSERT INTO andon_line_target (line_code, hourly_target, shift_target, oct_sec, oee_pct, use_yn, created_by) VALUES ('IS-01', 370, 2970, 6.8, 70.1, 'Y', 'init');
INSERT INTO andon_line_target (line_code, hourly_target, shift_target, oct_sec, oee_pct, use_yn, created_by) VALUES ('IS-02', 365, 2920, 7.0, 71.0, 'Y', 'init');
INSERT INTO andon_line_target (line_code, hourly_target, shift_target, oct_sec, oee_pct, use_yn, created_by) VALUES ('IS-03', 950, 7640, 2.5, 66.3, 'Y', 'init');
INSERT INTO andon_line_target (line_code, hourly_target, shift_target, oct_sec, oee_pct, use_yn, created_by) VALUES ('IS-04', 165, 1350, 15.2, 71.3, 'Y', 'init');
INSERT INTO andon_line_target (line_code, hourly_target, shift_target, oct_sec, oee_pct, use_yn, created_by) VALUES ('IS-05', 165, 1360, 15.0, 70.8, 'Y', 'init');
INSERT INTO andon_line_target (line_code, hourly_target, shift_target, oct_sec, oee_pct, use_yn, created_by) VALUES ('IS-06', 185, 1510, 20.3, 106.4, 'Y', 'init');
INSERT INTO andon_line_target (line_code, hourly_target, shift_target, oct_sec, oee_pct, use_yn, created_by) VALUES ('IS-07', 185, 1530, 20.0, 106.3, 'Y', 'init');
-- 값이 바뀌면 UPDATE (예: HNP1 시간당 380, 교대 3040 으로)
-- UPDATE andon_line_target SET hourly_target = 380, shift_target = 3040, updated_at = CURRENT_TIMESTAMP, updated_by = '<사용자>' WHERE line_code = 'IS-01';

-- ───────── 안돈 서버용 읽기 전용 계정 (예시, DBA 와 협의) ─────────
-- CREATE USER 'andon_ro'@'<안돈서버IP>' IDENTIFIED BY '<비밀번호>';
-- GRANT SELECT ON <스키마>.andon_line_target TO 'andon_ro'@'<안돈서버IP>';

-- ───────── 안돈 서버 조회 쿼리 (andon.yml 의 andon.target.query 와 같음) ─────────
-- SELECT line_code AS line_id, hourly_target, shift_target, oct_sec, oee_pct FROM andon_line_target WHERE use_yn = 'Y'
