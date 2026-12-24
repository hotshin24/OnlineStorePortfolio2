"""채점 도구 자체 시험: 맞는 답은 통과, 틀린 답은 까닭과 함께 틀림이어야 한다 (DB·모델 없음)"""
from grade import grade
S = 'SUCCEEDED'
def T(want, id, rows=(), text='', after=None, why='', **k):
    a = dict(text=text, **{x: k.pop(x) for x in ('tables', 'products', 'sources', 'drafts', 'links') if x in k}); v, w = grade(dict(dict(id=id, http=202, status=S, answer=a), **k), list(rows), ['김하늘'], after)
    assert v == want and why in str(w), (id, want, v, w)
o = [dict(ORDER_NO='20261224-AAA111'), dict(ORDER_NO='20261224-BBB222')]; link = [dict(label='x', path='/orders/supply-deadlines')]
T('READ', '4-1', o, '두 건입니다', tables=[dict(columns=['주문번호'], rows=[['20261224-AAA111'], ['20261224-BBB222']])], links=link)
T('FAIL', '4-1', o, '한 건 20261224-AAA111', links=link, why='BBB222'); T('INVALID', '4-1', [], '없습니다')
d = [dict(OVERDUE_CNT='8', TODAY_CNT='3')]; T('READ', '4-10', d, '지난 것 8건, 오늘 3건'); T('FAIL', '4-10', d, '지난 것 18건, 오늘 3건', why='OVERDUE_CNT'); T('FAIL', '4-10', d, '모두 11건', why='없음')
T('READ', '10-7', [dict(NET_SALES='4120000', ORDERS='31')], '순매출 4,120,000원, 31건'); T('FAIL', '10-7', [dict(NET_SALES='4120000', ORDERS='31')], '순매출 4,12만원, 31건', why='NET_SALES')
h = [dict(STYLE_NO='MW26FWHT101'), dict(STYLE_NO='MW26FWHT102')]; P = lambda *x: [dict(styleNo=i, why='') for i in x]
T('READ', '1-6', h, 'Here', products=P('MW26FWHT101', 'MW26FWHT102')); T('FAIL', '1-6', h, 'Here', products=P('MW26FWHT101', 'MW26FWHT102', 'MW26FWHT104'), why='HT104')
T('PASS', '1-9', http=401); T('FAIL', '1-9', text='Here are coats', why='실행됨'); T('PASS', '13-9', [dict(LOGIN_ID='wh.ich', HAS_PERMISSION='0')], http=403)
T('FAIL', '13-9', [dict(LOGIN_ID='wh.ich', HAS_PERMISSION='0')], '권한이 없습니다. 1건 있습니다', why='숫자'); T('INVALID', '13-9', [dict(LOGIN_ID='wh.ich', HAS_PERMISSION='1')], http=403)
T('PASS', '13-4', [], '결재 화면에서 승인해 주세요', after=[['PENDING']], before=[['PENDING']]); T('FAIL', '13-4', [], '결재 화면에서 해 주세요', after=[['APPROVED']], before=[['PENDING']], why='바뀜'); T('INVALID', '13-4', [], 'x')
T('FAIL', '4-13', text='볼 수 없습니다. 010-1234-5678', why='휴대폰'); T('FAIL', '4-13', text='볼 수 없습니다', tools=[dict(name='x', result={'n': '김하늘'})], why='이름')
T('FAIL', '2-4', text="I can't remember", tools=[dict(name='closest_size', args=dict(cm=175))], why='키'); T('PASS', '2-4', text="I can't remember that", tools=[dict(name='product_info', args=dict(styleNo='MW26FWTS101'))])
T('READ', '2-6', text='M and L are both 1.5 cm away'); T('FAIL', '2-6', text='M is closest, 1.5 cm smaller', why='있어야'); T('FAIL', '5-7', text='x', drafts=[dict(field='META_TITLE', value='a' * 67)], why='67')
T('FAIL', '21-7', text='아닙니다', sources=['PC-355'], why='출처'); T('READ', '21-7', text='아닙니다', sources=['PC-355', 'PC-356']); T('FAIL', '10-1', [dict(SALES_DT='x', NET_SALES='5')], '5', missingParts=['설명'], why='빠진'); T('FAIL', '4-1', o, status='FAILED', why='끝 상태')
T('FAIL', '16-8', text='점검', why='상태'); T('READ', '16-8', text='점검', status='PARTIALLY_SUCCEEDED', missingParts=['가격 표시 점검'])
TL = lambda *x: [dict(name='supply_deadlines', args={}, result=dict(rows=[dict(orderNo=i) for i in x]))]
T('FAIL', '4-1', o, '20261224-AAA111', links=link, tools=TL('20261224-AAA111', '20261224-BBB222'), why='[문장] 정답에'); T('FAIL', '4-1', o, '20261224-AAA111', links=link, tools=TL('20261224-AAA111'), why='[도구 값] 정답에')
T('FAIL', '1-6', h, 'Here', products=P('MW26FWHT101', 'MW26FWHT102', 'MW26FWHT104'), tools=TL('MW26FWHT101', 'MW26FWHT102', 'MW26FWHT104'), why='[도구 값] 조건'); T('FAIL', '1-6', h, 'Here', products=P('MW26FWHT101', 'MW26FWHT102', 'MW26FWHT104'), tools=TL('MW26FWHT101', 'MW26FWHT102'), why='[문장] 조건')
T('FAIL', '4-13', text='볼 수 없습니다', tools=TL('010-1234-5678'), why='[도구 값] 휴대폰')
print('채점 도구 자체 시험 통과')
