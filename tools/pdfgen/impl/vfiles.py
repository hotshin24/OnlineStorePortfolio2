# V 파일(db/migration) 안내 PDF (2026-12-20, nif 계정, 사용자 "V 파일 1~26이 무슨 파일인지 작성해서 구현 폴더에 넣어놔.")
# 사용: python3 tools/pdfgen/impl/vfiles.py <출력.html>  → swift tools/pdfgen/util/wkpdf.swift <html> docs/pdf/구현/V파일_안내.pdf landscape 12 12
# 파일 목록·테이블 이름·작업 이름·행 수는 db/migration을 읽어 센다. 파일마다 한 줄 설명(DESC)만 손으로 적었다.
# 새 V 파일이 생기면 DESC에 없어서 멈춘다(설명을 더하고 다시 만든다).
import os, re, sys, html
H = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ROOT = os.path.dirname(os.path.dirname(H))
MIG = os.path.join(ROOT, 'db', 'migration')
sys.path.insert(0, os.path.join(H, 'bat'))
import data as BAT
JOBNM = {j[0]: j[1] for j in BAT.JOBS}
e = html.escape

# 파일 번호 → (무엇, 만드는 방법)
GEN, SEED, CODE, HAND = '생성기 ddl/gen.py', '생성기 ddl/seed.py', '생성기 ddl/codes.py', '손으로 씀'
DESC = {
    1: ('공통코드 테이블 3개를 만든다. 코드 그룹, 코드 값, 코드를 쓰는 컬럼 목록.', GEN),
    2: ('관리자 테이블 8개를 만든다. 관리자 계정, 로그인 세션, 역할, 권한, 담당 범위, 권한 변경 이력.', GEN),
    3: ('배치 테이블 2개를 만든다. 자동 작업 목록과 실행 기록.', GEN),
    4: ('시스템 테이블을 만든다. 상태 이력, 접속 기록, 작업 로그, 데이터 변경 로그, 알림, 인증번호, 영업일 달력, 외부 업체, 통계, 분리 보관 등.', GEN),
    5: ('창고 테이블 2개를 만든다. 창고와 선반(로케이션).', GEN),
    6: ('회원 테이블을 만든다. 회원, 연락처, 배송지 주소록, 로그인 수단, 기기, 동의, 등급, 가입 유입 경로 등.', GEN),
    7: ('상품 테이블을 만든다. 스타일, 컬러, SKU, 가격, 사진, 브랜드·시즌·분류·컬러 마스터, 판매 일 집계 등.', GEN),
    8: ('재고 테이블을 만든다. 현재고, 재고 원장, 확보, 입고 예정, 재고 예외, 대사, 등급 기준.', GEN),
    9: ('주문 테이블을 만든다. 주문, 주문 상세, 회원 주문 상세, 주문 상품, 주문 상품 상세, 상태 이력, 처리 기록. 반품 신청(클레임) 테이블 4개도 여기에 있다.', GEN),
    10: ('결제 테이블을 만든다. 결제, 결제 수단, 처리 정보, 취소, 환불 요청, PG 설정, 웹훅 수신함 등.', GEN),
    11: ('배송 테이블을 만든다. 출고 요청, 출고, 운송장, 운송장 상품, 상태 이력.', GEN),
    12: ('V1~V11을 다 만든 뒤에 도메인 사이 FK를 건다. 앞 파일이 뒤 파일의 테이블을 가리키면 그 테이블이 아직 없어서 여기로 모았다.', GEN),
    13: ('처음부터 있어야 하는 기준 행을 넣는다. 회원 등급, 관리 분류, 창고, 관리자 역할·권한, 자동 작업 목록, 알림 문구, 영업일 달력, 외부 업체 등.', SEED),
    14: ('자동 작업의 공통 실행 장치와 DB가 스스로 도는 작업 6개를 만든다. 개인정보 파기, 보관 기한 정리, 월 파티션 관리 등.', HAND),
    15: ('매일 새벽 통계를 계산하는 작업 2개를 만든다. 일 매출·회원 통계, 상품 판매 일 집계.', HAND),
    16: ('비주문 출고(협찬 등)의 개인정보와 오래된 행을 정리하는 작업 1개를 만든다.', HAND),
    17: ('주문 정리 작업 2개를 만든다. 결제 안 된 주문 30일 뒤 삭제, 주문 개인정보 파기.', HAND),
    18: ('공통코드 값을 넣는다. 시스템·관리자·배치·알림·통계가 쓰는 코드와 정책값.', CODE),
    19: ('공통코드 값을 넣는다. 회원 도메인 코드.', CODE),
    20: ('공통코드 값을 넣는다. 상품 도메인 코드.', CODE),
    21: ('공통코드 값을 넣는다. 주문 도메인 코드와 주문 정책값.', CODE),
    22: ('공통코드 값을 넣는다. 결제 도메인 코드와 결제 정책값.', CODE),
    23: ('공통코드 값을 넣는다. 배송 도메인 코드와 배송 정책값.', CODE),
    24: ('공통코드 값을 넣는다. 재고 도메인 코드와 재고 정책값.', CODE),
    25: ('공통코드 값을 넣는다. 창고 코드.', CODE),
    26: ('나머지 정리 작업을 만든다. 요청 IP 삭제, 웹훅 수신함·확보·실행 기록 정리, 주문 10년 삭제, 재고·회원 보관 정리 등.', HAND),
    27: ('공통코드 값을 넣는다. 고객 반품 신청(클레임)이 쓰는 코드.', CODE),
    28: ('AI 실행 기록 테이블 5개를 만든다. 에이전트 설정 버전, 대화, 실행, 모델 호출, 도구 호출.', GEN),
    29: ('공통코드 값을 넣는다. AI가 쓰는 코드와 정책값.', CODE),
    30: ('기준 행을 더 넣는다. AI 메뉴의 권한과 그 권한을 가진 역할.', SEED),
    31: ('AI 기록을 정리하는 자동 작업 1개와 그 작업 행을 만든다. 질문·답 본문은 30일, 기록은 12개월 뒤에 지운다.', HAND),
    32: ('배송할 수 없는 지역(제주, 울릉)의 우편번호 구간을 넣는다.', HAND),
    33: ('AI 기록 정리 작업을 넓혀 다시 만든다. 30일이 지나면 질문·답과 함께 근거를 비우고 고객과의 연결을 끊는다. 남는 것은 날짜, 비용, 사용량이다.', HAND),
    34: ('월 파티션 관리와 시스템 보관 정리가 한 테이블에서 실패해도 나머지를 계속하게 다시 만든다.', HAND),
    35: ('소셜 연결 폐기 재시도 작업이 1시간마다 돌게 고친다. 전에는 하루에 한 번만 돌았다.', HAND),
    36: ('비주문 출고 정리 작업을 다시 만든다. 송장을 받지 못한 채 7일이 지난 빈 출고의 받는 사람 정보도 비운다.', HAND),
    37: ('저장 용량을 하루에 한 번 적는 자동 작업의 작업 행을 넣는다.', HAND),
    38: ('정리 작업 3개를 다시 만든다. 환불이나 반품처럼 끝나지 않은 일이 있는 주문과, 다시 돌리는 중인 원래 실행 기록은 지우지 않고 남긴다.', HAND),
    39: ('정리 작업 10개를 다시 만든다. 지우는 동안 새 알림이나 주문이 기다리지 않고, 다른 처리가 쓰고 있는 행은 건너뛰어 다음 실행에서 지운다.', HAND),
    40: ('새 시도 코드 전남광주통합특별시(12)를 넣는다. 옛 광주광역시와 전라남도 코드는 그전에 저장한 주소를 위해 남긴다.', HAND),
    41: ('배송되는지 확인하고 있는 섬 지역(옹진군, 신안군)의 우편번호 구간을 넣는다. 이 지역 주문은 확인될 때까지 받지 않는다.', HAND),
}


