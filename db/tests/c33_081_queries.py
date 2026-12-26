"""C33-081 매퍼를 읽어 1번이 실행할 대조·실행계획 SQL을 만든다. DB 접속 없음."""
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
BASE = '69ef024f5'
PARAMS = {'from': "'2026-11-28 00:00:00'", 'to': "'2026-12-28 00:00:00'", 'limit': '200',
          'typeCd': None, 'statusCd': None, 'warehouseIds': None, 'includeResolved': False}

def mapper(path, before=False):
    path = 'backend/src/main/resources/mapper/' + path
    text = subprocess.check_output(['git', 'show', f'{BASE}:{path}'], cwd=ROOT, text=True) if before else (ROOT / path).read_text()
    return ET.fromstring(text)

def render(tree, node, params):
    def condition(expr):
        if expr.startswith('!'):
            return not params[expr[1:]]
        if expr.endswith(' != null'):
            return params[expr[:-8]] is not None
        return bool(params[expr])
    def visit(node):
        if node.tag == 'include':
            return visit(tree.find(f"./sql[@id='{node.attrib['refid']}']"))
        if node.tag == 'if' and not condition(node.attrib['test']):
            return ''
        if node.tag == 'choose':
            for child in node:
                if child.tag == 'otherwise' or condition(child.attrib['test']):
                    return visit(child)
            return ''
        if node.tag == 'foreach':
            return '(' + ','.join(str(x) for x in params[node.attrib['collection']]) + ')'
        return (node.text or '') + ''.join(visit(c) + (c.tail or '') for c in node)
    sql = visit(node)
    for key, value in params.items():
        if not isinstance(value, (list, bool)) and value is not None:
            sql = sql.replace('#{' + key + '}', str(value))
    assert '#{' not in sql, sql
    return sql.strip()

def query(path, ident, params, before=False):
    tree = mapper(path, before)
    return render(tree, tree.find(f"./select[@id='{ident}']"), params)

def split_top(text, delimiter=','):
    depth = 0
    quote = False
    start = 0
    out = []
    for pos, char in enumerate(text):
        if char == "'":
            quote = not quote
        if quote:
            continue
        depth += (char == '(') - (char == ')')
        if char == delimiter and depth == 0:
            out.append(text[start:pos].strip()); start = pos+1
    return out + [text[start:].strip()]

def columns(sql):
    depth = 0
    for pos, char in enumerate(sql):
        depth += (char == '(') - (char == ')')
        if depth == 0 and sql[pos:pos+5] == 'FROM ':
            selected = sql[6:pos]
            break
    return [re.split(r'\s+AS\s+', part, flags=re.I)[-1].split('.')[-1].strip() for part in split_top(selected)]

def without_new_indexes(sql):
    indexes = {
        'DLV_SHIPMENT': 'IX_DLV_SHIPMENT_SHIPPED_AT',
        'ORD_ORDER_ITEM_DETAIL': 'IX_ORD_ORDER_ITEM_DETAIL_DELIVERED_AT, IX_ORD_ORDER_ITEM_DETAIL_PURCHASE_CONFIRMED_AT',
        'PAY_PAYMENT_PROCESSING': 'IX_PAY_PAYMENT_PROCESSING_MANUAL_CHECK_ORDER',
        'PAY_PAYMENT': 'IX_PAY_PAYMENT_STATUS_NEXT_INQUIRY_AT',
        'INV_RECONCILIATION_RUN': 'IX_INV_RECONCILIATION_RUN_EXCEPTION_LATEST',
        'INV_STOCK_LEDGER': 'IX_INV_STOCK_LEDGER_EXCEPTION_PICK_SHORTAGE',
        'INV_STOCK_EXCEPTION': 'IX_INV_STOCK_EXCEPTION_DETECTED_AT',
    }
    for table, names in indexes.items():
        sql = re.sub(r'\b(FROM|JOIN) ' + table + r' (\w+)\b', lambda m: f'{m[0]} IGNORE INDEX ({names})', sql)
    return sql

def main():
    cases = [('flow', 'admin/AdminHomeMapper.xml', 'orderFlow', {}, 'flowDt'),
             ('payment_open', 'admin/AdminPaymentMapper.xml', 'findPaymentExceptions', {}, 'PAYMENT_ID'),
             ('payment_all', 'admin/AdminPaymentMapper.xml', 'findPaymentExceptions', {'includeResolved':True}, 'PAYMENT_ID'),
             ('stock_all', 'inventory/ReconMapper.xml', 'listExceptions', {'from':None,'to':None}, 'STOCK_EXCEPTION_ID'),
             ('stock_filtered', 'inventory/ReconMapper.xml', 'listExceptions', {'statusCd':"'CHECKING'", 'warehouseIds':[1]}, 'STOCK_EXCEPTION_ID')]
    out = ['-- C33-081: V349~V351 적용 후 shop_big의 동일 연결에서 실행한다.',
           '-- 갱신을 멈춘 대용량 사본에서 실행한다. 임시 표와 읽기만 사용한다.',
           'SET TRANSACTION ISOLATION LEVEL REPEATABLE READ;', 'START TRANSACTION WITH CONSISTENT SNAPSHOT;']
    for name, path, ident, override, key in cases:
        params = PARAMS | override
        old = query(path, ident, params, True)
        new = query(path, ident, params)
        cols = columns(new)
        assert len(cols) == len(set(cols)), cols
        same = ' AND '.join(f'a.{col} <=> b.{col}' for col in cols)
        out += [f'\n-- {name}: 이전 계획(새 인덱스 제외) / 이후 계획',
                'EXPLAIN ANALYZE\n' + without_new_indexes(old) + ';', 'EXPLAIN ANALYZE\n' + new + ';',
                f'CREATE TEMPORARY TABLE c081_{name}_old AS\n{old};',
                f'CREATE TEMPORARY TABLE c081_{name}_new AS\n{new};',
                f"SELECT '{name}' AS comparison,",
                f'(SELECT COUNT(*) FROM c081_{name}_old) AS old_count,',
                f'(SELECT COUNT(*) FROM c081_{name}_new) AS new_count,',
                f'(SELECT COUNT(*) FROM c081_{name}_old a LEFT JOIN c081_{name}_new b ON a.{key} = b.{key} WHERE b.{key} IS NULL OR NOT ({same})) AS old_difference,',
                f'(SELECT COUNT(*) FROM c081_{name}_new a LEFT JOIN c081_{name}_old b ON a.{key} = b.{key} WHERE b.{key} IS NULL) AS new_only;',
                f'DROP TEMPORARY TABLE c081_{name}_old, c081_{name}_new;']
    out += ['ROLLBACK;', '-- 결제는 미해결 여부·UPDATED_AT가 같은 경계 행의 순서가 원래 미정이다.',
            '-- 대조 차이가 나면 동률 경계의 후보 전체를 확인한다. 차이를 무조건 정상으로 판정하지 않는다.',
            '-- 실측은 출력의 actual time·rows·loops와 전체 경과 시간을 함께 기록한다.']
    (ROOT / 'db/tests/c33_081_explain.sql').write_text('\n'.join(out)+'\n')

if __name__ == '__main__':
    main()
