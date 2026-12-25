"""장애 시험 도구의 결과 파일을 발표 화면이 읽는 모양으로 옮긴다. 값을 고치거나 채우지 않는다.
쓰는 법: python3 run_result.py <RACE|DUPLICATE|MODEL_DOWN|MODEL_STAGE> <결과 폴더> <media 폴더> [결과 파일 이름]   (이름이 없으면 가장 새 것)
"""
import glob, json, os, sys
from datetime import datetime

block, src, media = sys.argv[1:4]
f = f'{src}/{sys.argv[4]}' if len(sys.argv) > 4 else max(glob.glob(f'{src}/{block}_*.json'), key=os.path.getmtime)
d = json.load(open(f, encoding='utf-8'))
at = datetime.strptime(f'{datetime.now().year}_' + '_'.join(os.path.basename(f)[:-5].split('_')[-2:]), '%Y_%m%d_%H%M%S')
out = dict(at=int(at.timestamp() * 1000), source=os.path.basename(f))
if block == 'RACE':
    first = d['rounds'][0]; people = d['raw'][:first['buyers']]
    out['people'] = [dict(ok=bool(p['ok']), ms=p['steps'][1][3]) for p in people]      # steps[1]은 주문 만들기
    assert sum(p['ok'] for p in out['people']) == first['sold'], '사람마다의 답과 합계가 다름'
elif block == 'DUPLICATE':
    out['made'] = d['rounds'][0]['made']
elif block == 'MODEL_DOWN':
    arm = next(a for a in d['rounds'][0] if a['arm'] == 'silent')
    out['orders'] = [int(p['ok']) for p in d['raw'] if p['round'] == 0 and p['arm'] == 'silent'][-arm['n']:]
    assert sum(out['orders']) == arm['ok'], '주문마다의 답과 합계가 다름'
    out.update(perSec=arm['perSec'], aiSeconds=max(arm['aiSeconds']))
if block == 'MODEL_STAGE':
    # 발표의 차례를 이어서 돌린 결과: 되살린 뒤 다시 답했는지만 앞서 만든 down.js에 더한다
    p = f'{media}/run/down.js'; t = open(p).read(); old = json.loads(t[t.index('= {') + 2:t.rindex(';')]) if '= {' in t else {}
    assert all(r['steps'][1]['status'] != 'SUCCEEDED' and all(r['steps'][1]['orders']) for r in d['rounds']), '멈춘 동안의 결과가 다름'
    out = old | dict(recovered=all(r['steps'][2]['status'] == 'SUCCEEDED' for r in d['rounds']), recoveredSource=out['source'])
name = {'MODEL_STAGE': 'down', 'RACE': 'race', 'DUPLICATE': 'duplicate', 'MODEL_DOWN': 'down'}[block]
os.makedirs(f'{media}/run', exist_ok=True); p = f'{media}/run/{name}.js'
open(p + '.new', 'w').write(f'(window.RUN = window.RUN || {{}}).{name} = {json.dumps(out)};\n'); os.replace(p + '.new', p)
print(name, f, {k: v for k, v in out.items() if k not in ('people', 'orders')})
