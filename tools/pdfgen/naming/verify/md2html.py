import re,sys,html
src=open(sys.argv[1],encoding='utf-8').read().split('\n')
def inl(t):
    t=html.escape(t)
    t=re.sub(r'`([^`]+)`',lambda m:'<code>'+m.group(1)+'</code>',t)
    t=re.sub(r'\*\*([^*]+)\*\*',r'<b>\1</b>',t)
    return t
out=[];i=0;inlist=False
while i<len(src):
    l=src[i]
    if l.startswith('|') and i+1<len(src) and re.match(r'^\|[-:| ]+\|$',src[i+1]):
        if inlist: out.append('</ul>'); inlist=False
        hdr=[c.strip() for c in l.strip('|').split('|')]; i+=2; rows=[]
        while i<len(src) and src[i].startswith('|'):
            rows.append([c.strip() for c in src[i].strip('|').split('|')]); i+=1
        cell=lambda c: ('<td class="n">' if len(c)<=9 else '<td>')+inl(c)+'</td>'
        out.append('<table><thead><tr>'+''.join('<th>'+inl(c)+'</th>' for c in hdr)+'</tr></thead><tbody>'+''.join('<tr>'+''.join(cell(c) for c in r)+'</tr>' for r in rows)+'</tbody></table>'); continue
    m=re.match(r'^(#+) (.*)',l)
    if m:
        if inlist: out.append('</ul>'); inlist=False
        n=len(m.group(1)); out.append(f'<h{n}>'+inl(m.group(2))+f'</h{n}>')
    elif re.match(r'^\d+\. ',l) or l.startswith('- '):
        if not inlist: out.append('<ul>'); inlist=True
        out.append('<li>'+inl(re.sub(r'^- ','',l))+'</li>')
    elif l.strip()=='':
        if inlist: out.append('</ul>'); inlist=False
    else:
        if inlist: out.append('</ul>'); inlist=False
        out.append('<p>'+inl(l)+'</p>')
    i+=1
if inlist: out.append('</ul>')
css='''body{font-family:AppleGothic,sans-serif;font-size:10.5px;line-height:1.55;color:#222;margin:0}
h1{font-size:18px;font-weight:normal;border-bottom:2px solid #1f3a5f;padding-bottom:4px;color:#1f3a5f}
h2{font-size:14px;font-weight:normal;color:#1f3a5f;margin:16px 0 6px;border-left:4px solid #1f3a5f;padding-left:6px;break-after:avoid}
table{border-collapse:collapse;width:100%;margin:6px 0 10px;table-layout:auto}
thead{display:table-header-group} td.n{white-space:nowrap} th{white-space:nowrap;background:#1f3a5f;color:#fff;font-weight:normal;padding:3px 5px;text-align:left}
td{border:1px solid #ccd;padding:3px 5px;vertical-align:top;overflow-wrap:anywhere}
tr{break-inside:avoid} code{font-family:Monaco,monospace;font-size:9px;background:#f1f3f6;padding:0 2px;overflow-wrap:anywhere}
ul{margin:4px 0 8px 18px;padding:0} li{margin:2px 0} p{margin:4px 0}'''
open(sys.argv[2],'w',encoding='utf-8').write('<!DOCTYPE html><html lang="ko"><head><meta charset="utf-8"><title>1차 명명규칙 종료 보고</title><style>'+css+'</style></head><body>'+'\n'.join(out)+'</body></html>')
