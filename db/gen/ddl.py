import sys, os; HERE=os.path.dirname(os.path.abspath(__file__)); DB_DIR=os.path.dirname(HERE); sys.path.insert(0,HERE)
from spec import *
OUT=os.path.join(DB_DIR,'ddl')+'/'
# 대상 DB: MySQL 8.0.16 이상 (CHECK 제약이 실제로 동작하는 버전), utf8mb4
DB = {
 'mysql': dict(title='MySQL 8.0.16 이상 (utf8mb4)', VARCHAR=lambda n:f'VARCHAR({n})', NVARCHAR=lambda n:f'VARCHAR({n})',
   CHAR=lambda n:f'CHAR({n})', INT=lambda n:'INT', DATE=lambda n:'DATE', DECIMAL=lambda n:f'DECIMAL({n[0]},{n[1]})', DATETIME=lambda n:'DATETIME', go=None, nstr="'", now='CURRENT_TIMESTAMP'),
}
def esc(s): return s.replace("'","''")
def typ(d,c): return DB[d][c[2]](c[3])
def stmt(d, s, out):
    out.append(s.rstrip()+';'); 
    if DB[d]['go']: out.append('GO')
def gen(d):
    D=DB[d]; o=[]
    o.append(f"-- 안돈 서버 테이블 DDL ({D['title']})")
    o.append("-- 생성: db/ 테이블정의서와 같은 사양에서 만듦. 작성일 2026-12-17")
    o.append("-- 안돈 서버가 실제로 읽는 테이블은 andon_line_target 하나 (라인별 고정 목표). 나머지는 기준정보 관리용 (현재 소스는 andon.yml 사용)")
    o.append("-- 대상 스키마를 먼저 선택하세요: USE <스키마>;")
    o.append("")
    for t in TABLES:
        o.append(f"-- {t['seq']}. {t['name']} : {t['kname']} - {t['desc']}")
        lines=[]
        for c in t['cols']:
            l=f"    {c[0]:<24}{typ(d,c)}"
            if c[7]: l+=f" DEFAULT {D['now'] if c[7]=='CURRENT_TIMESTAMP' else c[7]}"
            l+=" NOT NULL" if c[6] else " NULL"
            l+=f" COMMENT '{esc(c[1]+(' - '+c[8] if c[8] else ''))}'"
            lines.append(l)
        lines.append(f"    CONSTRAINT pk_{t['name']} PRIMARY KEY ({', '.join(t['pk'])})")
        for i,c in enumerate([c for c in t['cols'] if c[5]]):
            rt,rc=c[5].split('.')
            lines.append(f"    CONSTRAINT fk_{t['name']}_{c[0].replace('_code','')} FOREIGN KEY ({c[0]}) REFERENCES {rt} ({rc})")
        for n,ex in t['checks']: lines.append(f"    CONSTRAINT {n} CHECK ({ex})")
        tail=f") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='{esc(t['kname'])}'"
        stmt(d, f"CREATE TABLE {t['name']} (\n"+",\n".join(lines)+"\n"+tail, o)
        for n,cols in t['idx']: stmt(d, f"CREATE INDEX {n} ON {t['name']} ({', '.join(cols)})", o)
        o.append("")
    # 기초 데이터
    N=D['nstr']
    o.append("-- ───────── 기초 데이터 (실제 값으로 바꿔서 사용) ─────────")
    for s in SITES: stmt(d, f"INSERT INTO andon_site (site_code, site_name, influx_version, influx_url, sort_no, use_yn, created_by) VALUES ('{s[0]}', {N}{s[1]}', '{s[2]}', '{s[3]}', {s[4]}, 'Y', 'init')", o)
    for s in SITES:
        for no,nm,st in SHIFTS: stmt(d, f"INSERT INTO andon_shift (site_code, shift_no, shift_name, start_time, shift_hours, use_yn, created_by) VALUES ('{s[0]}', {no}, {N}{nm}', '{st}', 8, 'Y', 'init')", o)
    o.append("-- 군산 4라인은 이름 미정 (임시). 익산 influx_tag 는 아직 모름 (임시로 라인코드)")
    for lc,sc,nm,so in LINES: stmt(d, f"INSERT INTO andon_line (line_code, site_code, line_name, influx_tag, red_after_empty_slots, sort_no, use_yn, created_by) VALUES ('{lc}', '{sc}', {N}{nm}', '{lc}', 1, {so}, 'Y', 'init')", o)
    for lc,sc,nm,so in LINES: stmt(d, f"INSERT INTO andon_tv (term_id, line_code, use_yn, created_by) VALUES ('TV-{lc}', '{lc}', 'Y', 'init')", o)
    o.append("-- andon_line_target: 익산 7라인 (전달받은 표, 2026-12-17). 군산은 값을 받으면 같은 형식으로 INSERT")
    for lc,h,sh,oct_,oee in TARGETS: stmt(d, f"INSERT INTO andon_line_target (line_code, hourly_target, shift_target, oct_sec, oee_pct, use_yn, created_by) VALUES ('{lc}', {h}, {sh}, {oct_}, {oee}, 'Y', 'init')", o)
    o.append("-- 값이 바뀌면 UPDATE (예: HNP1 시간당 380, 교대 3040 으로)")
    o.append(f"-- UPDATE andon_line_target SET hourly_target = 380, shift_target = 3040, updated_at = {D['now']}, updated_by = '<사용자>' WHERE line_code = 'IS-01';")
    o.append("")
    o.append("-- ───────── 안돈 서버용 읽기 전용 계정 (예시, DBA 와 협의) ─────────")
    o+=["-- CREATE USER 'andon_ro'@'<안돈서버IP>' IDENTIFIED BY '<비밀번호>';",
        "-- GRANT SELECT ON <스키마>.andon_line_target TO 'andon_ro'@'<안돈서버IP>';"]
    o.append("")
    o.append("-- ───────── 안돈 서버 조회 쿼리 (andon.yml 의 andon.target.query 와 같음) ─────────")
    o.append("-- SELECT line_code AS line_id, hourly_target, shift_target, oct_sec, oee_pct FROM andon_line_target WHERE use_yn = 'Y'")
    open(OUT+f'{d}.sql','w',encoding='utf-8').write("\n".join(o)+"\n")
for d in DB: gen(d)
print("ok")
