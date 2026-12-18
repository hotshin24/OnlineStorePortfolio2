"""백엔드 컨트롤러에서 API 목록을 읽는다 (경로, 메서드, 권한, 접속 기록, 인자, 주석)."""
import os, re

ROOT = os.path.join(os.path.dirname(__file__), '..', '..', '..', 'backend', 'src', 'main', 'java')
MAP = re.compile(r'@(Get|Post|Put|Delete|Patch|Request)Mapping\s*(\((.*?)\))?\s*$')


def _path(arg):
    if arg is None:
        return ''
    m = re.search(r'"([^"]*)"', arg)
    return m.group(1) if m else ''


def _javadoc(lines, i):
    """i 줄(첫 주석 줄 위치 탐색 시작) 위의 /** */ 또는 // 주석"""
    j = i - 1
    while j >= 0 and lines[j].strip().startswith('@'):
        j -= 1
    if j < 0:
        return ''
    s = lines[j].strip()
    if s.endswith('*/'):
        k = j
        while k >= 0 and '/**' not in lines[k] and '/*' not in lines[k]:
            k -= 1
        txt = ' '.join(l.strip().lstrip('/*').rstrip('*/').strip().lstrip('*').strip() for l in lines[k:j + 1])
        return re.sub(r'\s+', ' ', txt).strip()
    if s.startswith('//'):
        k = j
        while k > 0 and lines[k - 1].strip().startswith('//'):
            k -= 1
        return ' '.join(l.strip()[2:].strip() for l in lines[k:j + 1])
    return ''


def parse():
    out = []
    for d, _, fs in os.walk(ROOT):
        for f in sorted(fs):
            if not f.endswith('.java'):
                continue
            p = os.path.join(d, f)
            src = open(p, encoding='utf-8').read()
            if '@RestController' not in src:
                continue
            lines = src.split('\n')
            consts = {}
            for cm in re.finditer(r'static final String ([^;]*);', src):
                for nm, val in re.findall(r'(\w+)\s*=\s*"([^"]*)"', cm.group(1)):
                    consts[nm] = val
            base, cls_doc = '', ''
            for i, l in enumerate(lines):
                if re.match(r'\s*public (final )?class ', l):
                    for k in range(i - 1, -1, -1):
                        m = re.match(r'\s*@RequestMapping\s*\((.*)\)', lines[k])
                        if m:
                            base = _path(m.group(1))
                    cls_doc = _javadoc(lines, i)
                    cls_line = i
                    break
            i = cls_line
            while i < len(lines):
                l = lines[i].strip()
                m = MAP.match(l)
                if m and m.group(1) != 'Request':
                    start = i
                    while start > 0 and lines[start - 1].strip().startswith('@'):
                        start -= 1
                    ann = []
                    j = start
                    sig = ''
                    while j < len(lines):
                        s = lines[j].strip()
                        if s.startswith('@') and not sig:
                            ann.append(s)
                            j += 1
                            continue
                        sig += ' ' + s
                        if '{' in s:
                            break
                        j += 1
                    a = ' '.join(ann)
                    perm = re.search(r'@AdminPermission\(\s*menu\s*=\s*("?)(\w+)"?\s*,\s*action\s*=\s*"([^"]+)"', a)
                    if perm:
                        perm = (perm.group(2) if perm.group(1) else consts[perm.group(2)], perm.group(3))
                    pii = re.search(r'@PiiQuery\(([^)]*)\)', a)
                    name = re.search(r'\s(\w+)\s*\(', sig)
                    params = []
                    for pm in re.finditer(r'@(PathVariable|RequestParam|RequestHeader|RequestBody|RequestPart|ModelAttribute)(\([^)]*\))?\s+(?:@\w+(?:\([^)]*\))?\s+)*([\w<>,.? \[\]]+?)\s+(\w+)\s*[,)]', sig):
                        kind, opt, typ, nm = pm.groups()
                        hn = re.search(r'^\(\s*(?:value\s*=\s*|name\s*=\s*)?"([^"]+)"', opt or '')
                        if not hn and opt and 'HEADER' in opt:
                            hn = re.match(r'(.*)', 'Idempotency-Key' if 'REQUEST_KEY' in opt else 'X-Sales-Channel')
                        req = not (opt and ('required = false' in opt or 'defaultValue' in opt))
                        params.append((kind, hn.group(1) if hn else nm, typ.strip(), req))
                    out.append(dict(
                        file=os.path.relpath(p, ROOT), cls=f[:-5], cls_doc=cls_doc,
                        method=m.group(1).upper(), path=base + _path(m.group(3)),
                        perm=perm,
                        pii=pii.group(1) if pii else None,
                        name=name.group(1) if name else '',
                        doc=_javadoc(lines, start), params=params,
                        multipart='MULTIPART' in a))
                    i = j
                i += 1
    return out


if __name__ == '__main__':
    r = parse()
    print(len(r), 'no doc', sum(1 for x in r if not x['doc']))
    for x in r:
        print(x['method'], x['path'], x['perm'], x['pii'], x['name'], '|', x['doc'][:60])
