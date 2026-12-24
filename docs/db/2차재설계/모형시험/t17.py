"""계정 병합과 결제의 잠금 순서. 잠금은 배타만, 가능한 끼어들기를 모두 따라가 서로 기다리는 경우를 셈"""
from functools import lru_cache
def explore(A,B):
    seen=set();dead=0;done=0
    def held(p,i): return set(p[:i])
    st=[(0,0)]
    while st:
        a,b=st.pop()
        if (a,b) in seen: continue
        seen.add((a,b))
        ha=held(A,a) if a<len(A) else set(); hb=held(B,b) if b<len(B) else set()   # 끝나면 모두 놓음
        nx=[]
        if a<len(A) and A[a] not in hb: nx.append((a+1,b))
        if b<len(B) and B[b] not in ha: nx.append((a,b+1))
        if not nx:
            if a==len(A) and b==len(B): done+=1
            else: dead+=1
        st+=nx
    return dead,done
pay=['주문7','결제7','회원1','적립금']
print('회원 먼저 병합 × 결제: 서로 기다림',explore(['회원1','회원2','주문7','적립금'],pay)[0])
print('주문 먼저 병합 × 결제: 서로 기다림',explore(['주문7','회원1','회원2','적립금'],pay)[0])
print('주문 먼저 병합 × 새 주문(회원, 재고): 서로 기다림',explore(['주문7','회원1','회원2','적립금'],['회원1','재고'])[0])
