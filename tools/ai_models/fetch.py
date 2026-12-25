"""서버 안에서 도는 모델 파일을 받는다: python3 tools/ai_models/fetch.py <둘 폴더> <이름>...
받을 것과 지문은 backend/src/main/resources/ai/local-models.tsv 하나에서 읽는다. 지문이 다르면 지우고 멈춘다. 이미 있고 지문이 맞으면 다시 받지 않는다."""
import hashlib, pathlib, sys, urllib.request

LIST = pathlib.Path(__file__).resolve().parents[2] / 'backend/src/main/resources/ai/local-models.tsv'
ROWS = [l.split('\t') for l in LIST.read_text(encoding='utf-8').splitlines() if l and not l.startswith('#')]

def sha(p):
    with open(p, 'rb') as f: return hashlib.file_digest(f, 'sha256').hexdigest() if hasattr(hashlib, 'file_digest') else _sha(f)

def _sha(f):
    h = hashlib.sha256()
    for b in iter(lambda: f.read(1 << 20), b''): h.update(b)
    return h.hexdigest()

def fetch(root, name):
    rows = [r for r in ROWS if r[0] == name]
    if not rows: sys.exit(f'목록에 없는 모델: {name}')
    for _, file, repo, rev, path, want, size, _ in rows:
        to = pathlib.Path(root) / name / file
        if to.exists() and sha(to) == want: print('있음', to); continue
        to.parent.mkdir(parents=True, exist_ok=True)
        part = to.with_name(to.name + '.part')
        with urllib.request.urlopen(f'https://huggingface.co/{repo}/resolve/{rev}/{path}', timeout=60) as r, open(part, 'wb') as w:
            for b in iter(lambda: r.read(1 << 20), b''): w.write(b)
        got = sha(part)
        if got != want: part.unlink(); sys.exit(f'지문이 다름: {name}/{file} {got}')
        part.replace(to); print('받음', to, size)

if __name__ == '__main__':
    if len(sys.argv) < 3: sys.exit(__doc__)
    for n in sys.argv[2:]: fetch(sys.argv[1], n)
