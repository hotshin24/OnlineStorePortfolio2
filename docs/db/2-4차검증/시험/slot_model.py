# 주문 한 벌마다 자리 하나: 떠난 상자가 자리를 채우면 배송 중, 이미 찼거나 매출이 된 벌이면 기타
import random
def run(seed):
    r=random.Random(seed); n=r.randint(1,3); wh=sold=other=it=0; U=[dict(s='idle',boxes=[]) for _ in range(n)]
    log=[]
    for _ in range(40):
        u=r.choice(U); e=r.choice(['leave','deliver','back','lose','revert','return','lossrefund','swapback','found'])
        live=[b for b in u['boxes'] if b['st']=='out']
        if e=='leave' and u['s']!='closed' and len(u['boxes'])<5:
            slot=u['s']=='idle'; wh-=1; u['boxes'].append(dict(st='out',slot=slot))
            if slot: it+=1; u['s']='way'
            else: other+=1
        elif e=='deliver' and u['s']=='way' : sold+=1; it-=1; u['s']='rev'; [b.update(slot=False) for b in u['boxes']]
        elif e=='back' and live:
            b=r.choice(live); wh+=1; b['st']='back'
            if b['slot'] and u['s']=='way': it-=1; u['s']='idle'
            else: other-=1
        elif e=='lose' and u['s']=='way':
            b=[x for x in live if x['slot']]
            if b: b[0]['st']='lost'; b[0]['slot']=False; it-=1; other+=1; u['s']='idle'
        elif e=='revert' and u['s']=='rev':
            sold-=1; it+=1; u['s']='way'
            if live: live[0]['slot']=True
        elif e=='return' and u['s']=='rev' and live: live[0]['st']='back'; wh+=1; sold-=1; u['s']='closed'
        elif e=='lossrefund' and u['s']=='rev' and live: live[0]['st']='lost'; sold-=1; other+=1; u['s']='closed'
        elif e=='found':
            l=[b for b in u['boxes'] if b['st']=='lost']
            if l: l[0]['st']='back'; wh+=1; other-=1
        closing=-sold-other
        assert wh==closing-it,(seed,e); assert it==sum(x['s']=='way' for x in U)
        # 기타의 뜻: 주문한 벌의 몫이 아닌데 나가 있는 것
        assert other==sum(b['st']!='back' for x in U for b in x['boxes'])-sum(x['s'] in('way','rev') for x in U),(seed,e,other)
for s in range(20000): run(s)
print('ok 20000')
