# 23번: 주문 상품 하나(같은 SKU q벌)로 센다. 벌은 서로 바꿔 쓸 수 있고, 매출은 필요한 수량이 다 왔을 때 한꺼번에 생긴다(1차 판정과 같음)
# 참값 = 매출이 없을 때 min(아직 줄 벌 가운데 떠난 적 있는 수, 고객 쪽에 나가 있는 상자의 벌 수)
import random, collections
def run(seed, double, st):
    r=random.Random(seed); q=r.randint(1,4); first=total=back=lost=ret=sold=0; out=0; closed=0; lostwait=0
    for _ in range(40):
        e=r.choice(['leave','leave','deliver','back','lose','revert','return','refundlost','refundmissing','swapback'])
        need=q-closed
        if e=='leave' and need and total<q+4:
            k=r.randint(1,2); k=min(k,q-first) if first<q else 1
            total+=k; out+=k; first=min(q,first+k)
        elif e=='deliver' and not sold and need and out>=need and first==q: sold=need
        elif e=='back' and out and (not sold or out>need): out-=1; back+=1
        elif e=='lose' and out and not sold: out-=1; lost+=1; lostwait+=1
        elif e=='swapback' and sold and out: out-=1; back+=1
        elif e=='revert' and sold: sold=0
        elif e=='return' and sold and out: out-=1; closed+=1; ret+=1; sold-=1
        elif e=='refundlost' and not sold and lostwait and need: lostwait-=1; closed+=1; ret+=1; lost-=0 if double else 1   # 분실로 센 벌을 환불. double이면 양쪽에 남음
        elif e=='refundmissing' and not sold and out and need and first==q: out-=1; closed+=1; ret+=1
        true=0 if sold else min(first-closed, out)
        f=max(0,min(first-ret-sold,total-back-lost-ret-sold))
        k='같음' if f==true else '다름'
        st[k]+=1
        if k=='다름' and (st.get('예') is None or total<st['예'][1]['total']): st['예']=(seed,dict(q=q,first=first,total=total,back=back,lost=lost,ret=ret,sold=sold,out=out,식=f,참=true),e)
for d in (False,True):
    st=collections.Counter()
    for s in range(60000): run(s,d,st)
    print('분실과 환불에 두 번 셈' if d else '한 번만 셈', dict(st))