def read():
    fs = sorted((f for f in os.listdir(MIG) if re.match(r'V\d+__.*\.sql$', f)), key=lambda f: int(f[1:f.index('__')]))
    out = []
    for f in fs:
        n = int(f[1:f.index('__')])
        assert n in DESC, f'DESC에 설명이 없음: {f}'
        s = open(os.path.join(MIG, f), encoding='utf-8').read()
        tables = re.findall(r"^CREATE TABLE (\w+) \(.*?^\) [^\n]*?COMMENT='([^|']*)", s, re.S | re.M)
        tables = [(t, ko.strip()) for t, ko in tables]
        events = re.findall(r"CREATE EVENT (\w+) ON SCHEDULE (.*?) DO CALL (\w+)", s, re.S)
        ev = []
        for name, sch, proc in events:
            m = re.search(r"'(\d\d:\d\d):00'", sch)
            every = re.search(r'EVERY (\d+) (\w+)', sch)
            when = (('매일 ' + m.group(1)) if every and every.group(2) == 'DAY' and every.group(1) == '1' and m else
                    ('매월 1일 ' + m.group(1)) if every and every.group(2) == 'MONTH' and m else sch.split('STARTS')[0].strip())
            code = proc[:-4] if proc.endswith('_RUN') else proc
            ev.append((code, JOBNM.get(code, ''), when))
        procs = len(re.findall(r'^CREATE PROCEDURE', s, re.M))
        seed = {}
        for t in re.findall(r'^INSERT INTO (\w+)', s, re.M):
            seed[t] = seed.get(t, 0) + 1
        codes = re.search(r'그룹 (\d+)개, 값 (\d+)개', s)
        fks = len(re.findall(r'ADD CONSTRAINT FK_', s))
        out.append(dict(n=n, f=f, lines=s.count('\n'), tables=tables, ev=ev, procs=procs, seed=seed, codes=codes, fks=fks))
    assert [x['n'] for x in out] == list(range(1, len(out) + 1)), '번호가 비어 있음'
    return out


