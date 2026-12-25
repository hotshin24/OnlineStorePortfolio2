"""사용설명서·메뉴얼 3권 (2026-12-18, nif 계정, 사용자 "사이트와 관리자 페이지의 사용설명서 및 메뉴얼 … pdf 폴더에 메뉴얼 폴더 만들어서 저장해줘").

1차가 끝났다고 보고 쓴 사용자용 설명서라 결정 번호·테이블 이름은 쓰지 않는다. 화면 글자는 kit.Doc.check()가 프론트엔드 코드와 대조한다.
권한표·자동 작업 목록은 설계 원본(adm/data.py, bat/data.py)에서 읽는다. 화면 사진은 screen/frontend/img(태그 트리 문서와 같은 사진),
12-18에 화면이 없던 메뉴 9개는 12-24에 실제 화면으로 바꿈(manual/img의 설계 그림은 이제 쓰지 않음). 화면이 없는 메뉴가 생기면 d.plan()과 {{ }}를 씀.

사용: /usr/bin/python3 tools/pdfgen/manual/gen.py <작업 폴더> [--install]   (PIL이 있는 시스템 파이썬)
      HTML → wkpdf.swift로 두 번 출력(첫 출력에서 장의 쪽 번호를 읽어 차례에 넣음). --install이면 docs/pdf/메뉴얼/에 넣는다.
"""
import importlib.util, os, re, shutil, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import kit, guide, customer, admin

META = '1차 완료 기준 · 2026-12-18 작성, 2026-12-25 고침 · 자체 브랜드 패션 온라인몰 (학습용 포트폴리오)'
UTIL = os.path.join(kit.ROOT, 'tools/pdfgen/util')


def load(name, path):
    s = importlib.util.spec_from_file_location(name, os.path.join(kit.ROOT, path)); m = importlib.util.module_from_spec(s)
    sys.path.insert(0, os.path.dirname(os.path.join(kit.ROOT, path))); s.loader.exec_module(m); sys.path.pop(0)
    return m


def make(key, title, sub, app, fill, work):
    out = f'{work}/{key}'
    pdf = f'{work}/{key}.pdf'

    def once(pages):
        d = kit.Doc(app, title, sub, META, out); fill(d); d.write(pages)
        if os.path.exists(pdf): os.remove(pdf)
        subprocess.run([f'{work}/wkpdf', f'{out}/index.html', pdf, 'portrait', '14', '16'], check=True)
        t = subprocess.run([f'{work}/pages', pdf], check=True, capture_output=True, text=True).stdout.split('\f')
        return d, t

    def find(d, t):
        pg = {}
        for n, name in d.toc:
            if not n: continue
            key_ = re.sub(r'\s', '', f'{n}.{name}')
            hit = [i + 1 for i, x in enumerate(t) if i >= 2 and key_ in re.sub(r'\s', '', x)]
            assert hit, (title, n, name)
            pg[n] = hit[0]
        return pg
    d, t = once(None); pg = find(d, t)
    d, t = once(pg); assert find(d, t) == pg, '차례 쪽 번호가 두 번째 출력에서 달라짐'
    return pdf, len(t) - 1, d


PAGES = '''import PDFKit
let d = PDFDocument(url: URL(fileURLWithPath: CommandLine.arguments[1]))!
for i in 0..<d.pageCount { print((d.page(at: i)?.string ?? ""), terminator: "\\u{0C}") }
'''


def main():
    work = os.path.abspath(sys.argv[1]); os.makedirs(work, exist_ok=True)
    open(f'{work}/pages.swift', 'w').write(PAGES)
    for src, b in ((f'{UTIL}/wkpdf.swift', 'wkpdf'), (f'{work}/pages.swift', 'pages')):
        subprocess.run(['swiftc', '-O', src, '-o', f'{work}/{b}'], check=True, capture_output=True)
    adm = load('adm_data', 'tools/pdfgen/adm/data.py'); bat = load('bat_data', 'tools/pdfgen/bat/data.py')
    B = [('00_전체_프로세스_안내', '전체 프로세스 안내', '상품 준비부터 구매 확정까지, 고객 사이트와 관리자 사이트가 함께 돌아가는 방법', ['customer', 'admin'], lambda d: guide.build(d, bat.JOBS_P1)),
         ('01_고객사이트_사용설명서', '고객 사이트 사용설명서', '가입, 상품 찾기, 주문·결제, 배송 조회, 취소·반품, 내 정보', ['customer'], customer.build),
         ('02_관리자_메뉴얼', '관리자 메뉴얼', '메뉴 사용법, 역할별 권한, 업무별 따라하기, 문제 해결', ['admin'], lambda d: admin.build(d, adm, bat.JOBS_P1))]
    with ThreadPoolExecutor(3) as ex:
        res = list(ex.map(lambda b: make(*b, work), B))
    for (pdf, n, d) in res: print(os.path.basename(pdf), n, '쪽', os.path.getsize(pdf) // 1024, 'KB, 화면 글자', len(set(d.labels)), '개 대조')
    for (_p, _n, d) in res:
        for name, cap in d.missing: print('사진 없음:', name, '-', cap)
    if '--install' in sys.argv:
        dst = os.path.join(kit.ROOT, 'docs/pdf/메뉴얼'); os.makedirs(dst, exist_ok=True)
        for pdf, _n, _d in res: shutil.copyfile(pdf, f'{dst}/{os.path.basename(pdf)}')


if __name__ == '__main__':
    main()
