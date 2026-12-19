import sys, os; HERE=os.path.dirname(os.path.abspath(__file__)); DB_DIR=os.path.dirname(HERE); sys.path.insert(0,HERE)
from spec import *
from openpyxl import Workbook
from openpyxl.styles import Font, PatternFill, Alignment, Border, Side
from openpyxl.utils import get_column_letter
F='Arial'
H=PatternFill('solid',fgColor='1F3864'); HF=Font(name=F,bold=True,color='FFFFFF',size=10)
SUB=PatternFill('solid',fgColor='D9E1F2'); PKF=PatternFill('solid',fgColor='FFF2CC'); USEF=PatternFill('solid',fgColor='E2EFDA')
thin=Side(style='thin',color='A6A6A6'); B=Border(left=thin,right=thin,top=thin,bottom=thin)
N=Font(name=F,size=10); BOLD=Font(name=F,size=10,bold=True); TITLE=Font(name=F,size=16,bold=True)
WRAP=Alignment(wrap_text=True,vertical='top'); CEN=Alignment(horizontal='center',vertical='top')
wb=Workbook()
def hdr(ws,row,vals,widths=None):
    for i,v in enumerate(vals,1):
        c=ws.cell(row,i,v); c.fill=H; c.font=HF; c.border=B; c.alignment=Alignment(horizontal='center',vertical='center',wrap_text=True)
    if widths:
        for i,w in enumerate(widths,1): ws.column_dimensions[get_column_letter(i)].width=w
def cell(ws,r,c,v,font=N,fill=None,al=WRAP):
    x=ws.cell(r,c,v); x.font=font; x.border=B; x.alignment=al
    if fill: x.fill=fill
    return x
def std(c):
    t=c[2]
    if isinstance(c[3],tuple): return f"{t}({c[3][0]},{c[3][1]})"
    return f"{t}({c[3]})" if c[3] else t

# 1 표지
ws=wb.active; ws.title='표지'
ws.column_dimensions['A'].width=3; ws.column_dimensions['B'].width=18; ws.column_dimensions['C'].width=90
ws['B2']='안돈 서버 테이블정의서'; ws['B2'].font=TITLE
rows=[('시스템','안돈 서버 (Java, Spring Boot 3.5 / Tomcat 10.1) - 군산 4라인, 익산 7라인 (총 11라인, 2026-12-17 정정)'),
 ('문서 버전','1.1 (라인 고정 Target 구조로 변경)'),('작성일','2026-12-17'),
 ('대상 DB','MySQL 8.0.16 이상 (utf8mb4, InnoDB). DDL: db/ddl/mysql.sql'),
 ('범위','라인 Target(andon_line_target) 과 기준정보(공장, 라인, 교대, TV 단말) 5개 테이블'),
 ('안돈 서버가 읽는 것','andon_line_target 한 테이블만. 5분마다, 그리고 교대가 바뀔 때 읽기 전용 계정으로 조회해 서버 안 캐시(H2)에 저장'),
 ('Target 규칙','라인마다 고정값. 날짜, 1·2·3교대 모두 같은 값을 쓰고, 바뀌면 그 라인 행을 UPDATE (이력은 남기지 않음)'),
 ('화면에 쓰는 곳','교대 카드 = 교대 목표(Qty per Shift), 진행 중인 교대는 경과 비율만큼 / 시간대별 막대·시간별 행 = 시간당 목표(Qty per Time) / OCT·OEE = 화면 하단 표시'),
 ('OCT 와 빨강','빈 15초 칸이 올림(OCT ÷ 15) 칸 이상 이어져야 빨강. OCT 15.2초 Assy1, 20초대 Final 은 2칸(30초)부터 빨강'),
 ('기준정보 테이블','andon_site, andon_line, andon_shift, andon_tv 는 관리·참고용. 현재 소스는 같은 정보를 설정 파일 andon.yml 에서 읽음'),
 ('값이 없을 때','① DB 값 → ② RDB 가 끊기면 마지막으로 받은 값 → ③ 한 번도 못 받은 라인은 andon.yml 의 기본값'),
 ('표 읽는 법','노란 칸 = 기본키(PK). 연두 칸 = 안돈 서버가 실제로 조회하는 테이블. NN = NOT NULL. 표준타입은 DB별 타입 시트 참고'),
 ('미확정','군산 4라인 이름과 Target, 익산 라인의 InfluxDB 태그 값, 교대 시각(07/15/23 가정)')]
