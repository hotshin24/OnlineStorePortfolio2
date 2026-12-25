"""10년 삭제 말고 다른 1차 정리 프로시저에 뒤 차수의 문장을 더한다 (주인 2번). 1차 파일의 프로시저 전체를 떠서 정한 자리 바로 앞에 끼운다.
사용: python3 tools/pdfgen/ddl/next/procs.py [--out]   검사만 하거나 FILES의 V 파일을 다시 만든다. 1차 프로시저가 바뀌면 다시 만들어야 하고, 검사가 저장소 파일과 다르다고 알린다"""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE); sys.path.insert(0, os.path.dirname(HERE))
import purge as P
D = P.DLV2
M = P._u.spec_from_file_location('mbr_purge_p2', os.path.join(P.N.ROOT, 'tools', 'pdfgen', 'cols', 'purge_p2.py')); MBR2 = P._u.module_from_spec(M); M.loader.exec_module(MBR2)   # 회원 2차 (주인 15번)
# (V 파일, 머리말, 앞에 둘 SQL, [(1차 파일, 프로시저, [(자리, 끼울 문장, 이름)], [(찾을 글, 바꿀 글)])])
FILES = [
    ('V52__dlv_phase2_purge.sql', '배송 2차의 개인정보 파기와 취소된 회수 요청 5년 삭제 (DC-257 A, DC-258 A, DC-173 A), 배송 2차 정책값 4개 (DC-19 A, CM-39 A)',
     open(os.path.join(HERE, 'pol_V52.sql'), encoding='utf-8').read(), [
        ('V17__ord_batch_events.sql', 'ORD_PII_PURGE_RUN', [(D.PII_SLOT, D.PII_SQL, '2차 회수의 개인정보')], []),
        ('V39__purge_skip_locked.sql', 'DLV_CANCELED_REQUEST_PURGE_RUN', [(D.CANCEL_SLOT, D.CANCEL_SQL, '2차 취소된 회수 요청')], [D.CANCEL_RESULT]),
    ]),
    ('V53__dlv_phase2_partitions.sql', '월 파티션 관리에 배송 추적 이벤트 2개와 택배사 연동 로그를 더함 (보관 12개월: DC-14 B, DC-19 A, DC-100 A, DC-191 A)', '', [
        ('V34__sys_purge_continue_on_error.sql', 'PARTITION_MAINTENANCE_RUN', [], [], [
            ('WHILE i <= 5 DO', 'WHILE i <= 8 DO'),
            ("'SYS_DATA_CHANGE_LOG', 'SYS_PII_ACCESS_LOG_SUBJECT'),", "'SYS_DATA_CHANGE_LOG', 'SYS_PII_ACCESS_LOG_SUBJECT',\n                        'DLV_COURIER_INTERFACE_LOG', 'DLV_SHIPMENT_TRACKING_EVENT', 'DLV_PICKUP_TRACKING_EVENT'),"),
            ("v_group = IF(i = 2, 'PII_RETENTION_REASON', 'SYSTEM_POLICY'), v_unit = IF(i = 2, 1, 12),", "v_group = CASE i WHEN 2 THEN 'PII_RETENTION_REASON' WHEN 6 THEN 'DELIVERY_POLICY' ELSE 'SYSTEM_POLICY' END, v_unit = IF(i IN (2, 6, 7, 8), 1, 12),"),
            ("'DATA_CHANGE_LOG_RETENTION_PERIOD', 'PII_ACCESS_LOG_RETENTION_PERIOD'),", "'DATA_CHANGE_LOG_RETENTION_PERIOD', 'PII_ACCESS_LOG_RETENTION_PERIOD', 'COURIER_LOG_RETENTION'),"),
            ('        CALL SYS_POLICY_INT(v_group, v_key, v_keep);', '        -- 추적 이벤트 2개는 정책값 없이 12개월로 정해져 있다 (DC-14 B, DC-191 A)\n        IF v_key IS NULL THEN SET v_keep = 12; ELSE CALL SYS_POLICY_INT(v_group, v_key, v_keep); END IF;'),
            ("WHEN 5 THEN 'FAILED'", "WHEN 8 THEN 'FAILED'"), ('개 (전체 5개)', '개 (전체 8개)'),
        ]),
    ]),
    # 결제 로그 2개 (표는 15번). V53이 한 일을 모두 담아 다시 만든다. 뒤의 정의가 앞의 것을 통째로 대신한다
    ('V77__pay_partitions.sql', '월 파티션 관리에 PG 호출 로그(12개월)와 PG 5분 집계(3년)를 더함 (PAYMENT_POLICY의 PG_API_LOG_RETENTION, PG_PERF_AGG_RETENTION: 결제 11-2 A, 7-6 B)', '', [
        ('V34__sys_purge_continue_on_error.sql', 'PARTITION_MAINTENANCE_RUN', [], [], [
            ('WHILE i <= 5 DO', 'WHILE i <= 10 DO'),
            ("'SYS_DATA_CHANGE_LOG', 'SYS_PII_ACCESS_LOG_SUBJECT'),", "'SYS_DATA_CHANGE_LOG', 'SYS_PII_ACCESS_LOG_SUBJECT',\n                        'DLV_COURIER_INTERFACE_LOG', 'DLV_SHIPMENT_TRACKING_EVENT', 'DLV_PICKUP_TRACKING_EVENT',\n                        'PAY_PG_API_LOG', 'PAY_PG_METRIC_5MIN'),"),
            ("v_group = IF(i = 2, 'PII_RETENTION_REASON', 'SYSTEM_POLICY'), v_unit = IF(i = 2, 1, 12),", "v_group = CASE i WHEN 2 THEN 'PII_RETENTION_REASON' WHEN 6 THEN 'DELIVERY_POLICY' WHEN 9 THEN 'PAYMENT_POLICY' WHEN 10 THEN 'PAYMENT_POLICY' ELSE 'SYSTEM_POLICY' END, v_unit = IF(i IN (2, 6, 7, 8, 9), 1, 12),"),
            ("'DATA_CHANGE_LOG_RETENTION_PERIOD', 'PII_ACCESS_LOG_RETENTION_PERIOD'),", "'DATA_CHANGE_LOG_RETENTION_PERIOD', 'PII_ACCESS_LOG_RETENTION_PERIOD', 'COURIER_LOG_RETENTION',\n                      NULL, NULL, 'PG_API_LOG_RETENTION', 'PG_PERF_AGG_RETENTION'),"),
            ('        CALL SYS_POLICY_INT(v_group, v_key, v_keep);', '        -- 추적 이벤트 2개는 정책값 없이 12개월로 정해져 있다 (DC-14 B, DC-191 A)\n        IF v_key IS NULL THEN SET v_keep = 12; ELSE CALL SYS_POLICY_INT(v_group, v_key, v_keep); END IF;'),
            ("WHEN 5 THEN 'FAILED'", "WHEN 10 THEN 'FAILED'"), ('개 (전체 5개)', '개 (전체 10개)'),
        ]),
    ]),
    # 검색어 기록 (표는 9번). V77이 한 일을 모두 담아 다시 만든다
    ('V306__sys_search_log_partitions.sql', '월 파티션 관리에 검색어 기록(1년)을 더함 (SYSTEM_POLICY의 SEARCH_KEYWORD_LOG_RETENTION: SY-23 A, 검색-임시 A)', '', [
        ('V34__sys_purge_continue_on_error.sql', 'PARTITION_MAINTENANCE_RUN', [], [], [
            ('WHILE i <= 5 DO', 'WHILE i <= 11 DO'),
            ("'SYS_DATA_CHANGE_LOG', 'SYS_PII_ACCESS_LOG_SUBJECT'),", "'SYS_DATA_CHANGE_LOG', 'SYS_PII_ACCESS_LOG_SUBJECT',\n                        'DLV_COURIER_INTERFACE_LOG', 'DLV_SHIPMENT_TRACKING_EVENT', 'DLV_PICKUP_TRACKING_EVENT',\n                        'PAY_PG_API_LOG', 'PAY_PG_METRIC_5MIN', 'SYS_SEARCH_KEYWORD_LOG'),"),
            ("v_group = IF(i = 2, 'PII_RETENTION_REASON', 'SYSTEM_POLICY'), v_unit = IF(i = 2, 1, 12),", "v_group = CASE i WHEN 2 THEN 'PII_RETENTION_REASON' WHEN 6 THEN 'DELIVERY_POLICY' WHEN 9 THEN 'PAYMENT_POLICY' WHEN 10 THEN 'PAYMENT_POLICY' ELSE 'SYSTEM_POLICY' END, v_unit = IF(i IN (2, 6, 7, 8, 9), 1, 12),"),
            ("'DATA_CHANGE_LOG_RETENTION_PERIOD', 'PII_ACCESS_LOG_RETENTION_PERIOD'),", "'DATA_CHANGE_LOG_RETENTION_PERIOD', 'PII_ACCESS_LOG_RETENTION_PERIOD', 'COURIER_LOG_RETENTION',\n                      NULL, NULL, 'PG_API_LOG_RETENTION', 'PG_PERF_AGG_RETENTION', 'SEARCH_KEYWORD_LOG_RETENTION'),"),
            ('        CALL SYS_POLICY_INT(v_group, v_key, v_keep);', '        -- 추적 이벤트 2개는 정책값 없이 12개월로 정해져 있다 (DC-14 B, DC-191 A)\n        IF v_key IS NULL THEN SET v_keep = 12; ELSE CALL SYS_POLICY_INT(v_group, v_key, v_keep); END IF;'),
            ("WHEN 5 THEN 'FAILED'", "WHEN 11 THEN 'FAILED'"), ('개 (전체 5개)', '개 (전체 11개)'),
        ]),
    ]),
    # 비회원 주문 상세와 주문 부가 정보. V52가 한 일(회수의 개인정보)을 모두 담아 다시 만든다
    ('V207__ord_phase2_pii_purge.sql', '주문 개인정보 파기에 비회원 주문자와 선물 받는 사람을 더함 (OC-133 B, OC-390 A, OC-393 A). 문장은 15번', '', [
        ('V17__ord_batch_events.sql', 'ORD_PII_PURGE_RUN', [(D.PII_SLOT, D.PII_SQL + P.ORD2.PII_SQL, '2차 회수, 비회원 주문, 주문 부가 정보의 개인정보')], []),
    ]),
    ('V206__mbr_phase2_purge.sql', '회원 개인정보 파기에 제재(끝난 때 + 3년), 법정대리인 동의(파기 예정일), 계정 병합 이력(10년)을 더함 (C-245 A, C-89, C-93, C-96, C-181 B). 문장은 15번', '', [
        ('V14__sys_batch_events.sql', 'MBR_PII_PURGE_RUN', [(MBR2.SLOT, MBR2.SQL, '2차 회원 표')], [], [MBR2.DECL, MBR2.FAIL, MBR2.RESULT]),
    ]),
    # V206이 한 일을 모두 담아 다시 만든다
    ('V216__mbr_merge_evidence_guard.sql', '계정 병합 이력의 10년 파기가 증빙 파일이 남은 행을 건너뜀 (C-338 A). 문장은 15번', '', [
        ('V14__sys_batch_events.sql', 'MBR_PII_PURGE_RUN', [(MBR2.SLOT, MBR2.SQL_EVIDENCE, '2차 회원 표')], [], [MBR2.DECL, MBR2.FAIL, MBR2.RESULT]),
    ]),
]


