"""제재 캐시: 시작 예정과 만료를 배치 없이 맞게 판단하는지"""
import random
random.seed(3)
def valid(S,t): return any(b<=t<e for b,e in S)
def nxt(S,t):
    v=[x for b,e in S for x in(b,e) if x>t]; return min(v) if v else 10**9
wrong_old=wrong_new=recalc=n=0
for _ in range(5000):
    S=[];cache=False;at=10**9;c2=False
    for t in range(200):
        if random.random()<.03: S.append((t+random.choice([0,0,7,20]),t+random.randint(21,60)));cache=valid(S,t);c2=cache;at=nxt(S,t)
        if S and random.random()<.01: S.pop(random.randrange(len(S)));cache=valid(S,t);c2=cache;at=nxt(S,t)
        if t%24==0: cache=valid(S,t)                       # 지금: 하루 한 번 배치
        if t>=at: c2=valid(S,t);at=nxt(S,t);recalc+=1       # 다음 변경 시각이 지났을 때만 다시 계산
        n+=1;wrong_old+=cache!=valid(S,t);wrong_new+=c2!=valid(S,t)
print('제재 캐시 확인',n,'하루 한 번 배치 틀림',wrong_old,'다음 변경 시각 사용 틀림',wrong_new,'다시 계산',recalc)