for i,(k,v) in enumerate(rows):
    cell(ws,4+i,2,k,BOLD,SUB); cell(ws,4+i,3,v)
ws.sheet_view.showGridLines=False

# 2 테이블 목록
ws=wb.create_sheet('테이블목록')
hdr(ws,1,['No','테이블명','한글명','설명','안돈 서버 사용','PK','컬럼 수','시트'],[5,16,18,52,34,32,9,14])
for i,t in enumerate(TABLES):
    r=2+i; sheet=f"{t['seq']}.{t['name']}"
    fill=USEF if t['name']=='andon_line_target' else None
    for j,v in enumerate([t['seq'],t['name'],t['kname'],t['desc'],t['use'],', '.join(t['pk'])],1): cell(ws,r,j,v,fill=fill)
    cell(ws,r,7,f"=COUNT('{sheet}'!A6:A60)",al=CEN,fill=fill)
    c=cell(ws,r,8,sheet,fill=fill); c.hyperlink=f"#'{sheet}'!A1"; c.font=Font(name=F,size=10,color='0563C1',underline='single')
ws.freeze_panes='A2'

# 2-1 Target 기준값 (전달받은 표 + 계산 확인)
ws=wb.create_sheet('Target기준값')
ws['A1']='익산 라인 Target (전달받은 표, 2026-12-17)'; ws['A1'].font=Font(name=F,size=13,bold=True)
ws['A2']='파란 글씨 = 전달받은 값 (andon_line_target 에 그대로 입력). 회색 칸 = 표의 값이 OCT, OEE 로 어떻게 나왔는지 확인하는 계산'; ws['A2'].font=N
hdr(ws,4,['라인코드','라인','Qty per Time\n(hourly_target)','Qty per Shift\n(shift_target)','OCT 초\n(oct_sec)','OEE %\n(oee_pct)','계산 시간당\n3600÷OCT×OEE\n5단위 내림','계산 교대\n28800÷OCT×OEE\n10단위 반올림','시간당 × 8','빨강 기준\n빈 칸 수','표와 계산'],[10,10,14,14,10,10,15,15,11,11,12])
ws.row_dimensions[4].height=58
BLUE=Font(name=F,size=10,color='0000FF'); GREYF=PatternFill('solid',fgColor='EDEDED')
names={lc:nm for lc,sc,nm,so in LINES}
for i,(lc,h,sh,oct_,oee) in enumerate(TARGETS):
    r=5+i
    cell(ws,r,1,lc); cell(ws,r,2,names[lc])
    for j,v in [(3,h),(4,sh),(5,oct_),(6,oee/100)]:
        c=cell(ws,r,j,v,BLUE,al=Alignment(horizontal='right'))
    ws.cell(r,3).number_format='#,##0'; ws.cell(r,4).number_format='#,##0'; ws.cell(r,5).number_format='0.0'; ws.cell(r,6).number_format='0.0%'
    for j,f,fmt in [(7,f'=FLOOR(3600/E{r}*F{r},5)','#,##0'),(8,f'=ROUND(28800/E{r}*F{r},-1)','#,##0'),(9,f'=C{r}*8','#,##0'),(10,f'=MAX(1,CEILING(E{r}/15,1))','0'),(11,f'=IF(AND(G{r}=C{r},H{r}=D{r}),"일치","차이")','@')]:
        c=cell(ws,r,j,f,fill=GREYF,al=Alignment(horizontal='right')); c.number_format=fmt
