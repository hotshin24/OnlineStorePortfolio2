# 창고 4차: 운영자재 품목 (10번 2026-12-25). 사용자 승인 IC-601 A와 함께 쓰는 마스터. 칸 하나만 더한다.
_P4.by(T)['SCM_SUPPLY_ITEM']['cols'][-1][1].append(('ROW_VER', '행 버전', 'Row Version', 'BIGINT', 'N', '0', 'CK (0 이상)', '두 관리자가 함께 고칠 때 앞 사람 값이 사라지지 않게 저장마다 1 올린다 (IC-554 A와 같은 규칙).'))
P4_COUNT4 = {'SCM_SUPPLY_ITEM': 22}
assert _P4.count(_P4.by(T)['SCM_SUPPLY_ITEM']) == 22
