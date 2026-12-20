# 정의서 HTML(columns.html) → xlsx. 사용: python3 tools/pdfgen/util/colspec_xlsx.py <columns.html> <출력.xlsx>
# 2026-12-02 재고 정의서 엑셀을 만든 계정의 스크래치패드 스크립트를 옮김. 사용자 지시 "재고 컬럼정의서 엑셀처럼 다른 도메인들도 엑셀 파일 생성해줘."로
# 테이블 시트 제목 규칙을 INV_에서 모든 도메인 접두어로 넓힘. 시트: 목차, 확인 필요·정책값, 테이블마다 1개
import sys, re, zipfile, html
from html.parser import HTMLParser
from xml.sax.saxutils import escape

class P(HTMLParser):
    def __init__(s):
        super().__init__(); s.blocks=[]; s.cur=None; s.tbl=None; s.row=None; s.cell=None; s.depth_div=0
    def handle_starttag(s, tag, a):
        a=dict(a)
        if tag in ('h1','h2','h3','p') and s.tbl is None:
            s.cur=[tag, a.get('class',''), '']
        elif tag=='div' and a.get('class') in ('meta','box') and s.tbl is None:
            s.cur=['div', a.get('class'), '']
        elif tag=='table':
            s.tbl={'class':a.get('class',''),'rows':[]}
        elif tag=='tr' and s.tbl is not None:
            s.row={'class':a.get('class',''),'cells':[]}
        elif tag in ('td','th') and s.row is not None:
            s.cell={'tag':tag,'class':a.get('class',''),'span':int(a.get('colspan','1')),'text':'','segs':[],'bold':False}
        elif tag=='b' and s.cell is not None:
            s.cell['bold']=True
        elif tag=='br':
            if s.cell is not None: s.cell['text']+='\n'; s.cell['segs'].append(('\n',s.cell['bold']))
            elif s.cur is not None: s.cur[2]+='\n'
    def handle_endtag(s, tag):
        if tag=='b' and s.cell is not None:
            s.cell['bold']=False
        elif tag in ('td','th') and s.cell is not None:
            s.row['cells'].append(s.cell); s.cell=None
        elif tag=='tr' and s.row is not None:
            s.tbl['rows'].append(s.row); s.row=None
        elif tag=='table' and s.tbl is not None:
            s.blocks.append(('table', s.tbl)); s.tbl=None
        elif s.cur is not None and ((tag in ('h1','h2','h3','p') and s.cur[0]==tag) or (tag=='div' and s.cur[0]=='div')):
            s.blocks.append((s.cur[0], s.cur[1], re.sub(r'[ \t]+',' ',s.cur[2]).strip())); s.cur=None
    def handle_data(s, d):
        if s.cell is not None: s.cell['text']+=d; s.cell['segs'].append((d,s.cell['bold']))
        elif s.cur is not None: s.cur[2]+=d

src=open(sys.argv[1],encoding='utf-8').read()
src=src[src.index('<body>'):]
src=re.sub(r'<span class="ps">[^<]*</span>', '', src)  # 물리명 검색용 투명 사본(렌더러 pn, 2026-12-03)은 엑셀에 넣지 않는다
p=P(); p.feed(src)

# 스타일: 0 기본(줄바꿈, 위 정렬) 1 머리행 2 제목 3 컬럼 그룹 4 코드 값 5 공통 컬럼 6 확인 필요 7 테이블 그룹 8 부제 9 정보 키
STYLES='''<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<fonts count="5"><font><sz val="10"/><name val="맑은 고딕"/></font><font><b/><sz val="10"/><name val="맑은 고딕"/></font><font><b/><sz val="14"/><color rgb="FF1F4E79"/><name val="맑은 고딕"/></font><font><sz val="10"/><color rgb="FF777777"/><name val="맑은 고딕"/></font><font><b/><sz val="12"/><color rgb="FF1F4E79"/><name val="맑은 고딕"/></font></fonts>
<fills count="7"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FFEDF0F4"/></patternFill></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FFE7F4EA"/></patternFill></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FFF7F9FB"/></patternFill></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FFFFF4E5"/></patternFill></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FFF2F2F2"/></patternFill></fill></fills>
<borders count="2"><border/><border><left style="thin"><color rgb="FFC9CED6"/></left><right style="thin"><color rgb="FFC9CED6"/></right><top style="thin"><color rgb="FFC9CED6"/></top><bottom style="thin"><color rgb="FFC9CED6"/></bottom></border></borders>
<cellStyleXfs count="1"><xf/></cellStyleXfs>
<cellXfs count="10">
<xf fontId="0" fillId="0" borderId="1" applyBorder="1" applyAlignment="1"><alignment wrapText="1" vertical="top"/></xf>
<xf fontId="1" fillId="2" borderId="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment wrapText="1" vertical="center" horizontal="center"/></xf>
<xf fontId="2" fillId="0" borderId="0" applyFont="1"/>
<xf fontId="1" fillId="3" borderId="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment wrapText="1" vertical="top"/></xf>
<xf fontId="0" fillId="4" borderId="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment wrapText="1" vertical="top"/></xf>
<xf fontId="3" fillId="6" borderId="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment wrapText="1" vertical="top"/></xf>
<xf fontId="0" fillId="5" borderId="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment wrapText="1" vertical="top"/></xf>
<xf fontId="4" fillId="0" borderId="0" applyFont="1"/>
<xf fontId="3" fillId="0" borderId="0" applyFont="1" applyAlignment="1"><alignment wrapText="1" vertical="top"/></xf>
<xf fontId="1" fillId="2" borderId="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment wrapText="1" vertical="top"/></xf>
</cellXfs></styleSheet>'''

