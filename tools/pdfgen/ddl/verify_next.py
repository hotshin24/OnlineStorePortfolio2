# 버리는 시험 브랜치 s15-dbtest에서만 쓴다: 적재 검증 → 실적 시험. 다른 시험이 이 모듈을 import하므로 본문은 직접 부를 때만 돈다
import os, subprocess, sys
from vn_orig import *
if __name__ == '__main__':
    H = os.path.dirname(os.path.abspath(__file__)); R = lambda *a: subprocess.run(a, env={k: v for k, v in os.environ.items() if k != 'GITHUB_ACTIONS'}).returncode   # 10년 삭제 시험이 같은 이름의 컨테이너를 다시 띄우므로 여기서는 건너뛴다
    a = R(sys.executable, os.path.join(H, 'vn_orig.py'), '--keep')
    print('==== 할인 실적 시험', flush=True); b = R('bash', os.path.join(H, 'next', 'test_prm_stat.sh'))
    sys.exit(1 if a or b else 0)