n=5+len(TARGETS)
notes=['OEE 는 DB 에 % 숫자 그대로 저장 (70.1). 이 시트에서는 계산을 위해 0.701 로 넣고 % 로 표시',
 '표의 교대 목표는 시간당 × 8 과 조금 다름 (예: HNP1 370 × 8 = 2,960 / 표 2,970). 교대 카드는 교대 목표를, 막대는 시간당 목표를 그대로 씀',
 '빨강 기준 빈 칸 수 = 올림(OCT ÷ 15). 1 이면 15초 칸 하나만 비어도 빨강, 2 면 30초 이상 비어야 빨강',
 'Final2 는 계산 시간당이 190 인데 표는 185 (Final1 과 같은 값). 표 값을 그대로 넣었으니 작성자에게 확인 권장',
 '군산 4라인은 이름과 값을 받으면 같은 형식으로 andon_line_target 에 INSERT']
for k,t_ in enumerate(notes): ws.cell(n+1+k,1,'· '+t_).font=N

# 3 테이블별
for t in TABLES:
    ws=wb.create_sheet(f"{t['seq']}.{t['name']}")
    ws['A1']=f"{t['name']}  ({t['kname']})"; ws['A1'].font=Font(name=F,size=13,bold=True)
    ws['A2']=t['desc']; ws['A2'].font=N
    ws['A3']='안돈 서버 사용: '+t['use']; ws['A3'].font=BOLD
    hdr(ws,5,['No','컬럼명','한글명','표준타입','PK','FK (참조)','NN','기본값','설명','소스 대응 (andon.yml / 쿼리)'],[5,22,16,15,5,22,5,21,48,30])
    for i,c in enumerate(t['cols']):
        r=6+i; pk=c[0] in t['pk']; f=PKF if pk else None
        vals=[i+1,c[0],c[1],std(c),'Y' if pk else '',c[5] or '','Y' if c[6] else '',c[7] or '',c[8],c[9]]
        for j,v in enumerate(vals,1): cell(ws,r,j,v,fill=f,al=CEN if j in (1,5,7) else WRAP)
    r=6+len(t['cols'])+1
    cell(ws,r,1,'제약/인덱스',BOLD,SUB); ws.merge_cells(start_row=r,start_column=1,end_row=r,end_column=3)
    items=[f"PK  pk_{t['name']} ({', '.join(t['pk'])})"]
    items+=[f"FK  {c[0]} → {c[5]}" for c in t['cols'] if c[5]]
    items+=[f"CHECK  {n}: {e}" for n,e in t['checks']]
    items+=[f"INDEX  {n} ({', '.join(cs)})" for n,cs in t['idx']]
    for k,it in enumerate(items):
        cell(ws,r+1+k,2,it); ws.merge_cells(start_row=r+1+k,start_column=2,end_row=r+1+k,end_column=9)
    ws.freeze_panes='A6'

# 4 코드값
ws=wb.create_sheet('코드값')
hdr(ws,1,['구분','컬럼','코드','의미'],[16,26,14,50])
codes=[('공장','site_code','GS','군산공장 (4라인: GS-01 ~ GS-04, 이름 미정)'),('공장','site_code','IS','익산공장 (7라인: IS-01 ~ IS-07)')]
codes+=[('익산 라인','line_code',lc,nm) for lc,sc,nm,so in LINES if sc=='IS']
codes+=[('교대','shift_no','1','1교대 07:00 ~ 15:00 (가정)'),('교대','shift_no','2','2교대 15:00 ~ 23:00 (가정)'),('교대','shift_no','3','3교대 23:00 ~ 다음날 07:00 (가정)'),
 ('사용여부','use_yn','Y / N','사용 / 미사용'),('InfluxDB','influx_version','v1 / v2','InfluxDB 1.x (InfluxQL) / 2.x (Flux)'),
 ('TV 단말','term_id','TV-IS-01 형식','TV 주소 https://<안돈주소>/line/IS-01?term=TV-IS-01 의 term 값')]
for i,row in enumerate(codes):
    for j,v in enumerate(row,1): cell(ws,2+i,j,v)