def colL(i):
    s=''
    while True:
        i,r=divmod(i,26); s=chr(65+r)+s
        if i==0: return s
        i-=1
P1='--p1' in sys.argv  # 1차 정의서(colspec_p1.py): 설명 열 없음, 확인 필요 시트 없음
NCOL=10 if P1 else 11
class Sheet:
    def __init__(s,name): s.name=name; s.rows=[]; s.merges=[]
    def add(s, cells, style=0):
        # cells: [(text, span, style or None)]
        r=len(s.rows)+1; out=[]; c=1
        for t,sp,st in cells:
            out.append((c,t,st if st is not None else style))
            if sp>1: s.merges.append(f'{colL(c-1)}{r}:{colL(min(c+sp-1,NCOL)-1)}{r}')
            for k in range(1,sp): out.append((c+k,'',st if st is not None else style))
            c+=sp
        s.rows.append(out)
    def line(s, text, style=8):
        s.add([(text, NCOL, style)])
    def blank(s): s.rows.append([])
def clean(t):
    t=html.unescape(t).replace('​','')
    t=re.sub(r'[ \t]+',' ',t); t='\n'.join(x.strip() for x in t.split('\n')).strip()
    return t
def rowstyle(cls, ishead):
    if ishead: return 1
    return {'grp':3,'cv':4,'sys':5,'cf':6,'rv':4}.get(cls.split()[0] if cls else '', 0)

sheets=[]; cur=Sheet('목차'); sheets.append(cur); mode='toc'; group=''
W_TABLE=[9,36,56,20,6,22,30,6,8,14] if P1 else [9,30,34,14,6,11,16,70,6,12,14]
def put_table(sh, tbl):
    for r in tbl['rows']:
        head=all(c['tag']=='th' for c in r['cells'])
        st=rowstyle(r['class'], head)
        cells=[]
        n=len(r['cells'])
        for ci,c in enumerate(r['cells']):
            txt=clean(c['text']).replace('☑','✓').replace('☐','')
            sp=c['span']
            # 마지막 칸이 남은 열을 채우게 (정보 표 2칸, 짧은 표)
            if any(b for _,b in c['segs']):
                bt=clean(''.join(t for t,b in c['segs'] if b)); rest=txt[len(bt):].lstrip('\n') if txt.startswith(bt) else None
                if rest is not None: txt=('RICH', bt, rest)
            cells.append((txt, sp, None))
        used=sum(sp for _,sp,_ in cells)
        if tbl['class']=='info' and n==2:
            cells=[(cells[0][0],2,9),(cells[1][0],NCOL-2,None)]
        elif used<NCOL and n<=7 and not head and r['class'].split()[:1]!=['cv']:
            pass
        sh.add(cells, st)
for b in p.blocks:
    if b[0]=='table':
        put_table(cur, b[1]); cur.blank(); continue
    tag,cls,text=b
    text=clean(text)
    if tag=='h2' and text.startswith('확인이 필요한 사항'):
        cur=Sheet('확인 필요·정책값'); sheets.append(cur); cur.add([(text,NCOL,7)]); continue
    if tag=='h2' and 'g' in cls.split():
        group=text; continue
    m=re.match(r'^(\d+)\. ([A-Z]{2,4}_[A-Z0-9_]+)$', text)
    if tag=='h2' and m:
        cur=Sheet(f'{m.group(1)} {m.group(2)}'[:31]); sheets.append(cur)
        cur.add([(text,NCOL,2)])
        if group: cur.line('테이블 그룹: '+group)
        continue
    if tag=='h1': cur.add([(text,NCOL,2)]); continue
    if tag in ('h2','h3'): cur.add([(text,NCOL,7)]); continue
    cur.line(text, 8 if tag=='div' and cls=='meta' else 0)

