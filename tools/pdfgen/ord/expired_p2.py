"""V208을 만든다: 결제하지 않은 주문의 30일 삭제에 비회원 주문 상세와 주문 부가 정보를 더함 (15번). 문의 단계까지 담은 글(cs/purge_p3.py의 build)에 끼운다.
사용: python3 tools/pdfgen/ord/expired_p2.py db/migration/V208__ord_expired_purge_phase2.sql"""
import importlib.util as U, os, sys
R = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
def load(n, p): s = U.spec_from_file_location(n, os.path.join(R, p)); m = U.module_from_spec(s); s.loader.exec_module(m); return m
CS, ORD = load('cs_p3', 'cs/purge_p3.py'), load('ord_p2', 'ord/purge_p2.py')
t = CS.build(); assert t.count(ORD.EXPIRED_SLOT) == 1; t = t.replace(ORD.EXPIRED_SLOT, ORD.EXPIRED_SQL + ORD.EXPIRED_SLOT)
open(sys.argv[1], 'w', encoding='utf-8').write(f'-- {os.path.basename(sys.argv[1])}: 결제하지 않은 주문의 30일 삭제에 비회원 주문 상세와 주문 부가 정보를 더한다 (OC-133 B, OC-390 A, OC-393 A)\n'
    f'-- tools/pdfgen/ord/expired_p2.py가 만든다. 손으로 고치지 않는다. V98(문의 단계)이 한 일을 모두 담아 다시 만든다.\n\nSET NAMES utf8mb4;\nDROP PROCEDURE {CS.PROC};\nDELIMITER $$\n{t}DELIMITER ;\n')
