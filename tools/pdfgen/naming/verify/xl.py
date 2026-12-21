import zipfile,re,html
def sheets(p):
    z=zipfile.ZipFile(p); wb=z.read('xl/workbook.xml').decode()
    names=re.findall(r'<sheet name="([^"]+)"',wb)
    ss=[]
    if 'xl/sharedStrings.xml' in z.namelist():
        ss=[html.unescape(re.sub('<[^>]+>','',s)) for s in re.findall(r'<si>(.*?)</si>',z.read('xl/sharedStrings.xml').decode(),re.S)]
    out={}
    for i,n in enumerate(names,1):
        x=z.read(f'xl/worksheets/sheet{i}.xml').decode(); rows=[]
        for r in re.findall(r'<row[^>]*>(.*?)</row>',x,re.S):
            cells=[]
            for c in re.finditer(r'<c ([^>]*?)(?:/>|>(.*?)</c>)',r,re.S):
                a,b=c.group(1),c.group(2) or ''
                ref=re.search(r'r="([A-Z]+)',a).group(1); t=re.search(r't="(\w+)"',a)
                if t and t.group(1)=='s': v=ss[int(re.search(r'<v>(.*?)</v>',b).group(1))]
                elif t and t.group(1)=='inlineStr': v=html.unescape(re.sub('<[^>]+>','',b))
                else: m=re.search(r'<v>(.*?)</v>',b); v=m.group(1) if m else ''
                cells.append((ref,v))
            rows.append(dict(cells))
        out[n]=rows
    return out
