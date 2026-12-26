import random, collections
# 월말 상태로 세는 셈(ItemCostMapper.findTransit)이 자리 규칙과 같은지 섞어서 확인한다. 서버를 부르지 않는다. python3 slot_check.py
# 한 벌마다 자리. 자리를 채운 상자가 돌아오거나 사라졌는데 다른 상자가 나가 있으면 그 상자가 자리를 이어받는다(inherit=True)
def run(seed, inherit):
    r=random.Random(seed); n=r.randint(1,3); U=[dict(s='idle',b=[]) for _ in range(n)]
    wh=sold=other=it=0; R=C=0; neg=False; shortage=0
    out=[]
    for _ in range(25):
        u=r.choice(U); live=[b for b in u['b'] if b['st']=='out']; e=r.choice(['leave','deliver','back','lose','revert','return','lossrefund','found'])
        def vacate():
            nonlocal it,other
            rest=[b for b in u['b'] if b['st']=='out']
            if inherit and rest: rest[0]['slot']=True; other-=1   # 기타로 셌던 상자가 자리를 맡음
            else: it-=1; u['s']='idle'
        if e=='leave' and u['s']!='closed' and len(u['b'])<4:
            f=u['s']=='idle'; wh-=1; u['b'].append(dict(st='out',slot=f,first=not u['b']))
            if f: it+=1; u['s']='way'
            else: other+=1
        elif e=='deliver' and live and u['s']!='rev' and u['s']!='closed':   # 나가 있는 아무 상자나 배송 완료될 수 있다
            sold+=1; it-=1; u['s']='rev'; [b.update(slot=False) for b in u['b']]
        elif e=='back' and live:
            b=r.choice(live); b['st']='xback' if u['s'] in('rev','closed') else 'back'; wh+=1
            if b['slot'] and u['s']=='way': b['slot']=False; vacate()
            else: other-=1
        elif e=='lose' and u['s']=='way' and live:
            b=[x for x in live if x['slot']]
            if b: b[0]['st']='lost'; b[0]['slot']=False; other+=1; vacate()
        elif e=='revert' and u['s']=='rev' and live: sold-=1; it+=1; u['s']='way'; live[0]['slot']=True
        elif e=='return' and u['s']=='rev' and live: live[0]['st']='back'; wh+=1; sold-=1; R+=1; u['s']='closed'
        elif e=='lossrefund' and u['s']=='rev' and live: live[0]['st']='lost'; sold-=1; other+=1; R+=1; u['s']='closed'
        elif e=='found':
            l=[b for b in u['b'] if b['st']=='lost']
            if l: l[0]['st']='back'; wh+=1; other-=1
        if it<0: neg=True; break
        assert wh==(-sold-other)-it
        S=sum(1 for x in U if x['b']); L=sum(b['st'] in('out','xback') for x in U for b in x['b']); E=sum(max(0,len(x['b'])-1) for x in U); gone=sum(b['st'] not in('out','xback') for x in U for b in x['b'])
        T=max(0,min(S-R-sold, L-sold)); amb = n>1 and E>0 and gone>R and S-R-sold>0
        amb2= n>1 and E>0 and S-R-sold>0 and (sold+R>0 or gone>0)
        out.append((T==it,amb,amb2,n))
    return neg,out
for inh in (False,True):
    c=collections.Counter(); neg=0
    for s in range(60000):
        g,o=run(s,inh); neg+=g
        for ok,a,a2,n in o: c[(ok,a2)]+=1
    print('이어받기',inh,'음수가 된 주문',neg,'/60000', dict(c))
