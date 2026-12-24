"""메뉴얼 공통 틀: 글 조각 → HTML, 화면 사진 자르기, 화면 글자 대조.

글 안 표시
  [[글자]]  화면의 단추·칸 이름. 그 앱(frontend/customer 또는 frontend/admin) 코드에 실제로 있는 글자인지 대조하고 없으면 멈춘다.
  {{글자}}  아직 화면이 없는 메뉴의 단추(설계 화면 기준). 대조하지 않는다.
  **글자**  굵게
"""
import glob, html, os, re
from PIL import Image, ImageChops

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', '..'))
SHOTS = os.path.join(ROOT, 'tools/pdfgen/screen/frontend/img')
WIRES = os.path.join(ROOT, 'tools/pdfgen/manual/img')
NEW = os.path.join(ROOT, 'tools/pdfgen/manual/shots')   # 새로 찍은 사진. 같은 이름이 있으면 태그 트리 사진 대신 쓰고 자르지 않는다 (목록은 shots/README.md)

CSS = '''
@page { size: A4 portrait; margin: 14mm 16mm; }
* { box-sizing: border-box; }
body { font-family: AppleGothic, sans-serif; font-size: 9.6pt; line-height: 1.62; color: #222; margin: 0; }
h1, h2, h3, h4 { font-weight: 400; margin: 0; }
b { font-weight: 700; }
.cover { height: 248mm; background: #f3ede3; padding: 70mm 16mm 0; position: relative; }
.cover .b { font-size: 12pt; letter-spacing: 4px; color: #555; }
.cover h1 { font-size: 29pt; line-height: 1.3; margin: 6mm 0 5mm; color: #222; }
.cover p { font-size: 11pt; color: #444; margin: 0; }
.cover .m { position: absolute; left: 16mm; right: 16mm; bottom: 14mm; border-top: 1px solid #333; padding-top: 4mm; font-size: 9pt; color: #555; }
.brk { break-before: page; }
.ch { border-bottom: 2px solid #333; padding-bottom: 2mm; margin: 0 0 4mm; font-size: 18pt; }
.ch span { color: #9a7b4f; margin-right: 8px; }
.go { margin-top: 11mm; break-inside: avoid; }
.part { background: #333; color: #f3ede3; padding: 3mm 5mm; font-size: 12pt; margin: 0 0 6mm; }
h3 { font-size: 12.5pt; margin: 6mm 0 1.6mm; color: #5d4522; }
h4 { font-size: 10.6pt; margin: 3.5mm 0 1mm; color: #333; }
p { margin: 0 0 2mm; }
ul, ol { margin: 0 0 2.5mm; padding-left: 6mm; } li { margin-bottom: .9mm; }
.where { font-size: 8.6pt; color: #555; background: #f7f3ec; padding: 1.6mm 3mm; margin: 0 0 3mm; }
.where b { color: #333; }
table { border-collapse: collapse; width: 100%; margin: 1mm 0 3.5mm; table-layout: fixed; font-size: 8.5pt; line-height: 1.48; }
th, td { border: 1px solid #cfc7ba; padding: 1.3mm 1.8mm; vertical-align: top; text-align: left; overflow-wrap: anywhere; }
th { background: #ece3d5; font-weight: 400; } tr { break-inside: avoid; }
td.c, th.c { text-align: center; }
.btn { display: inline-block; border: 1px solid #8d8371; border-radius: 3px; background: #fbf8f3; padding: 0 4px; font-size: 8.8pt; line-height: 1.4; }
table .btn { font-size: 8pt; }
.note, .warn { border-left: 4px solid #9a7b4f; background: #f7f3ec; padding: 2mm 3.5mm; margin: 2mm 0 3.5mm; font-size: 9pt; break-inside: avoid; }
.warn { border-color: #b3261e; background: #fbeeec; }
.plan { border: 1px dashed #777; background: #f4f4f4; padding: 1.8mm 3.5mm; margin: 0 0 3mm; font-size: 8.8pt; break-inside: avoid; }
.sec { break-inside: avoid; }
.fig { break-inside: avoid; margin: 2mm 0 4mm; text-align: center; }
.fig img { max-width: 100%; border: 1px solid #bbb; }
.fig div { font-size: 8.3pt; color: #666; margin-top: 1mm; }
.figs { break-inside: avoid; margin: 2mm 0 4mm; width: 100%; border: 0; } .figs td { border: 0; padding: 0 1.5mm; text-align: center; vertical-align: top; }
.figs img { max-width: 100%; border: 1px solid #bbb; } .figs div { font-size: 8.3pt; color: #666; margin-top: 1mm; }
.toc td { border: 0; border-bottom: 1px dotted #bbb; padding: .5mm 1mm; font-size: 9.6pt; } .toc td.n { width: 14mm; color: #9a7b4f; } .toc td.p { width: 14mm; text-align: right; }
.toc tr.pt td { border: 0; padding-top: 1.8mm; color: #555; font-size: 8.8pt; }
.flow td { text-align: center; background: #fff; } .flow td.h { background: #ece3d5; } .flow td.e { background: #faf8f4; border-style: dotted; }
.y { background: #e6efe0; } .n { color: #bbb; }
'''