def _w(t):
    return sum(2 if ord(ch) > 0x2e80 else 1 for ch in t)
def row_height(row, widths, merges_by_start):
    lines = 1
    for c, t, st in row:
        if not t: continue
        if isinstance(t, tuple): t = t[1] + '\n' + t[2]
        span = merges_by_start.get(c, 1)
        width = sum(widths[c - 1 + k] for k in range(span) if c - 1 + k < len(widths)) * 1.1
        n = sum(max(1, -(-_w(seg) // max(int(width), 1))) for seg in t.split('\n'))
        lines = max(lines, n)
    return min(409, 14 * lines + 2)
def sheet_xml(sh, widths):
    x=['<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">']
    x.append('<cols>'+''.join(f'<col min="{i}" max="{i}" width="{w}" customWidth="1"/>' for i,w in enumerate(widths,1))+'</cols><sheetData>')
    import re as _re
    mstart = {}
    for m in sh.merges:
        a_, r_, b_, _ = _re.match(r'([A-Z]+)(\d+):([A-Z]+)(\d+)', m).groups()
        mstart[(int(r_), ord(a_) - 64)] = ord(b_) - ord(a_) + 1
    for ri,row in enumerate(sh.rows,1):
        h = row_height(row, widths, {c: sp for (r, c), sp in mstart.items() if r == ri}) if row else 14
        x.append(f'<row r="{ri}" ht="{h}" customHeight="1">')
        for c,t,st in row:
            ref=f'{colL(c-1)}{ri}'
            if isinstance(t, tuple):
                _, bt, rest = t
                runs = f'<r><rPr><b/><sz val="10"/><rFont val="맑은 고딕"/></rPr><t xml:space="preserve">{escape(bt)}</t></r>'
                if rest: runs += f'<r><rPr><sz val="10"/><rFont val="맑은 고딕"/></rPr><t xml:space="preserve">{escape(chr(10) + rest)}</t></r>'
                x.append(f'<c r="{ref}" s="{st}" t="inlineStr"><is>{runs}</is></c>')
            elif t=='' : x.append(f'<c r="{ref}" s="{st}"/>')
            else: x.append(f'<c r="{ref}" s="{st}" t="inlineStr"><is><t xml:space="preserve">{escape(t)}</t></is></c>')
        x.append('</row>')
    x.append('</sheetData>')
    if sh.merges: x.append(f'<mergeCells count="{len(sh.merges)}">'+''.join(f'<mergeCell ref="{m}"/>' for m in sh.merges)+'</mergeCells>')
    x.append('<pageSetup orientation="landscape" paperSize="9"/></worksheet>')
    return ''.join(x)

out=sys.argv[2]
with zipfile.ZipFile(out,'w',zipfile.ZIP_DEFLATED) as z:
    z.writestr('[Content_Types].xml','<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>'
               +''.join(f'<Override PartName="/xl/worksheets/sheet{i}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>' for i in range(1,len(sheets)+1))+'</Types>')
    z.writestr('_rels/.rels','<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>')
    z.writestr('xl/workbook.xml','<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>'
               +''.join(f'<sheet name="{escape(s.name)}" sheetId="{i}" r:id="rId{i}"/>' for i,s in enumerate(sheets,1))+'</sheets></workbook>')
    z.writestr('xl/_rels/workbook.xml.rels','<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
               +''.join(f'<Relationship Id="rId{i}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet{i}.xml"/>' for i in range(1,len(sheets)+1))
               +f'<Relationship Id="rId{len(sheets)+1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>')
    z.writestr('xl/styles.xml',STYLES)
    for i,s in enumerate(sheets,1):
        w=W_TABLE if i>(1 if P1 else 2) else [9,44,60,12,12,12,10,10,10,10] if P1 else [9,30,34,40,14,14,14,30,8,12,14]
        z.writestr(f'xl/worksheets/sheet{i}.xml', sheet_xml(s,w))
print(len(sheets), sum(len(s.rows) for s in sheets))
