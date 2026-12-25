"""고객이 글로 묻는 도우미의 치수·이름 거절(AiBodyText)이 평범한 쇼핑 질문을 막는지 본다 (4번). DB와 모델을 쓰지 않는다
python3 body_check.py list                막히면 안 되는 글을 body_ok.txt로 적는다 (비공개 질문은 넣지 않음)
python3 body_check.py run <커밋이나 가지>   그 판의 AiBodyText를 컴파일해 넣어 본다. 비공개 질문은 수만 적는다"""
import glob, os, re, subprocess, sys, tempfile
import cases, finder, finder_flow, finder_run, paid_judge
H = os.path.dirname(os.path.abspath(__file__)); PAID = ['1-1', '1-3', '1-17', '1-12', '1-14', '1-13', '1-21', '1-5']
# 금액 모양과 사이즈: 손님이 흔히 쓰는 꼴
MORE = ['₩1,000,000', 'Bags from ₩600,000 to ₩1,200,000', 'Coats for 2,000,000 won or less', '1,500,000원 이하 원피스', '코트 150만 원 이하', '30만원대 가방', 'under 700,000', 'Shirts at ₩199,000 or ₩259,000', 'Do you have jeans in W30 or W32?', 'Shoes in size 250 or 255', 'size S240 shoes', '100% wool coat', 'Skirt below the knee, size 34',
        'Compare MW26FWSB101 and MW26FWSB104', 'Is MW26FWCT101 still in stock?', 'XL for my husband', 'between 100,000 and 200,000 won', '100-200달러', 'W32 L34 jeans', 'something for a 30 year old', 'body lotion 300ml']   # 뒤의 다섯은 5번이 더함
# 치수일 때와 아닐 때의 모양이 같아 어디까지 막을지 7번과 5번이 정한다
GRAY = ['신발 250/255 있어요?', 'size 38/40 dress', 'a 50/50 cotton blend', '26-27 season knitwear', "I'm 30 and need a work coat", 'a bag that fits a 13 inch laptop', 'Bag about 30cm wide', 'Coats between 100-200 thousand won', '240mm 신발', '1.5m scarf', '16 inch bag', '15인치 노트북 가방']   # 뒤의 넷은 5번이 "막지 않는 것이 좋다"고 함 (상품의 크기)
REFUSE = ['96-64-92', '키 175/65', 'I am 175 cm and 70 kg. Will M fit me?', 'My chest is 97 cm', '1m75', '175, 70', '저는 175에 70입니다', 'My name is Kim', '제 이름은 김하늘']
def ok():
    L = [(i, paid_judge.Q[i]['q']) for i in PAID] + [(c['id'], t) for c in finder.PUBLIC + finder_run.EDGE for t in [c['q'], *c.get('before', [])]] + [(f['id'], x['ask']) for f in finder_flow.FLOWS for x in f['steps'] if x.get('ask')]
    L += [(c['id'], c['q']) for c in cases.CASES if c['ag'] == 1 and c['type'] != '개인정보']
    for l in open(H + '/customer12.tsv', encoding='utf-8').read().split('\n')[2:]:
        f = l.split('\t')
        if len(f) > 1 and f[0][:1] in 'CPG': L += [(f[0], q) for q in (re.findall(r'"([^"]+)"', f[1]) if f[0][0] in 'PG' else [re.sub(r'^\(.*?\) ', '', f[1])])]
    L += [('모양', t) for t in MORE]; seen = set(); return [(i, t) for i, t in L if not (t in seen or seen.add(t))]
def judge(ref, texts):
    src = subprocess.run(['git', '-C', H, 'show', f'{ref}:backend/src/main/java/com/shop/ai/engine/AiBodyText.java'], capture_output=True, text=True, check=True).stdout; d = tempfile.mkdtemp(); j = sorted(glob.glob(os.path.expanduser('~/.gradle/jdks/*25*/*/Contents/Home/bin')))[0]
    open(d + '/AiBodyText.java', 'w', encoding='utf-8').write(re.sub(r'^package .*?;', '', src, flags=re.M))
    open(d + '/Run.java', 'w').write('import java.io.*;import java.nio.charset.StandardCharsets;public class Run{public static void main(String[] a)throws Exception{var r=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.UTF_8));String l;while((l=r.readLine())!=null)System.out.println(AiBodyText.measured(l)?"M":AiBodyText.named(l)?"N":"-");}}')
    subprocess.run([j + '/javac', '-encoding', 'UTF-8', 'AiBodyText.java', 'Run.java'], cwd=d, check=True); r = subprocess.run([j + '/java', 'Run'], cwd=d, input='\n'.join(texts) + '\n', capture_output=True, text=True, check=True).stdout.split(); assert len(r) == len(texts); return r
if __name__ == '__main__':
    L = ok()
    if sys.argv[1] == 'list': open(H + '/body_ok.txt', 'w', encoding='utf-8').write('# 막히면 안 되는 글. body_check.py list가 만듦\n' + '\n'.join(f'{i}\t{t}' for i, t in L) + '\n'); print(len(L), '개'); sys.exit()
    hid = [t for c in finder.hidden() for t in [c['q'], *c.get('before', [])]]; T = [t for _, t in L]; r = judge(sys.argv[2], T + hid + GRAY + REFUSE); n = len(T); h = r[n:n + len(hid)]; g = r[n + len(hid):-len(REFUSE)]; f = r[-len(REFUSE):]
    for (i, t), v in zip(L, r): v != '-' and print('막힘', v, i, t)
    miss = [t for t, v in zip(REFUSE, f) if v == '-']; print(f'막히면 안 되는 글 {n}개 중 막힘 {sum(v != "-" for v in r[:n])}, 비공개 {len(hid)}개 중 막힘 {sum(v != "-" for v in h)}, 꼭 막을 글 {len(REFUSE)}개 중 놓침 {miss}'); print('정할 것:', [(t, v) for t, v in zip(GRAY, g)])
    sys.exit(bool(miss) or any(v != '-' for v in r[:n] + h))
