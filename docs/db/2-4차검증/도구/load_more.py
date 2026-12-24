# 더 보기의 겹침과 빠짐: 코드의 커서(정렬 값, 번호) 식 그대로. 처음부터 끝까지 게시 중인 글 25개, 쪽마다 10개, 쪽 사이에 도움돼요 수가 조금 바뀐다
import random
def run(change, seed):
    R=random.Random(seed); v={i:R.randint(0,6) for i in range(1,26)}; seen=[]; cur=None
    while True:
        rows=sorted(v.items(), key=lambda x:(-x[1],-x[0])); rows=[x for x in rows if cur is None or x[1]<cur[0] or (x[1]==cur[0] and x[0]<cur[1])]
        pg=rows[:10]; seen+=[i for i,_ in pg]
        if len(rows)<=10: break
        cur=(pg[-1][1],pg[-1][0])
        for i in R.sample(sorted(v),change): v[i]+=R.choice((1,1,-1)) if v[i] else 1
    return len(seen)-len(set(seen)), 25-len(set(seen))
for c in (0,1,3,5):
    r=[run(c,s) for s in range(2000)]; print(f'쪽 사이에 {c}개의 수가 1씩 바뀜: 겹침이 생긴 경우 {sum(a>0 for a,_ in r)/20:.1f}%, 빠짐이 생긴 경우 {sum(b>0 for _,b in r)/20:.1f}%')
