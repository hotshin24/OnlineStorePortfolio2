# 정책 키 전체 교차 검증 (구현 결정 IM-966 B). DB 없이 1초 안에 끝난다.
#   시드(ddl/codes.py가 만드는 정책 그룹 값) ↔ 앱 PolicyKey ↔ 프로시저 SYS_POLICY_TEXT·SYS_POLICY_INT ↔ 뒤 차수에 쓰는 키 목록(util/policy_keys_later.tsv)
# 두 종류로 나눠 돌려준다.
#   errors  시드·설계 원본 쪽 잘못 (ddl/verify.py가 실패로 셈):
#           뒤 차수 목록의 키가 시드에 없음 / 뒤 차수 목록의 키를 화면에서 고칠 수 있음 (구현 IM-965 A, IM-992 A) / 뒤 차수 목록의 키를 이미 앱·프로시저가 읽음 / 앱·프로시저가 읽는 키가 시드에 없음 / 단위가 앱이 기대하는 것과 다름
#           / 프로시저가 정수로 읽는 값이 정수가 아님 / 화면에서 고칠 수 있는 값에 허용 최소나 최대가 없음 / 화면 수정 여부가 policy_range.py와 다름
#   unread  시드에는 있는데 아무도 읽지 않고 뒤 차수 목록에도 없는 키 (앱 구현을 기다리는 것. verify.py는 경고, 혼자 실행하면 실패)
#           PolicyKey에 이름만 있고 쓰는 코드가 없는 것도 여기에 넣는다
# 사용: python3 tools/pdfgen/ddl/policy_check.py [백엔드가 있는 저장소 폴더]   (문제가 있으면 종료 코드 1)
import os, re, sys, glob
HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(HERE)))
sys.path.insert(0, HERE)
import codes as CODES
PR = CODES.PR


def app_keys(root):
    """{(그룹, 키): (열거 상수, 단위, 쓰는 파일 수)}"""
    java = os.path.join(root, 'backend', 'src', 'main', 'java')
    src = open(os.path.join(java, 'com', 'shop', 'common', 'code', 'PolicyKey.java'), encoding='utf-8').read()
    body = re.sub(r'/\*.*?\*/|//[^\n]*', '', src[src.index('enum PolicyKey'):], flags=re.S)
    found = re.findall(r'\b([A-Z][A-Z0-9_]*)\("(\w+)",\s*"(\w+)",\s*(?:"(\w+)"|null)\)', body)
    # 읽지 못한 상수가 있으면 조용히 빠지므로 개수를 맞춘다
    n = len(re.findall(r'^\s*[A-Z][A-Z0-9_]*\(', body[:body.index(';')], re.M))
    assert n == len(found), f'PolicyKey 상수 {n}개 중 {len(found)}개만 읽음'
    used = {}
    for f in glob.glob(os.path.join(java, '**', '*.java'), recursive=True):
        if os.path.basename(f) == 'PolicyKey.java' or os.path.basename(f).startswith('._'): continue
        for c in set(re.findall(r'\bPolicyKey\.([A-Z][A-Z0-9_]*)', open(f, encoding='utf-8').read())): used[c] = used.get(c, 0) + 1
    out = {}
    for c, g, k, u in found:
        assert (g, k) not in out, f'PolicyKey 중복 {g}.{k}'
        out[(g, k)] = (c, u or None, used.get(c, 0))
    return out


