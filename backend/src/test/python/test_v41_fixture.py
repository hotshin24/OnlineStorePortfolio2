"""V41 자료의 할인 참조와 주문·결제 합계를 DB 없이 검사한다."""
import re
import sqlite3
import unittest
from pathlib import Path


def values(text):
    result, start, depth, quoted = [], 0, 0, False
    for i, char in enumerate(text):
        if char == "'" and (i == 0 or text[i - 1] != "\\"):
            quoted = not quoted
        if not quoted:
            depth += (char == "(") - (char == ")")
            if char == "," and depth == 0:
                result.append(text[start:i].strip())
                start = i + 1
    return result + [text[start:].strip()]


def rows():
    path = Path(__file__).parents[1] / "resources/db/testdata_v41/afterMigrate.sql"
    result = {}
    for line in path.read_text().splitlines():
        match = re.fullmatch(r"INSERT INTO (\w+) \((.*?)\) VALUES \((.*)\);", line)
        if match:
            table, columns, data = match.groups()
            result.setdefault(table, []).append(dict(zip(columns.split(", "), values(data), strict=True)))
    return result


class V41FixtureTest(unittest.TestCase):
    def test_no_point_use_before_ledger_exists(self):
        # V69에서 생기는 원장을 V41 자료에는 넣을 수 없다. 사용액만 남기지도 않는다.
        data = rows()
        self.assertNotIn("PAY_POINT_LEDGER", data)
        for order in data["ORD_ORDER"]:
            self.assertEqual(int(order["POINT_USED_AMT"]), 0, order["ORDER_ID"])
        for detail in data["ORD_ORDER_ITEM_DETAIL"]:
            self.assertEqual(int(detail["ITEM_PURCHASE_POINT_USED_AMT"])
                             + int(detail["ITEM_OTHER_POINT_USED_AMT"]), 0, detail["ORDER_ITEM_ID"])

    def test_all_upgrade_preconditions(self):
        # V212의 SIGNAL은 마이그레이션 검사 대신 이후 집계 프로시저의 실행 중 검사다.
        migrations = Path(__file__).resolve().parents[4] / "db/migration"
        checks = []
        for path in sorted(migrations.glob("V*.sql")):
            version = int(path.name.split("__")[0][1:])
            if 42 <= version <= 343 and version != 212:
                sql = path.read_text()
                queries = re.findall(r"IF EXISTS \((SELECT .*?)\)\s+THEN\s+SIGNAL", sql, re.S)
                self.assertEqual(sql.count("SIGNAL SQLSTATE"), len(queries), path.name)
                checks.extend((path.name, query) for query in queries)
        self.assertTrue(checks)
        data = rows()
        with sqlite3.connect(":memory:") as db:
            # 존재하지 않는 후속 단계 테이블은 빈 테이블로 본다. 현재 자료의 생략 칸은 NULL이다.
            tables = {t for _, q in checks for t in re.findall(r"(?:FROM|JOIN) (\w+)", q)}
            identifiers = {x for _, q in checks for x in re.findall(r"\b[A-Z][A-Z0-9_]+\b", q)}
            for table in tables:
                columns = identifiers | {k for row in data.get(table, []) for k in row}
                db.execute('CREATE TABLE "' + table + '" (' + ','.join('"' + c + '"' for c in columns) + ')')
                for row in data.get(table, []):
                    def literal(v):
                        if v == "NULL": return None
                        if v.startswith("'") and v.endswith("'"): return v[1:-1]
                        try: return int(v)
                        except ValueError: return v
                    db.execute('INSERT INTO "' + table + '" (' + ','.join(row) + ') VALUES ('
                               + ','.join('?' for _ in row) + ')', [literal(v) for v in row.values()])
            for name, query in checks:
                with self.subTest(migration=name, condition=query):
                    self.assertIsNone(db.execute(query).fetchone())

    def test_pre_employee_order_and_stock_are_consistent(self):
        data = rows()
        order = next(r for r in data["ORD_ORDER"] if r["ORDER_ID"] == "3")
        item = next(r for r in data["ORD_ORDER_ITEM"] if r["ORDER_ITEM_ID"] == "4")
        detail = next(r for r in data["ORD_ORDER_ITEM_DETAIL"] if r["ORDER_ITEM_ID"] == "4")
        self.assertEqual(int(order["EMPLOYEE_DISCOUNT_AMT"]), 0)
        self.assertEqual(order["PAYMENT_AMT"], item["ITEM_PAYMENT_AMT"])
        self.assertEqual(item["PRODUCT_AMT"], item["ITEM_PAYMENT_AMT"])
        self.assertEqual(int(detail["EXPECTED_POINT_EARN_AMT"]), int(item["ITEM_PAYMENT_AMT"]) // 1000 * 10)
        member = next(r for r in data["ORD_MEMBER_ORDER_DETAIL"] if r["ORDER_ID"] == "3")
        self.assertEqual(member["ORDER_EMPLOYEE_YN"], "'N'")
        self.assertEqual(member["GRADE_POINT_EARN_BASE_AMT"], order["PAYMENT_AMT"])
        payment = next(r for r in data["PAY_PAYMENT"] if r["PAYMENT_ID"] == "4")
        self.assertEqual(payment["REQUEST_AMT"], order["PAYMENT_AMT"])
        self.assertEqual(payment["PG_CANCELED_AMT"], payment["APPROVED_AMT"])
        for table in ("PAY_PAYMENT", "PAY_PAYMENT_REFUND"):
            row = next(r for r in data[table] if r["PAYMENT_ID"] == "4")
            self.assertEqual(int(row["TAXABLE_SUPPLY_AMT"]) + int(row["VAT_AMT"]), int(order["PAYMENT_AMT"]))
        refund = next(r for r in data["PAY_REFUND_REQUEST"] if r["ORDER_ID"] == "3")
        self.assertEqual(refund["REFUND_TOTAL_AMT"], order["PAYMENT_AMT"])
        claim = next(r for r in data["CLM_CLAIM_ITEM"] if r.get("ORDER_ITEM_ID") == "4")
        self.assertEqual(claim["ITEM_PAYMENT_REFUND_AMT"], order["PAYMENT_AMT"])
        self.assertEqual(int(claim["EMPLOYEE_DISCOUNT_REVERSAL_AMT"]), 0)
        stock = next(r for r in data["INV_STOCK"] if r["STOCK_ID"] == "3")
        ledger = [r for r in data["INV_STOCK_LEDGER"] if r["STOCK_ID"] == "3"]
        for bucket in ("NORMAL", "HOLD"):
            self.assertEqual(int(stock[bucket + "_QTY"]), sum(int(r[bucket + "_DELTA_QTY"]) for r in ledger))
        for plan in data["INV_INBOUND_PLAN"]:
            self.assertEqual(sum(plan.get(k, "NULL") != "NULL" for k in ("STOCK_ID", "FREEBIE_STOCK_ID", "SUPPLY_STOCK_ID")), 1)

    def test_discount_sources_and_pre_coupon_upgrade(self):
        for row in rows()["ORD_ORDER_ITEM_DETAIL"]:
            for source, amount in [
                ("PRODUCT_MEMBER_COUPON_ID", "ITEM_PRODUCT_COUPON_DISCOUNT_AMT"),
                ("CART_MEMBER_COUPON_ID", "ITEM_CART_COUPON_DISCOUNT_AMT"),
                ("PRODUCT_DISCOUNT_POLICY_ID", "ITEM_PROMOTION_DISCOUNT_AMT"),
                ("PAYMENT_METHOD_DISCOUNT_POLICY_ID", "ITEM_PAYMENT_METHOD_DISCOUNT_AMT"),
                ("EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID", "ITEM_EMPLOYEE_DISCOUNT_AMT"),
            ]:
                with self.subTest(item=row["ORDER_ITEM_ID"], amount=amount):
                    self.assertEqual(row.get(source, "NULL") != "NULL", int(row.get(amount, "0")) > 0)
            # V63은 쿠폰 도입 전 참조가 비어 있어야 진행한다.
            self.assertEqual(row.get("PRODUCT_MEMBER_COUPON_ID", "NULL"), "NULL")
            self.assertEqual(row.get("CART_MEMBER_COUPON_ID", "NULL"), "NULL")

    def test_first_order_money_is_consistent(self):
        data = rows()
        order = next(r for r in data["ORD_ORDER"] if r["ORDER_ID"] == "1")
        items = [r for r in data["ORD_ORDER_ITEM"] if r["ORDER_ID"] == "1"]
        details = {r["ORDER_ITEM_ID"]: r for r in data["ORD_ORDER_ITEM_DETAIL"]}
        self.assertEqual(int(order["PAYMENT_AMT"]), sum(int(r["ITEM_PAYMENT_AMT"]) for r in items))
        self.assertEqual(int(order["PG_TAXABLE_AMT"]), int(order["PAYMENT_AMT"]))
        member = next(r for r in data["ORD_MEMBER_ORDER_DETAIL"] if r["ORDER_ID"] == "1")
        self.assertEqual(int(member["GRADE_POINT_EARN_BASE_AMT"]), int(order["PAYMENT_AMT"]))
        self.assertEqual(int(order["COUPON_DISCOUNT_AMT"]), sum(
            int(details[r["ORDER_ITEM_ID"]].get(key, "0")) for r in items
            for key in ("ITEM_PRODUCT_COUPON_DISCOUNT_AMT", "ITEM_CART_COUPON_DISCOUNT_AMT")))
        for item in items:
            detail = details[item["ORDER_ITEM_ID"]]
            deductions = sum(int(v) for k, v in detail.items()
                             if k.endswith("_DISCOUNT_AMT") or k.endswith("_USED_AMT"))
            self.assertEqual(int(item["PRODUCT_AMT"]) - deductions, int(item["ITEM_PAYMENT_AMT"]))
            self.assertEqual(int(detail["EXPECTED_POINT_EARN_AMT"]),
                             int(item["ITEM_PAYMENT_AMT"]) * int(detail["POINT_EARN_RT"]) // 1000 * 10)
        for payment in data["PAY_PAYMENT"]:
            if payment["ORDER_ID"] == "1":
                self.assertEqual(int(payment["REQUEST_AMT"]), int(order["PAYMENT_AMT"]))
                self.assertEqual(int(payment["TAXABLE_SUPPLY_AMT"]) + int(payment["VAT_AMT"]), int(payment["REQUEST_AMT"]))
                if "PG_BALANCE_AMT" in payment:
                    self.assertEqual(int(payment["PG_BALANCE_AMT"]), int(payment["APPROVED_AMT"]) - int(payment["PG_CANCELED_AMT"]))


if __name__ == "__main__":
    unittest.main()
