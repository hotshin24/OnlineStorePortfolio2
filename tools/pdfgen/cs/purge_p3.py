"""고객센터를 주문 삭제 두 곳에 넣는다 (CL-215 A).
1. 결제하지 않은 주문의 30일 삭제(ORD_EXPIRED_ORDER_PURGE_RUN): 이 파일이 1차의 마지막 프로시저를 읽어 문의 단계를 끼운 V98을 만든다.
   사용: python3 tools/pdfgen/cs/purge_p3.py db/migration/V98__ord_expired_purge_inquiry.sql
2. 주문 10년 삭제(ORD_TEN_YEAR_PURGE_ONE): STEPS를 2번의 ddl/next/purge.py가 옮긴다 (프로시저의 주인은 2번).
지우지 않고 칸만 비운다. 문의는 종료 3년 뒤 CLM_INQUIRY_PURGE가 따로 지우며, 아직 답하지 않은 문의는 주문이 사라져도 남아야 하기 때문이다."""
import os, re, sys
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))); MIG = os.path.join(ROOT, 'db', 'migration')
PROC = 'ORD_EXPIRED_ORDER_PURGE_RUN'
# 잠금 차례: 주문 행 → 문의 행(번호 순). 문의를 고치는 서버도 주문을 먼저 잠근다
STEPS = [
 ('문의가 가리키는 주문·클레임·상품평을 비움', 'BEFORE_SHIPMENT', '3차', 'CL-215 A', """
  UPDATE CLM_INQUIRY SET ORDER_ID = NULL, ORDER_ITEM_ID = NULL, CLAIM_ID = NULL, ROW_VER = ROW_VER + 1, UPDATED_BY_TYPE_CD = 'BATCH', UPDATED_BY = 'ORD_TEN_YEAR_PURGE', UPDATED_AT = NOW(6)
   WHERE ORDER_ID = p_order ORDER BY INQUIRY_ID;
  UPDATE CLM_INQUIRY SET REVIEW_ID = NULL, ROW_VER = ROW_VER + 1, UPDATED_BY_TYPE_CD = 'BATCH', UPDATED_BY = 'ORD_TEN_YEAR_PURGE', UPDATED_AT = NOW(6)
   WHERE REVIEW_ID IN (SELECT r.REVIEW_ID FROM PRM_REVIEW r JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = r.ORDER_ITEM_ID WHERE i.ORDER_ID = p_order) ORDER BY INQUIRY_ID;
"""),
]
NOT_NEEDED = {('CLM_INQUIRY', p): '문의 단계가 앞에서 칸을 비운다. 문의 행은 종료 3년 뒤 따로 지운다' for p in ('ORD_ORDER', 'ORD_ORDER_ITEM', 'CLM_CLAIM', 'PRM_REVIEW')}
INQUIRY = """                -- [3차] 문의 (CL-215 A): 번호 순으로 잠그고, 고객과 상담원에게 보이는 시스템 메시지를 남긴 뒤 주문 칸만 비운다. 주문번호·이름·주소·금액은 남기지 않는다 (CL-208 A)
                INSERT INTO CLM_INQUIRY_MESSAGE (INQUIRY_ID, WRITER_TYPE_CD, CUSTOMER_VISIBLE_YN, SYSTEM_EVENT_CD, SYSTEM_EVENT_JSON, SENT_AT, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)
                  SELECT q.INQUIRY_ID, 'SYSTEM', 'Y', 'UNPAID_ORDER_DELETED',
                         JSON_OBJECT('expiredDt', DATE_FORMAT(o.PAYMENT_EXPIRED_AT, '%Y-%m-%d'), 'deletedDt', DATE_FORMAT(v_today, '%Y-%m-%d'),
                                     'paymentFailureReasonCd', (SELECT p.PAYMENT_FAILURE_REASON_CD FROM PAY_PAYMENT p WHERE p.ORDER_ID = o.ORDER_ID ORDER BY p.PAYMENT_ID DESC LIMIT 1),
                                     'salesChannelCd', o.SALES_CHANNEL_CD), NOW(6), 'BATCH', 'ORD_EXPIRED_ORDER_PURGE', NOW(6)
                    FROM ORD_ORDER o JOIN CLM_INQUIRY q ON q.ORDER_ID = o.ORDER_ID WHERE o.ORDER_ID = v_id ORDER BY q.INQUIRY_ID FOR UPDATE;
                SET v_batch_inquiries = ROW_COUNT();
                UPDATE CLM_INQUIRY SET ORDER_ID = NULL, ORDER_ITEM_ID = NULL, CLAIM_ID = NULL, ROW_VER = ROW_VER + 1,
                                       UPDATED_BY_TYPE_CD = 'BATCH', UPDATED_BY = 'ORD_EXPIRED_ORDER_PURGE', UPDATED_AT = NOW(6)
                 WHERE ORDER_ID = v_id ORDER BY INQUIRY_ID;
"""

