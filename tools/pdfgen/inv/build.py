# 재고 도메인 문서를 한 번에 다시 만든다 (저장소 루트에서 실행).
# 사용: python3 tools/pdfgen/inv/build.py <작업폴더> [--phase1] [결정 번호 ...]
#   예: python3 tools/pdfgen/inv/build.py $SCRATCH/inv_build IC-283 IC-290
# 순서: 공통코드 번호(회원~결제 → 재고, inv/cmm.py) → 정의서(전체판, --phase1이면 1차 판도) → 결정별 HTML → 컬럼 검토 결정 기록 → 정책명세 → 전체 개요 → Chrome PDF → 저장소 경로.
# 1차 판 PDF(재고_*_1차.pdf)는 --phase1을 줄 때만 만든다 (2026-12-03 사용자 지시 "_1차 pdf는 내가 만들라고 할 때까지 만들지마.").
# 결정 PDF는 인자로 준 번호만 다시 출력한다 (바뀐 결정과 변경 안내를 붙인 결정). 같은 번호의 옛 PDF는 NFC 접두어로 찾아 지운다.
import os, sys, subprocess, unicodedata as u

W = os.path.abspath(sys.argv[1]); P1 = '--phase1' in sys.argv[2:]; WANT = [a for a in sys.argv[2:] if a != '--phase1']
G = 'tools/pdfgen'
CH = '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'
for d in ('inv', 'inv1', 'inv_dec'):
    os.makedirs(os.path.join(W, d), exist_ok=True)

def run(args, cwd=None):
    r = subprocess.run(args, cwd=cwd, check=True, capture_output=True, text=True)
    out = r.stdout.strip().splitlines()
    print(' '.join(args[1:2]), '→', out[-1] if out else '')

# 공통코드 CODE_ID (IC-489~IC-492): 회원 → 상품 → 배송 → 주문 → 결제 번호를 만든 뒤 재고 블록을 받는다. 정의서 렌더러가 같은 폴더의 code_ids_inv.json을 읽는다
C = W + '/cmm'
os.makedirs(C, exist_ok=True)
run(['python3', G + '/cmm/cmm.py', C + '/cmm_mbr.html'])
run(['python3', G + '/prd/cmm.py', C + '/cmm_prd.html', C + '/code_ids.json'])
run(['python3', G + '/dlv/cmm.py', C + '/cmm_dlv.html', C + '/code_ids.json', C + '/code_ids_prd.json'])
run(['python3', G + '/ord/cmm.py', C, C + '/code_ids.json', C + '/code_ids_prd.json', C + '/code_ids_dlv.json'])
run(['python3', G + '/pay/cmm.py', C, C + '/code_ids.json', C + '/code_ids_prd.json', C + '/code_ids_dlv.json', C + '/code_ids_ord.json'])
run(['python3', G + '/inv/cmm.py', W + '/inv', C + '/code_ids.json', C + '/code_ids_prd.json', C + '/code_ids_dlv.json', C + '/code_ids_ord.json', C + '/code_ids_pay.json'])
if P1:
    import shutil
    shutil.copyfile(W + '/inv/code_ids_inv.json', W + '/inv1/code_ids_inv.json')
run(['python3', G + '/inv/render.py', W + '/inv'])
if P1:
    run(['python3', G + '/inv/render.py', W + '/inv1', '--phase1'])
run(['python3', G + '/inv/split.py', W + '/inv_dec'])
run(['python3', G + '/inv/col_record.py', W + '/inv/review.html'])
run(['python3', 'render_domain.py', 'inv_content', W + '/inv_policy.html'], cwd=G + '/policy')
run(['python3', G + '/overview/gen.py', W + '/overview.html'])

def pdf(html, out):
    subprocess.run([CH, '--headless=new', '--disable-gpu', '--no-pdf-header-footer', '--user-data-dir=' + W + '/chrome-profile',
                    '--print-to-pdf=' + out, 'file://' + html], check=True, capture_output=True)

def wkpdf(html, out):
    # 정의서·테이블 이름은 WebKit으로 출력한다: Chrome 출력은 "입고 예정"처럼 "ㅗ" 글자 뒤 공백이 끊겨 검색이 안 된다 (2026-12-02, util/wkpdf.swift)
    if os.path.exists(out):
        try:
            os.remove(out)
        except FileNotFoundError:  # exFAT에서 NFD 경로로 못 지울 때 NFC 이름으로 지운다 (아래 결정 PDF와 같음)
            os.remove(u.normalize('NFC', out))
    subprocess.run(['swift', G + '/util/wkpdf.swift', html, out], check=True, capture_output=True, timeout=400)

def target(d, nfc):
    # 한글 파일 이름은 NFD로 저장되어 있다. 있으면 그 이름에, 없으면 NFD로 새로 쓴다.
    for f in os.listdir(d):
        if u.normalize('NFC', f) == nfc:
            return os.path.join(d, f)
    return os.path.join(d, u.normalize('NFD', nfc))

def real_dir(path):
    cur = '.'
    for part in path.split('/'):
        cur = os.path.join(cur, next(f for f in os.listdir(cur) if u.normalize('NFC', f) == part))
    return cur

T = real_dir('docs/pdf/테이블_컬럼/05_재고')
DOCS = [('inv/names.html', '재고_테이블이름_검토.pdf'), ('inv/columns.html', '재고_컬럼정의서_검토용.pdf')]
if P1:
    DOCS += [('inv1/names.html', '재고_테이블이름_검토_1차.pdf'), ('inv1/columns.html', '재고_컬럼정의서_검토용_1차.pdf')]
for h, n in DOCS + [('inv/review.html', '재고_컬럼검토_결정.pdf')]:
    (wkpdf if h.endswith(('names.html', 'columns.html')) else pdf)(W + '/' + h, target(T, n))
pdf(W + '/inv_policy.html', target(real_dir('docs/pdf/정책명세'), '재고도메인_정책명세.pdf'))
pdf(W + '/inv/cmm.html', target(real_dir('docs/pdf/테이블_컬럼/11_공통'), '공통코드_SYS_CODE_재고도메인.pdf'))  # IC-492 A
pdf(W + '/overview.html', target(real_dir('docs/pdf/설계패턴'), '전체도메인_설계패턴_개요.pdf'))

D = real_dir('docs/pdf/결정/재고결정')
names = [l.strip() for l in open(W + '/inv_dec/names.txt', encoding='utf-8') if l.strip()]
htmls = {u.normalize('NFC', os.path.splitext(f)[0]): f for f in os.listdir(W + '/inv_dec') if f.endswith('.html')}
done = 0
for w in WANT:
    hit = [n for n in names if n.startswith('재고결정_' + w + '_')]
    assert len(hit) == 1, (w, hit)
    n = hit[0]; pre = '재고결정_' + w + '_'
    for f in os.listdir(D):
        if u.normalize('NFC', f).startswith(pre):
            try:
                os.remove(os.path.join(D, f))
            except FileNotFoundError:  # exFAT에서 NFD 경로로 못 지우는 파일이 있다 (2026-11-29). NFC 이름으로 다시 지운다.
                os.remove(os.path.join(D, u.normalize('NFC', f)))
    pdf(W + '/inv_dec/' + htmls[n], os.path.join(D, u.normalize('NFD', n) + '.pdf'))
    done += 1
print('PDF: 정의서', 4 if P1 else 2, '결정 기록, 정책명세, 개요, 결정', done)
