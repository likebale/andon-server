# 안돈 테이블 정의 (생성기 공용 사양)
AUDIT = [
    ("created_at", "생성일시", "DATETIME", None, False, False, True, "CURRENT_TIMESTAMP", "행을 만든 시각", ""),
    ("created_by", "생성자", "VARCHAR", 30, False, False, False, None, "등록한 사용자 ID", ""),
    ("updated_at", "수정일시", "DATETIME", None, False, False, False, None, "마지막 수정 시각", ""),
    ("updated_by", "수정자", "VARCHAR", 30, False, False, False, None, "마지막 수정 사용자 ID", ""),
]
# (컬럼, 한글명, 표준타입, 길이, PK, FK(참조), NN, 기본값, 설명, 소스 대응)
TABLES = [
 dict(name="andon_site", kname="공장", seq=1, use="참고 (현재 소스는 andon.yml sites 사용)",
  desc="공장(사이트) 기준정보. 공장마다 InfluxDB 가 따로 있다.",
  cols=[
   ("site_code","공장코드","VARCHAR",10,True,None,True,None,"GS=군산, IS=익산","andon.yml sites[].id"),
   ("site_name","공장명","NVARCHAR",50,False,None,True,None,"화면, 상태 화면에 보이는 이름","sites[].name"),
   ("influx_version","InfluxDB 버전","VARCHAR",5,False,None,False,None,"v1 | v2 (참고용)","sites[].influx.mode"),
   ("influx_url","InfluxDB 주소","VARCHAR",200,False,None,False,None,"예: http://10.10.0.10:8086 (참고용, 토큰·비밀번호는 DB에 두지 않음)","sites[].influx.url"),
   ("sort_no","정렬순서","INT",None,False,None,True,"0","화면 정렬",""),
   ("use_yn","사용여부","CHAR",1,False,None,True,"'Y'","Y | N",""),
   ("remark","비고","NVARCHAR",200,False,None,False,None,"",""),
  ], pk=["site_code"], idx=[], checks=[("ck_andon_site_use","use_yn IN ('Y','N')")]),
 dict(name="andon_line", kname="라인", seq=2, use="참고 (현재 소스는 andon.yml lines 사용)",
  desc="생산라인 기준정보. 라인 하나 = 안돈 TV 하나.",
  cols=[
   ("line_code","라인코드","VARCHAR",20,True,None,True,None,"GS-01~GS-04, IS-01~IS-07. TV 주소 /line/{line_code}","sites[].lines[].id"),
   ("site_code","공장코드","VARCHAR",10,False,"andon_site.site_code",True,None,"소속 공장","라인이 들어 있는 sites[]"),
   ("line_name","라인명","NVARCHAR",50,False,None,True,None,"화면 상단 제목","lines[].name"),
   ("equipment_name","설비명","NVARCHAR",100,False,None,False,None,"화면에 같이 보일 설비 이름","lines[].equipment"),
   ("influx_tag","InfluxDB 태그값","VARCHAR",50,False,None,False,None,"InfluxDB line 태그 값. 비우면 line_code","lines[].influx-tag"),
   ("red_after_empty_slots","빨강 기준 빈 칸 수","INT",None,False,None,True,"1","최소값. 서버는 이 값과 올림(OCT/15초) 중 큰 값을 씀 (OCT 20.3초 → 2칸)","lines[].red-after-empty-slots"),
   ("sort_no","정렬순서","INT",None,False,None,True,"0","",""),
   ("use_yn","사용여부","CHAR",1,False,None,True,"'Y'","Y | N",""),
   ("remark","비고","NVARCHAR",200,False,None,False,None,"",""),
  ], pk=["line_code"], idx=[("ix_andon_line_site",["site_code","sort_no"])],
  checks=[("ck_andon_line_use","use_yn IN ('Y','N')"),("ck_andon_line_red","red_after_empty_slots >= 1")]),
 dict(name="andon_shift", kname="교대", seq=4, use="참고 (현재 소스는 andon.yml shifts 사용)",
  desc="공장별 교대 기준. 교대 길이는 8시간, 3교대.",
  cols=[
   ("site_code","공장코드","VARCHAR",10,True,"andon_site.site_code",True,None,"",""),
   ("shift_no","교대번호","INT",None,True,None,True,None,"1, 2, 3","shifts[] 순서(1부터)"),
   ("shift_name","교대명","NVARCHAR",20,False,None,True,None,"1교대, 2교대, 3교대","shifts[].name"),
   ("start_time","시작시각","CHAR",5,False,None,True,None,"'HH:MM' (예: 07:00, 15:00, 23:00)","shifts[].start"),
   ("shift_hours","교대시간(h)","INT",None,False,None,True,"8","","shift-hours"),
   ("use_yn","사용여부","CHAR",1,False,None,True,"'Y'","Y | N",""),
  ], pk=["site_code","shift_no"], idx=[],
  checks=[("ck_andon_shift_no","shift_no BETWEEN 1 AND 9"),("ck_andon_shift_use","use_yn IN ('Y','N')"),("ck_andon_shift_hrs","shift_hours BETWEEN 1 AND 24")]),
 dict(name="andon_line_target", kname="라인 Target", seq=3, use="사용 (안돈 서버가 5분마다, 교대가 바뀔 때 조회)",
  desc="라인별 고정 목표. 날짜, 교대와 상관없이 같은 값을 쓰고, 바뀌면 이 행을 UPDATE 한다.",
  cols=[
   ("line_code","라인코드","VARCHAR",20,True,"andon_line.line_code",True,None,"결과 컬럼 line_id 로 돌려줌","쿼리 line_code AS line_id"),
   ("hourly_target","시간당 목표","INT",None,False,None,True,None,"Qty per Time (개/h). 시간대별 막대, 시간별 행의 목표","쿼리 결과 hourly_target"),
   ("shift_target","교대 목표","INT",None,False,None,True,None,"Qty per Shift (개/8h). 교대 카드 목표. 진행 중인 교대는 경과 비율만큼 (4시간 지나면 절반)","쿼리 결과 shift_target"),
   ("oct_sec","OCT(초)","DECIMAL",(6,1),False,None,False,None,"설비 사이클 타임. 화면 하단 표시, 빨강 기준 칸 수 계산 (올림(OCT/15))","쿼리 결과 oct_sec"),
   ("oee_pct","OEE(%)","DECIMAL",(5,1),False,None,False,None,"목표 OEE, % 값 그대로 (70.1). 100 초과 가능 (Final 106.4)","쿼리 결과 oee_pct"),
   ("use_yn","사용여부","CHAR",1,False,None,True,"'Y'","N 이면 서버가 andon.yml 기본값 사용","쿼리 WHERE use_yn = 'Y'"),
   ("remark","비고","NVARCHAR",200,False,None,False,None,"변경 사유 등",""),
  ], pk=["line_code"], idx=[],
  checks=[("ck_line_target_val","hourly_target >= 0 AND shift_target >= 0"),("ck_line_target_oct","oct_sec IS NULL OR oct_sec > 0"),("ck_line_target_oee","oee_pct IS NULL OR oee_pct >= 0"),("ck_line_target_use","use_yn IN ('Y','N')")]),
 dict(name="andon_tv", kname="TV 단말", seq=5, use="참고 (관리용, 소스 미사용)",
  desc="현장 TV(키오스크 PC) 관리. 상태 화면에 보이는 term 값과 맞춘다.",
  cols=[
   ("term_id","단말ID","VARCHAR",30,True,None,True,None,"TV 주소의 ?term= 값 (예: TV-GS-01)","/admin 연결된 TV 의 term"),
   ("line_code","라인코드","VARCHAR",20,False,"andon_line.line_code",True,None,"이 TV 가 보여주는 라인",""),
   ("ip_addr","IP 주소","VARCHAR",45,False,None,False,None,"/admin 의 연결 IP 와 대조","/admin 연결된 TV 의 ip"),
   ("location_desc","설치 위치","NVARCHAR",100,False,None,False,None,"",""),
   ("device_model","장비 모델","NVARCHAR",100,False,None,False,None,"TV, 미니PC 모델",""),
   ("use_yn","사용여부","CHAR",1,False,None,True,"'Y'","Y | N",""),
   ("remark","비고","NVARCHAR",200,False,None,False,None,"",""),
  ], pk=["term_id"], idx=[("ix_andon_tv_line",["line_code"])], checks=[("ck_andon_tv_use","use_yn IN ('Y','N')")]),
]
for t in TABLES:
    t["cols"] = t["cols"] + AUDIT

SITES=[("GS","군산공장","v2","http://10.10.0.10:8086",1),("IS","익산공장","v2","http://10.20.0.10:8086",2)]
LINES=[(f"GS-{i:02d}","GS",f"군산 {i}라인",i) for i in range(1,5)]+[(f"IS-{i:02d}","IS",n,i) for i,n in enumerate(["HNP1","HNP2","BTF","Assy1","Assy2","Final1","Final2"],1)]
# 익산 라인 Target (사용자 전달 표, 2026-12-17): 라인, 시간당, 교대, OCT, OEE%
TARGETS=[("IS-01",370,2970,6.8,70.1),("IS-02",365,2920,7.0,71.0),("IS-03",950,7640,2.5,66.3),("IS-04",165,1350,15.2,71.3),
         ("IS-05",165,1360,15.0,70.8),("IS-06",185,1510,20.3,106.4),("IS-07",185,1530,20.0,106.3)]
SHIFTS=[(1,"1교대","07:00"),(2,"2교대","15:00"),(3,"3교대","23:00")]
TABLES.sort(key=lambda t: t["seq"])
