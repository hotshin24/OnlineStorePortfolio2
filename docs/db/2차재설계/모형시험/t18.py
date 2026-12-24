"""결제 완료 때 장바구니 행 지우기: 주문한 뒤 다시 담은 상품이 사라지는지"""
import random
random.seed(18);lost={'지금':0,'시각 비교':0};left={'지금':0,'시각 비교':0};again=0
for _ in range(100000):
    order=0;pay=random.choice([1,2,3,30,600,1400])     # 분. 가상계좌는 몇 시간 뒤 입금
    re=random.uniform(0,pay) if random.random()<.03 else None   # 결제가 끝나기 전에 같은 옵션을 또 담음
    last=re if re is not None else -5; again+=re is not None
    for k in lost:
        delete=True if k=='지금' else last<=order
        if re is not None and delete: lost[k]+=1
        if re is None and not delete: left[k]+=1
print('다시 담은',again,'건 중 사라짐',lost,'/ 산 상품이 남음',left)
