"""모델마다 말 x 상품의 점수를 적는다: measure.py <결과.json> <이름=model.onnx>... (토크나이저는 bge-m3의 것)"""
import hashlib, json, pathlib, re, sys, time
import numpy as np, onnxruntime as ort
from tokenizers import Tokenizer
here = pathlib.Path(__file__).parent
J = lambda n: json.loads((here / n).read_text(encoding='utf-8'))
docs, wishes = J('docs.json'), list(J('wishes.json').values()) + J('none.json')
wishes = list(dict.fromkeys(wishes))
cpu = open('/proc/cpuinfo').read(); flags = re.search(r'flags\s*:(.*)', cpu)[1].split()
out = dict(cpu=re.search(r'model name\s*:\s*(.*)', cpu)[1], flags=[f for f in ('avx2', 'avx512f', 'avx512_vnni', 'avx_vnni') if f in flags], ort=ort.__version__, wishes=wishes, docs=[d['no'] for d in docs], models={})
tok = Tokenizer.from_file(sys.argv[2]); tok.enable_truncation(512); tok.no_padding()
for a in sys.argv[3:]:
    name, path = a.split('=', 1)
    o = ort.SessionOptions(); o.intra_op_num_threads = 2; o.inter_op_num_threads = 1
    s = ort.InferenceSession(path, o, providers=['CPUExecutionProvider'])
    names = {i.name for i in s.get_inputs()}; last = [x.name for x in s.get_outputs()]
    pick = 'sentence_embedding' if 'sentence_embedding' in last else sys.exit(f'{name}: 출력 {last}')
    def vec(t):
        e = tok.encode(t); f = {'input_ids': [e.ids], 'attention_mask': [e.attention_mask], 'token_type_ids': [e.type_ids]}
        v = s.run([pick], {k: np.array(x, dtype=np.int64) for k, x in f.items() if k in names})[0][0].astype(np.float64); return v / np.linalg.norm(v)
    t = time.time(); D = np.stack([vec(d['text']) for d in docs]); t1 = time.time(); Q = np.stack([vec(w) for w in wishes]); t2 = time.time()
    again = np.stack([vec(w) for w in wishes[:5]])
    out['models'][name] = dict(sha=hashlib.sha256(np.round(D, 7).tobytes()).hexdigest()[:16], same_twice=bool((again == Q[:5]).all()), doc_ms=round((t1 - t) * 1000 / len(docs), 1), wish_ms=round((t2 - t1) * 1000 / len(wishes), 1), scores=[[round(float(x), 7) for x in r] for r in Q @ D.T])
    print(name, out['cpu'], out['flags'], {k: v for k, v in out['models'][name].items() if k != 'scores'}, flush=True)
json.dump(out, open(sys.argv[1], 'w'))