# 5 소스 연동
ws=wb.create_sheet('소스연동')
ws.column_dimensions['A'].width=26; ws.column_dimensions['B'].width=100
ws['A1']='안돈 서버와 연동 (andon.yml 의 andon.target)'; ws['A1'].font=Font(name=F,size=13,bold=True)
items=[('mode','sql   (mock 이면 DB 를 읽지 않고 andon.yml 의 라인 기본값 사용)'),
 ('url (예)','jdbc:mysql://<호스트>:3306/<스키마>?serverTimezone=UTC&characterEncoding=UTF-8\nSSL 없이 접속해 "Public Key Retrieval is not allowed" 가 나오면 &allowPublicKeyRetrieval=true&useSSL=false 추가'),
 ('JDBC 드라이버','mysql-connector-j (war 에 포함, 버전은 Spring Boot 가 관리)'),
 ('username / password','읽기 전용 계정 (예: andon_ro, andon_line_target SELECT 권한만). 비밀번호는 andon.yml 에만 (권한 640)'),
 ('sync-interval-sec','300 (5분). 교대가 바뀔 때도 바로 다시 읽음. UPDATE 한 값은 최대 5분 뒤 화면에 반영'),
 ('timeout-sec','10. RDB 가 느리거나 끊겨도 화면은 마지막 캐시 값으로 계속 동작'),
 ('query',"SELECT line_code AS line_id, hourly_target, shift_target, oct_sec, oee_pct\n  FROM andon_line_target\n WHERE use_yn = 'Y'"),
 ('결과 컬럼','line_id, hourly_target 은 필수. shift_target 이 없으면 시간당 × 8, oct_sec·oee_pct 는 없으면 표시 안 함. 바인드 변수 없음 (1회 조회로 전체 라인)'),
 ('andon.yml 기본값','lines[] 의 hourly-target-default, shift-target-default, oct-sec, oee-pct. DB 에 행이 없거나 use_yn = N 인 라인에 사용'),
 ('다른 스키마','URL 의 스키마와 테이블 스키마가 다르면 쿼리에 <스키마>.andon_line_target 로 적음'),
 ('값 변경 예',"UPDATE andon_line_target SET hourly_target = 380, shift_target = 3040, updated_at = CURRENT_TIMESTAMP, updated_by = '홍길동'\n WHERE line_code = 'IS-01'"),
 ('시험 결과','2026-12-17 같은 DDL 을 MariaDB 11 에서 실행하고 안돈 서버(sql 모드)로 조회해 확인. MySQL 8 실서버 연결 시험은 아직 안 함')]
for i,(k,v) in enumerate(items):
    cell(ws,3+i,1,k,BOLD,SUB); c=cell(ws,3+i,2,v); ws.row_dimensions[3+i].height=15*(v.count('\n')+1)+4

# 6 DB별 타입
ws=wb.create_sheet('DB별타입')
hdr(ws,1,['표준타입','MySQL 8','비고'],[14,16,46])
mp=[('VARCHAR(n)','VARCHAR(n)','영문, 숫자 코드'),
 ('NVARCHAR(n)','VARCHAR(n)','한글. 테이블 문자셋 utf8mb4'),
 ('CHAR(n)','CHAR(n)',''),('INT','INT',''),
 ('DECIMAL(p,s)','DECIMAL(p,s)','OCT, OEE (소수 1자리)'),
 ('DATETIME','DATETIME','기본값 CURRENT_TIMESTAMP')]
for i,row in enumerate(mp):
    for j,v in enumerate(row,1): cell(ws,2+i,j,v)

# 7 DDL 시트
for d,nm in [('mysql','DDL_MySQL')]:
    ws=wb.create_sheet(nm); ws.column_dimensions['A'].width=160
    for i,l in enumerate(open(os.path.join(DB_DIR,'ddl',d+'.sql'),encoding='utf-8').read().split('\n'),1):
        c=ws.cell(i,1,l); c.font=Font(name='Courier New',size=9)
from openpyxl.worksheet.properties import PageSetupProperties
for w in wb.worksheets:
    w.sheet_properties.pageSetUpPr=PageSetupProperties(fitToPage=True)
    w.page_setup.orientation='landscape'; w.page_setup.paperSize=9
    w.page_setup.fitToWidth=1; w.page_setup.fitToHeight=0
wb.save(os.path.join(DB_DIR,'안돈_테이블정의서.xlsx')); print('saved')
