"""V41 자료의 할인 참조와 주문·결제 합계를 DB 없이 검사한다."""
import re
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
