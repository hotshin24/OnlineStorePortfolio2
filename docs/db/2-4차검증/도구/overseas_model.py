#!/usr/bin/env python3
"""해외 조달 확정판(10번 4214a4db)의 CHECK와 유일 키를 글 그대로 SQLite에 넣고, 막아야 하는 행이 막히는지 본다 (23번). 실제 MySQL이 아니다."""
import sqlite3
from decimal import Decimal as D, ROUND_HALF_UP
db = sqlite3.connect(':memory:')
db.executescript('''
CREATE TABLE cargo(no TEXT, declared TEXT, cleared TEXT, rate NUM, val INT, duty INT, vat INT, broker INT,
 CHECK(no IS NULL OR (declared IS NOT NULL AND rate IS NOT NULL AND val IS NOT NULL AND duty IS NOT NULL AND vat IS NOT NULL AND broker IS NOT NULL)));
CREATE TABLE item(hs TEXT, rt NUM, ev TEXT, g INT, f INT, i INT, p INT, o INT, val INT, duty INT, vat INT,
 CHECK((val IS NOT NULL)+(g IS NOT NULL)+(f IS NOT NULL)+(i IS NOT NULL)+(p IS NOT NULL)+(o IS NOT NULL)+(duty IS NOT NULL)+(vat IS NOT NULL)+(rt IS NOT NULL)+(hs IS NOT NULL) IN (0,10)),
 CHECK(val IS NULL OR val=g+f+i+p+o), CHECK(rt IS NULL OR ev IS NOT NULL));
CREATE TABLE charge(vendor INT, type TEXT, ship INT, po INT, cur TEXT, fx NUM, rate NUM, krw INT, ev TEXT NOT NULL, st TEXT,
 CHECK((ship IS NULL)<>(po IS NULL)), CHECK((cur='KRW')=(rate IS NULL)), CHECK(cur<>'KRW' OR fx=krw));
CREATE UNIQUE INDEX uk ON charge((CASE WHEN st<>'CANCELED' THEN vendor||':'||type||':'||ev END));
CREATE TABLE plan(st TEXT, qty INT, due TEXT, iqty INT, idue TEXT, by INT, at TEXT,
 CHECK((by IS NULL)=(at IS NULL)), CHECK(st IN('DRAFT','CANCELED') OR at IS NOT NULL), CHECK(at IS NULL OR iqty IS NOT NULL));
CREATE TABLE insp(sample INT, defect INT, j TEXT, CHECK(defect<=sample));
CREATE TABLE rate(cur TEXT, type TEXT, s TEXT, e TEXT, fix INT, CHECK(s<=e));
CREATE UNIQUE INDEX ur ON rate(cur,type,s,COALESCE(fix,0));
''')
bad = []
def t(name, sql, want):
    try: db.execute(sql); got = '들어감'
    except sqlite3.IntegrityError: got = '거절'
    print(('  ' if got == want else 'X '), name, '| 기대', want, '| 실제', got)
    if got != want: bad.append(name)
t('신고 번호 없이 통관 완료 일자만', "INSERT INTO cargo(cleared) VALUES('2026-12-20')", '거절')
t('수리 일자가 신고 일자보다 앞', "INSERT INTO cargo VALUES('A1','2026-12-20','2026-12-10',1400,1,1,1,1)", '거절')
t('관세율 근거가 빈 글자', "INSERT INTO item VALUES('6109','8','',1,0,0,0,0,1,0,0)", '거절')
t('과세가격 구성 합이 다름', "INSERT INTO item VALUES('6109','8','신고필증',1,0,0,0,0,2,0,0)", '거절')
t('관세만 비움', "INSERT INTO item VALUES('6109','8','신고필증',1,0,0,0,0,1,NULL,0)", '거절')
t('운임 청구', "INSERT INTO charge VALUES(9,'SEA_FREIGHT',1,NULL,'USD',1000,1400,1400000,'INV-1','RECEIVED')", '들어감')
t('같은 청구를 한 번 더', "INSERT INTO charge VALUES(9,'SEA_FREIGHT',1,NULL,'USD',1000,1400,1400000,'INV-1','RECEIVED')", '거절')
t('같은 청구, 번호 뒤에 빈칸', "INSERT INTO charge VALUES(9,'SEA_FREIGHT',1,NULL,'USD',1000,1400,1400000,'INV-1 ','RECEIVED')", '거절')
t('한 장의 운임 청구서에 선적 두 건(둘째 선적 몫)', "INSERT INTO charge VALUES(9,'SEA_FREIGHT',2,NULL,'USD',600,1400,840000,'INV-1','RECEIVED')", '들어감')
t('외화 × 환율과 원화가 다름', "INSERT INTO charge VALUES(9,'INSURANCE',1,NULL,'USD',1000,1400,14000000,'INV-2','RECEIVED')", '거절')
t('목표일 없이 승인한 생산 계획', "INSERT INTO plan VALUES('APPROVED',240,NULL,240,NULL,9,'2026-12-20')", '거절')
t('한 벌도 보지 않고 합격', "INSERT INTO insp VALUES(0,0,'PASSED')", '거절')
t('환율 12-21~12-27', "INSERT INTO rate VALUES('USD','CUSTOMS_RATE','2026-12-21','2026-12-27',NULL)", '들어감')
t('기간이 겹치는 환율 12-25~12-31', "INSERT INTO rate VALUES('USD','CUSTOMS_RATE','2026-12-25','2026-12-31',NULL)", '거절')
print('막지 못하거나 너무 막은 것', len(bad), bad)
def won(fx, notice, unit): return (D(fx) * (D(notice) / unit)).quantize(D(1), ROUND_HALF_UP)
print('100엔 920.5원, 10만 엔 =', won('100000', '920.5', 100), '| 100동 5.4321원, 1억 동 =', won('100000000', '5.4321', 100))
# 일부만 받고 남은 줄을 취소한 발주: 선급이 받은 물건 값보다 클 때
paid, goods = D(6300), D(4200)
print('선급 6,300달러, 받은 물건 4,200달러, 나머지 줄 취소 → 물건 값에서 빼고 남는 선급', paid - min(paid, goods), '달러 (이 발주는 "취소 정산 중"이 아님)')