class Doc:
    def __init__(self, app, title, sub, meta, out):
        self.missing = []
        self.app, self.title, self.sub, self.meta, self.out = app, title, sub, meta, out
        self.body, self.toc, self.no, self.labels, self._img = [], [], 0, [], 0
        os.makedirs(out + '/i', exist_ok=True)

    # ---- 글
    def il(self, s):
        self.labels += re.findall(r'\[\[(.+?)\]\]', s)
        s = html.escape(s, quote=False)
        s = re.sub(r'\[\[(.+?)\]\]|\{\{(.+?)\}\}', lambda m: f'<span class="btn">{m.group(1) or m.group(2)}</span>', s)
        return re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', s)

    missing = None   # 찍을 사진 (이름, 설명). __init__에서 새 목록

    def add(self, h, keep=True):
        """바로 앞 작은 제목이 남아 있으면 이 조각과 한 덩어리로 묶는다(제목만 쪽 끝에 남지 않게)"""
        p, self._pend = getattr(self, '_pend', ''), ''
        self.body.append(f'<div class="sec">{p}{h}</div>' if p and keep else p + h)

    def part(self, t):
        self._part = t; self.toc.append(('', t)); self._newpart = t

    def ch(self, t, brk=True):
        self._flush(); self.no += 1
        self.toc.append((str(self.no), t))
        p = getattr(self, '_newpart', None); self._newpart = None
        self.add(f'<div class="{"brk" if brk or p else "go"}">' + (f'<div class="part">{p}</div>' if p else '') + f'<h2 class="ch"><span>{self.no}.</span>{html.escape(t)}</h2></div>')

    def h(self, t, first=''):
        """작은 제목. first(첫 문단)와 묶어 제목만 쪽 끝에 남지 않게 한다"""
        self._flush(); self._pend = f'<h3>{self.il(t)}</h3>' + (f'<p>{self.il(first)}</p>' if first else '')

    def _flush(self):
        if getattr(self, '_pend', ''): self.body.append(f'<div class="sec">{self._pend}</div>'); self._pend = ''

    def h4(self, t): self.add(f'<h4>{self.il(t)}</h4>')
    def p(self, *a): [self.add(f'<p>{self.il(x)}</p>') for x in a]
    def ul(self, *a): self.add('<ul>' + ''.join(f'<li>{self.il(x)}</li>' for x in a) + '</ul>')

    def steps(self, t, *a):
        self.add('<div class="sec">' + (f'<h4>{self.il(t)}</h4>' if t else '') + '<ol>' + ''.join(f'<li>{self.il(x)}</li>' for x in a) + '</ol></div>')

    def where(self, s): self.add(f'<div class="where">{self.il(s)}</div>')
    def note(self, s): self.add(f'<div class="note">{self.il(s)}</div>')
    def warn(self, s): self.add(f'<div class="warn">{self.il(s)}</div>')

    def plan(self):
        self.add('<div class="plan"><b>설계 화면 기준</b> · 이 메뉴는 서버 기능까지 만들어져 있고 화면은 아직 "준비 중"입니다. 1차가 끝난 모습을 확정된 설계와 서버 기능으로 설명했으므로, 완성된 화면의 단추 이름과 자리는 조금 다를 수 있습니다. 그림은 설계 그림입니다.</div>')

    def tb(self, head, rows, w=None, chunk=18):
        """WebKit은 표 줄을 쪽 경계에서 자르므로 표를 통째로 묶고, 긴 표는 chunk 줄마다 나눈다"""
        if len(rows) > chunk:
            for i in range(0, len(rows), chunk): self.tb(head, rows[i:i + chunk], w, chunk)
            return
        col = '<colgroup>' + ''.join(f'<col style="width:{x}%">' for x in w) + '</colgroup>' if w else ''
        self.add(f'<div class="sec"><table>{col}<tr>' + ''.join(f'<th>{self.il(x)}</th>' for x in head) + '</tr>'
                 + ''.join('<tr>' + ''.join(f'<td>{self.il(str(x))}</td>' for x in r) + '</tr>' for r in rows) + '</table></div>')

    # ---- 사진
    def _new(self, name):
        return next((f for x in ('.png', '.jpg') if os.path.exists(f := os.path.join(NEW, name + x))), None)

    def shot(self, name, cap, w=100):
        """아직 찍지 않은 사진의 자리. shots/에 그 이름의 파일을 넣으면 나오고, 없으면 자리를 비우지 않고 빠진 이름만 남긴다"""
        if self._new(name): self.fig(name, cap, None, w)
        else: self.missing.append((name, cap))

    def _pic(self, name, crop):
        new = self._new(name)
        if new: crop = None
        f = new or os.path.join(WIRES if name.startswith('wf:') else SHOTS, name.replace('wf:', '') + '.png')
        if not os.path.exists(f): f = f[:-4] + '.jpg'
        a = Image.open(f).convert('RGB'); w, h = a.size
        if crop == 'dlg':   # 어두운 배경 위의 창만 남긴다
            g = a.convert('L').point(lambda v: 255 if v > 222 else 0)
            rows = [y for y in range(0, h, 4) if sum(1 for x in range(0, w, 6) if g.getpixel((x, y))) > w / 6 * .14]
            mid = rows[len(rows) // 2] if rows else h // 2
            cols = [x for x in range(0, w, 3) if sum(1 for y in rows[::6] if g.getpixel((x, y))) > len(rows[::6]) * .5]
            a = a.crop((max(min(cols) - 8, 0), max(min(rows) - 8, 0), min(max(cols) + 10, w), min(max(rows) + 10, h)))
        elif crop:
            l, t, r, b = crop; a = a.crop((int(w * l), int(h * t), int(w * r), int(h * b)))
        if a.size[0] > 1500: a = a.resize((1500, int(a.size[1] * 1500 / a.size[0])), Image.LANCZOS)
        self._img += 1
        n = f'i/{self._img:02d}.jpg'; a.save(f'{self.out}/{n}', quality=86)
        return n, a.size

    def fig(self, name, cap, crop=None, w=100):
        n, _ = self._pic(name, crop)
        self.add(f'<div class="fig"><img src="{n}" style="width:{w}%"><div>{self.il(cap)}</div></div>')

    def figs(self, *a):
        """나란히 놓는 사진: (이름, 설명, 자르기, 칸 너비 %)"""
        tot = sum(x[3] for x in a); td = ''
        for name, cap, crop, w in a:
            n, _ = self._pic(name, crop)
            td += f'<td style="width:{w / tot * 100:.0f}%"><img src="{n}" style="width:100%"><div>{self.il(cap)}</div></td>'
        self.add(f'<table class="figs"><tr>{td}</tr></table>')

    # ---- 끝
    def check(self):
        src = ''
        for a in self.app:
            for f in glob.glob(f'{ROOT}/frontend/{a}/src/**/*.ts*', recursive=True):
                if not os.path.basename(f).startswith('._') and 'schema' not in f: src += open(f, encoding='utf8').read()
        src = re.sub(r'\s+', ' ', html.unescape(src)).replace('’', "'")
        bad = sorted({x for x in self.labels if x.replace('’', "'") not in src})
        assert not bad, f'{self.title}: 화면에 없는 글자 {bad}'

    def write(self, pages=None):
        self._flush()
        self.check()
        toc = ''.join(f'<tr class="pt"><td colspan="3">{t}</td></tr>' if not n else
                      f'<tr><td class="n">{n}</td><td>{html.escape(t)}</td><td class="p">{(pages or {}).get(n, "")}</td></tr>' for n, t in self.toc)
        h = (f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>{self.title}</title><style>{CSS}</style></head><body>'
             f'<div class="cover"><div class="b">MONOWAVE</div><h1>{self.title}</h1><p>{self.sub}</p><div class="m">{self.meta}</div></div>'
             f'<div class="brk"><h2 class="ch">차례</h2><table class="toc"><colgroup><col style="width:8%"><col style="width:82%"><col style="width:10%"></colgroup>{toc}</table></div>' + '\n'.join(self.body) + '</body></html>')
        open(f'{self.out}/index.html', 'w', encoding='utf8').write(h)