def proc(f, name):
    P.latest(name, f)
    s = open(os.path.join(P.MIG, f), encoding='utf-8').read()
    m = re.search(r'CREATE PROCEDURE ' + name + r'\(.*?\nEND\$\$\n', s, re.S); assert m, (f, name); return m[0]


def build(file, head, pre, parts):
    out = [f'-- {file}: {head}\n-- tools/pdfgen/ddl/next/procs.py가 1차 프로시저에 문장을 끼워 만든다. 손으로 고치지 않는다 (주인 2번, 문장은 8번).\n\nSET NAMES utf8mb4;\n{pre.strip()}\n']
    for f, name, adds, subs, *once in parts:
        s = proc(f, name)
        for slot, sql, nm in adds:
            assert s.count(slot) == 1, (name, '끼울 자리가 하나가 아님', s.count(slot))
            s = s.replace(slot, f'    -- [{nm}]\n{sql.strip(chr(10))}\n{slot}')
        for a, b in (once[0] if once else ()):
            assert s.count(a) == 1, (name, a, s.count(a)); s = s.replace(a, b)
        for a, b in subs:
            i = s.rindex(a); s = s[:i] + b + s[i + len(a):]
        out.append(f'-- {f}의 {name}에 더함\nDROP PROCEDURE {name};\nDELIMITER $$\n{s}DELIMITER ;\n')
    return '\n'.join(out)


if __name__ == '__main__':
    bad = 0
    for x in FILES:
        t = build(*x); p = os.path.join(P.MIG, x[0])
        if '--out' in sys.argv: open(p, 'w', encoding='utf-8').write(t); print('만듦', x[0]); continue
        same = os.path.exists(p) and open(p, encoding='utf-8').read() == t; bad += not same; print('○' if same else '✗ 저장소와 다름', x[0])
    sys.exit(1 if bad else 0)