def proc_keys(root, below=None):
    """{(그룹, 키): {'INT'·'TEXT'}} — 손으로 쓴 프로시저 파일의 호출. below를 주면 그 번호보다 앞의 파일만"""
    out = {}
    for f in sorted(glob.glob(os.path.join(root, 'db', 'migration', 'V*.sql'))):
        if below and int(re.match(r'V(\d+)', os.path.basename(f)).group(1)) >= below: continue
        sql = re.sub(r'^\s*--[^\n]*', '', open(f, encoding='utf-8').read(), flags=re.M)
        calls = re.findall(r'CALL\s+SYS_POLICY_(TEXT|INT)\s*\(([^)]*)\)', sql)
        for kind, args in calls:
            m = re.match(r"\s*'(\w+)'\s*,\s*'(\w+)'\s*,", args)
            if m: out.setdefault((m.group(1), m.group(2)), set()).add(kind)
            elif args.replace(' ', '') == 'v_group,v_key,v_keep':  # V34·V53: 표마다 돌며 v_key = ELT(i, …), v_group = IF(i = n, 가, 나) 또는 CASE i WHEN n THEN 가 … ELSE 나 END
                keys = [x.strip().strip("'") for x in re.search(r'v_key = ELT\(i, ([^)]*)\)', sql).group(1).split(',')]
                one = re.search(r"v_group = IF\(i = (\d+), '(\w+)', '(\w+)'\)", sql)
                many = re.search(r"v_group = CASE i ((?:WHEN \d+ THEN '\w+' )+)ELSE '(\w+)' END", sql)
                assert one or many, f'{os.path.basename(f)}: v_group을 정하는 식을 읽지 못함'
                by = {int(one.group(1)): one.group(2)} if one else {int(a): b for a, b in re.findall(r"WHEN (\d+) THEN '(\w+)'", many.group(1))}
                rest = one.group(3) if one else many.group(2)
                for i, k in enumerate(keys, 1):
                    if k != 'NULL': out.setdefault((by.get(i, rest), k), set()).add(kind)   # NULL이면 정책값을 읽지 않는 표
            else: assert args.replace(' ', '') == 'p_group,p_code,v_text', f'{os.path.basename(f)}: 키를 알 수 없는 호출 {args}'  # SYS_POLICY_INT 안의 전달
    return out


def check(groups, root=ROOT, below=None):
    """groups: codes.collect()의 그룹 목록. (errors, unread, 요약) 을 돌려준다"""
    rows = {(g['gc'], v['cd']): v for g in groups for v in g['vals']}
    seed = {k: v for k, v in rows.items() if k[0] in CODES.POLICY}
    app, proc, later = app_keys(root), proc_keys(root, below), PR.later_keys()
    err, unread = [], []
    nm = lambda k: '.'.join(k)
    for k in later:
        if k not in seed: err.append(f'{nm(k)}: 뒤 차수 목록에 있는데 시드에 없음')
        if k in seed and seed[k]['edit'] != 'N': err.append(f'{nm(k)}: 1차에 읽지 않는 키인데 화면에서 고칠 수 있음')
        if k in app or k in proc: err.append(f'{nm(k)}: 이미 읽는 키인데 뒤 차수 목록에 남아 있음 (목록에서 지울 것)')
    for k, (c, unit, n) in app.items():
        if k not in rows: err.append(f'{nm(k)}: 앱 PolicyKey.{c}가 읽는데 시드에 없음'); continue
        if k in seed and rows[k]['attr'][1] != unit: err.append(f'{nm(k)}: 단위가 시드 {rows[k]["attr"][1]}, 앱 {unit}')
        if not n: unread.append(f'{nm(k)}: PolicyKey.{c}에 이름만 있고 쓰는 코드가 없음')
    for k, kinds in proc.items():
        if k not in rows: err.append(f'{nm(k)}: 프로시저가 읽는데 시드에 없음')
        elif 'INT' in kinds and not re.fullmatch(r'\d+', rows[k]['attr'][0] or ''): err.append(f'{nm(k)}: 프로시저가 정수로 읽는데 값이 {rows[k]["attr"][0]}')
    for k, v in seed.items():
        if v['edit'] != PR.edit_yn(*k): err.append(f'{nm(k)}: 화면 수정 여부 {v["edit"]}가 policy_range.py와 다름')
        if v['edit'] == 'Y' and (v['attr'][3] is None or v['attr'][4] is None): err.append(f'{nm(k)}: 화면에서 고칠 수 있는데 허용 최소·최대가 없음')
        if k not in app and k not in proc and k not in later: unread.append(f'{nm(k)}: 시드에 있는데 앱·프로시저가 읽지 않고 뒤 차수 목록에도 없음')
    return err, unread, f'시드 정책값 {len(seed)}개 (앱 {len(set(seed) & set(app))}, 프로시저 {len(set(seed) & set(proc))}, 뒤 차수 {len(set(seed) & set(later))}, 화면 수정 금지 {sum(v["edit"] == "N" for v in seed.values())})'


if __name__ == '__main__':
    root = os.path.abspath(sys.argv[1]) if len(sys.argv) > 1 else ROOT
    err, unread, head = check(CODES.collect()[0], root)
    print(head)
    for e in err: print('  [오류]', e)
    for e in unread: print('  [읽는 곳 없음]', e)
    print(f'오류 {len(err)}, 읽는 곳 없음 {len(unread)}')
    sys.exit(1 if err or unread else 0)