def build():
    V = read()
    ntab = sum(len(x['tables']) for x in V)
    nev = sum(len(x['ev']) for x in V)
    rows = []
    for x in V:
        what, how = DESC[x['n']]
        cnt = []
        if x['tables']: cnt.append(f"테이블 {len(x['tables'])}개")
        if x['fks']: cnt.append(f"FK {x['fks']}개")
        if x['seed'] and not x['codes']: cnt.append(f"기준 행 {sum(x['seed'].values()):,}개")
        if x['codes']: cnt.append(f"코드 그룹 {x['codes'].group(1)}개 · 값 {x['codes'].group(2)}개")
        if x['ev']: cnt.append(f"자동 작업 {len(x['ev'])}개")
        rows.append(f"<tr><td class='no'>V{x['n']}</td><td><code>{e(x['f'])}</code></td><td>{e(what)}</td><td>{', '.join(cnt)}</td><td>{e(how)}</td></tr>")
    det = []
    for x in V:
        what, how = DESC[x['n']]
        body = ''
        if x['tables']:
            body += '<table class="in"><tr><th style="width:38%">테이블</th><th>한글 이름</th></tr>' + ''.join(
                f'<tr><td><code>{e(t)}</code></td><td>{e(ko)}</td></tr>' for t, ko in x['tables']) + '</table>'
        if x['seed'] and x['n'] == 13:
            body += '<table class="in"><tr><th style="width:38%">넣는 테이블</th><th>행 수</th></tr>' + ''.join(
                f'<tr><td><code>{e(t)}</code></td><td>{c:,}</td></tr>' for t, c in sorted(x['seed'].items())) + '</table>'
        if x['ev']:
            body += '<table class="in"><tr><th style="width:38%">자동 작업 코드</th><th style="width:34%">이름</th><th>도는 때</th></tr>' + ''.join(
                f'<tr><td><code>{e(c)}</code></td><td>{e(nm)}</td><td>{e(w)}</td></tr>' for c, nm, w in x['ev']) + '</table>'
        if x['n'] == 14:
            body += '<p class="s">이 파일에는 모든 자동 작업이 같이 쓰는 실행 기록 장치(시작·진행·끝을 기록하는 프로시저)와 정책값을 읽는 함수도 들어 있다. 뒤의 V15~V17, V26, V31 작업도 이것을 쓴다.</p>'
        if x['n'] == 12:
            body += f'<p class="s">FK {x["fks"]}개. 1차에 없는 테이블을 가리키는 FK는 만들지 않고 파일 안에 주석으로만 적어 두었다(그 테이블이 생길 때 건다).</p>'
        if x['codes']:
            body += '<p class="s">코드 값은 화면의 선택 목록과 상태 값이 쓰고, 정책값(결제 기한, 보관 기간 등)은 관리자 화면 "공통코드"에서 볼 수 있다.</p>'
        det.append(f'<div class="v"><h3>V{x["n"]} <code>{e(x["f"])}</code> <span class="how">{e(how)} · {x["lines"]:,}줄</span></h3><p>{e(what)}</p>{body}</div>')
    css = '''@page{size:A4 landscape;margin:12mm}body{font-family:AppleGothic,sans-serif;font-size:9.5pt;color:#222;margin:0;line-height:1.55}
h1{font-size:17pt;font-weight:normal;margin:0 0 4px}h2{font-size:12.5pt;font-weight:normal;border-bottom:1px solid #999;margin:18px 0 8px;padding-bottom:3px}
h3{font-size:10.5pt;font-weight:normal;margin:0 0 3px}code{font-family:Monaco,monospace;font-size:8pt}.meta{color:#666;font-size:8.5pt;margin-bottom:10px}
.box{background:#f3f1ec;padding:8px 12px;margin:8px 0}table{border-collapse:collapse;width:100%;margin:4px 0}th,td{border:1px solid #bbb;padding:3px 6px;vertical-align:top;text-align:left}
th{background:#eee;font-weight:normal}.no{white-space:nowrap}.v{break-inside:avoid;margin:10px 0 14px}.how{color:#777;font-size:8.5pt}.in{width:80%}.s{color:#555;font-size:8.5pt;margin:3px 0}
ol li,ul li{margin:2px 0}'''
    gen = sum(1 for x in V if DESC[x['n']][1] != HAND)
    b = [f'<h1>V 파일 안내 (db/migration, V1~V{len(V)})</h1>',
         f'<div class="meta">자체 브랜드 패션 온라인몰 · MySQL 8.4 LTS · 2026-12-25 · 파일 {len(V)}개, 테이블 {ntab}개, DB 자동 작업 {nev}개 · 생성기 <code>tools/pdfgen/impl/vfiles.py</code> (내용은 V 파일에서 직접 읽음)</div>',
         '<div class="box"><b>V 파일이 무엇인가.</b> 빈 MySQL DB를 이 쇼핑몰이 쓰는 DB로 만드는 SQL 파일이다. 백엔드를 켜면 Flyway가 V1부터 V' + str(len(V)) + '까지 번호 순서대로 한 번씩 실행하고, 어디까지 실행했는지를 DB 안 <code>flyway_schema_history</code> 표에 적는다.<br>'
         '<b>이름 읽는 법.</b> <code>V6__mbr.sql</code> = 6번째로 실행하는 파일, 내용은 회원(MBR). 번호가 실행 순서다.<br>'
         '<b>네 종류.</b> ① V1~V12, V28: 테이블과 FK를 만든다 ② V13, V30: 처음부터 있어야 하는 기준 행을 넣는다 ③ V18~V25, V27, V29, V32, V40, V41: 공통코드 값을 넣는다 ④ V14~V17, V26, V31, V33, V34, V36, V38, V39: DB가 정해진 시각에 스스로 도는 작업(파기·정리·통계)을 만들거나 고친다. V35는 이미 넣은 작업 행 하나만 고친다.<br>'
         f'<b>누가 만드나.</b> {gen}개는 설계 원본(<code>tools/pdfgen/*/data.py</code>)에서 생성기가 만든다. 손으로 고치지 않고 설계를 고친 뒤 다시 만든다. 나머지 {len(V) - gen}개({', '.join('V' + str(x['n']) for x in V if DESC[x['n']][1] == HAND)})는 손으로 쓴 파일이다.</div>',
         '<h2>한눈에 보기</h2><table><tr><th style="width:4%">번호</th><th style="width:20%">파일</th><th>하는 일</th><th style="width:20%">개수</th><th style="width:13%">만드는 방법</th></tr>' + ''.join(rows) + '</table>',
         '<h2>알아 둘 것</h2><ul>'
         '<li><b>실행 순서가 중요하다.</b> FK는 가리킬 테이블이 먼저 있어야 걸 수 있어서, 테이블은 V1~V11에서 만들고 도메인 사이 FK는 V12에서 한꺼번에 건다. AI 테이블(V28)은 나중에 더해져 뒤 번호다. 기준 행(V13, V30)과 코드 값(V18~V25, V27, V29, V32, V40, V41)은 테이블이 다 생긴 뒤에 넣는다.</li>'
         '<li><b>정식 배포 전이라 덮어쓴다.</b> 원래 Flyway는 한 번 실행한 파일을 고치지 않고 새 번호를 붙여 바꾼다. 이 프로젝트는 아직 배포 전이라 설계가 바뀌면 같은 번호 파일을 다시 만들어 덮어쓴다(구현 결정 IM-4 A). 다만 2026-12-25부터는 이미 실행한 파일을 고치지 않고 새 번호로 고친다. 발표용 DB를 비우지 않고 이어 쓰기 위해서다. V34와 V35가 이렇게 고친 파일이다.</li>'
         '<li><b>그래서 로컬 DB를 다시 만들어야 할 때가 있다.</b> 이미 실행한 파일이 바뀌면 Flyway가 "파일이 달라졌다"며 백엔드를 켜지 않는다. 그때는 로컬 DB를 비우고 처음부터 다시 만든다: <code>docker compose down -v</code> → 백엔드 켜기(V1~V' + str(len(V)) + ' 실행) → <code>./gradlew demoSeed</code> → <code>demoOrders</code> → <code>demoProducts</code>(데모 데이터).</li>'
         '<li><b>2·3·4차 테이블은 여기에 없다.</b> 이 문서는 발표하는 판(main)의 파일만 적었고, 여기에는 1차 테이블만 있다. 2차부터는 따로 둔 브랜치(next)에서 V50 뒤의 번호로 만들고 있다.</li>'
         '<li><b>V 파일 뒤에 한 번 더 도는 파일.</b> <code>db/callback/afterMigrate__app_grants.sql</code>은 번호가 없고, V 파일을 실행할 때마다 끝에 돈다. 백엔드가 쓰는 DB 계정에 권한을 준다(접속 기록·작업 로그는 추가·조회만, 시스템 SY-29 A).</li>'
         '<li><b>시험용 데이터는 V 파일이 아니다.</b> 화면을 볼 때 쓰는 데모 데이터는 <code>demoSeed</code> 등 Gradle 작업이 넣고, 백엔드 시험 데이터는 <code>backend/src/test/resources/db/testdata/afterMigrate.sql</code>에 있다.</li></ul>',
         '<h2>파일별 내용</h2>'] + det
    return f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>V 파일 안내</title><style>{css}</style></head><body>' + ''.join(b) + '</body></html>'


if __name__ == '__main__':
    open(sys.argv[1], 'w', encoding='utf-8').write(build())
    print('ok')