def base():
    """1차(V49까지)에서 이 프로시저를 마지막으로 정의한 파일. 1차가 다시 정의하면 V98을 다시 만들어야 한다"""
    fs = [(int(re.match(r'V(\d+)__', f)[1]), f) for f in os.listdir(MIG) if re.match(r'V(\d+)__.*\.sql$', f)]
    return os.path.join(MIG, max(x for x in fs if x[0] < 50 and 'CREATE PROCEDURE ' + PROC in open(os.path.join(MIG, x[1]), encoding='utf-8').read())[1])

def build():
    m = re.search(r'CREATE PROCEDURE ' + PROC + r'\(.*?\nEND\$\$\n', open(base(), encoding='utf-8').read(), re.S); assert m, '바탕 프로시저를 찾지 못함'; t = m[0]
    def r(a, b, n=1):
        nonlocal t; assert t.count(a) == n, (t.count(a), a); t = t.replace(a, b)
    r("  DECLARE v_lockfail INT DEFAULT 0;\n", "  DECLARE v_lockfail INT DEFAULT 0;\n  DECLARE v_errfail INT DEFAULT 0;\n  DECLARE v_err_nos JSON;\n  DECLARE v_inquiries INT DEFAULT 0;\n  DECLARE v_batch_inquiries INT DEFAULT 0;\n")
    r("  SET v_skipped_nos = JSON_ARRAY();\n", "  SET v_skipped_nos = JSON_ARRAY();\n  SET v_err_nos = JSON_ARRAY();\n")
    r("              SET v_lockfail = v_lockfail + 1;\n            END;\n", "              SET v_lockfail = v_lockfail + 1;\n            END;\n"
      "            -- 그 밖의 오류도 이 주문만 되돌리고 다음 주문으로 간다 (CL-215 A 조건: 하나의 오류가 전체 파기를 멈추지 않게)\n"
      "            DECLARE EXIT HANDLER FOR SQLEXCEPTION\n            BEGIN\n              GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO;\n              ROLLBACK;\n              SET v_errfail = v_errfail + 1;\n"
      "              IF JSON_LENGTH(v_err_nos) < 10 THEN\n                SET v_err_nos = JSON_ARRAY_APPEND(v_err_nos, '$', JSON_OBJECT('orderId', v_id, 'errno', @bat_errno));\n              END IF;\n            END;\n")
    r("              ELSE\n                INSERT INTO SYS_RETIRED_KEY", "              ELSE\n" + INQUIRY + "                INSERT INTO SYS_RETIRED_KEY")
    r("                SET v_batch_deleted = v_batch_deleted + 1;\n              END IF;\n            END IF;\n            COMMIT;\n",
      "                SET v_batch_deleted = v_batch_deleted + 1;\n                SET v_inquiries = v_inquiries + v_batch_inquiries;\n              END IF;\n            END IF;\n            COMMIT;\n")
    r("FAILURE_CNT = v_remaining + v_lockfail,", "FAILURE_CNT = v_remaining + v_lockfail + v_errfail,")
    r("TARGET_CNT = SUCCESS_CNT + v_remaining + v_lockfail + v_skipped", "TARGET_CNT = SUCCESS_CNT + v_remaining + v_lockfail + v_errfail + v_skipped")
    r("IF(v_stopped = 1 OR v_lockfail > 0, 'PARTIALLY_FAILED'", "IF(v_stopped = 1 OR v_lockfail > 0 OR v_errfail > 0, 'PARTIALLY_FAILED'")
    r("IF(v_lockfail > 0, CONCAT('잠금 대기로 건너뜀 ', v_lockfail, '건'), NULL))", "IF(v_lockfail > 0, CONCAT('잠금 대기로 건너뜀 ', v_lockfail, '건'), NULL),\n                              IF(v_errfail > 0, CONCAT('오류로 건너뜀 ', v_errfail, '건'), NULL))")
    r("'lockTimeoutOrders', v_lockfail,", "'lockTimeoutOrders', v_lockfail, 'errorOrders', v_errfail, 'errorOrderIds', COALESCE(v_err_nos, JSON_ARRAY()), 'unlinkedInquiries', v_inquiries,", 2)
    return t

if __name__ == '__main__':
    open(sys.argv[1], 'w', encoding='utf-8').write(
        f'-- {os.path.basename(sys.argv[1])}: 결제하지 않은 주문의 30일 삭제에 고객센터 문의 단계를 넣는다 (CL-215 A, CL-208 A, 사용자 승인 2026-12-25 08:26)\n'
        f'-- tools/pdfgen/cs/purge_p3.py가 {os.path.basename(base())}의 {PROC}에서 만든다. 손으로 고치지 않는다. 이벤트 EV_ORD_EXPIRED_ORDER_PURGE는 이름으로 부르므로 그대로다.\n'
        '-- 바뀐 것: ① 문의에 시스템 메시지를 남기고 주문 칸을 비운 뒤 주문을 지운다 ② 주문 하나의 오류는 그 주문만 되돌리고 나머지를 계속한다(전에는 실행 전체가 실패).\n\n'
        f'SET NAMES utf8mb4;\nDROP PROCEDURE {PROC};\nDELIMITER $$\n{build()}DELIMITER ;\n')
