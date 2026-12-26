#!/usr/bin/env python3
"""실행할 SQL만 표준출력. DB 접속/실행은 하지 않는다. 합성 원장은 업무 API 검증 증거가 아니다."""
import json
import os
import re
import sys
from prepare import gate


def sql(manifest, requester, approver):
    if requester == approver or min(requester, approver) <= 0:
        raise ValueError('서로 다른 관리자 필요')
    members = manifest['members']
    if len(members) != 2:
        raise ValueError('고객 둘 필요')
    run = manifest['runId']
    if not re.fullmatch('[a-f0-9]{32}', run):
        raise ValueError('실행 번호 오류')
    out = ['START TRANSACTION;']
    for i, member in enumerate(members):
        no = member['memberNo']
        if not re.fullmatch('[A-Za-z0-9_-]{1,100}', no):
            raise ValueError('회원 번호 오류')
        key = f'C36:{run}:{i}'
        # 관리자의 존재와 역할 활성화는 운영자가 사전 확인한다. FK/CHECK는 끄지 않는다.
        where = f" FROM MBR_MEMBER WHERE MEMBER_NO='{no}'"
        out.append("INSERT INTO PAY_POINT_LEDGER (MEMBER_ID,LEDGER_KEY_VAL,POINT_TRANSACTION_TYPE_CD,POINT_LEDGER_STATUS_CD,POINT_AMT,POINT_KIND_CD,POINT_ACCRUAL_REASON_CD,ADJUSTMENT_REASON_CN,REQUESTED_BY_ADMIN_USER_ID,APPROVED_BY_ADMIN_USER_ID,EXPIRES_DT,REMAINING_AMT,CONFIRMED_AT,CREATED_BY_TYPE_CD,CREATED_BY) "
            f"SELECT MEMBER_ID,'{key}:POINT','ACCRUAL','CONFIRMED',10000,'OTHER','ADMIN_GRANT','격리 합성 자료',{requester},{approver},DATE_ADD(CURRENT_DATE,INTERVAL 1 YEAR),10000,NOW(6),'SYSTEM','C36_SYNTHETIC'" + where + ';')
        out.append("INSERT INTO PAY_DEPOSIT_LEDGER (MEMBER_ID,LEDGER_KEY_VAL,DEPOSIT_TRANSACTION_TYPE_CD,DEPOSIT_AMT,DEPOSIT_CREDIT_REASON_CD,ADJUSTMENT_REASON_CN,REQUESTED_BY_ADMIN_USER_ID,APPROVED_BY_ADMIN_USER_ID,DEPOSIT_SOURCE_TYPE_CD,REMAINING_AMT,CREATED_BY_TYPE_CD,CREATED_BY) "
            f"SELECT MEMBER_ID,'{key}:DEPOSIT','CREDIT',10000,'ADMIN_ADJUSTMENT','격리 합성 자료',{requester},{approver},'CASH_LIKE',10000,'SYSTEM','C36_SYNTHETIC'" + where + ';')
    out.append('COMMIT;')
    out.append("SELECT JSON_OBJECT('runId','" + run + "','points',(SELECT JSON_ARRAYAGG(POINT_LEDGER_ID) FROM PAY_POINT_LEDGER WHERE LEDGER_KEY_VAL LIKE 'C36:" + run + ":%'),'deposits',(SELECT JSON_ARRAYAGG(DEPOSIT_LEDGER_ID) FROM PAY_DEPOSIT_LEDGER WHERE LEDGER_KEY_VAL LIKE 'C36:" + run + ":%'));" )
    return '\n'.join(out)


if __name__ == '__main__':
    try:
        gate(os.environ)
        with open(sys.argv[1], encoding='utf-8') as f:
            manifest = json.load(f)
        print(sql(manifest, int(os.environ['PREP_REQUEST_ADMIN_ID']), int(os.environ['PREP_APPROVE_ADMIN_ID'])))
    except (KeyError, ValueError, OSError, IndexError):
        print('합성 원장 입력 오류', file=sys.stderr)
        sys.exit(1)
