"""scl_p 만들기: 주문 시각·회원은 scl_src(n, ordered_at, MEMBER_ID)에서, SKU는 scl_sku에서 n에 따라 고름"""
from db import q
A = "'23456789ABCDEFGHJKMNPQRSTUVWXYZ'"
def code(x):
    return 'CONCAT(' + ', '.join(f"SUBSTR({A}, (({x}) DIV {31**k}) % 31 + 1, 1)" for k in range(5, -1, -1)) + ')'
TPL_AT = {}
def make(tpl_order, src='scl_src', start_no=0):
    at = q(f"SELECT ORDERED_AT a FROM ORD_ORDER WHERE ORDER_ID={tpl_order}")[0]['a']
    q(f"""DROP TABLE IF EXISTS scl_p;
CREATE TABLE scl_p (n INT PRIMARY KEY, delta BIGINT, MEMBER_ID BIGINT, SKU_ID BIGINT, STYLE_ID BIGINT, PRICE_HIST_ID BIGINT, STOCK_ID BIGINT,
  DISPLAY_CONTENT_HIST_ID BIGINT, price DECIMAL(15,0), order_no VARCHAR(15), ship_no VARCHAR(15), tracking VARCHAR(20), style_no VARCHAR(20),
  style_nm VARCHAR(200), color_nm VARCHAR(100), size_nm VARCHAR(20), image_url VARCHAR(500), recipient VARCHAR(50)) ENGINE=InnoDB;
SET @cnt = (SELECT COUNT(*) FROM scl_sku);
INSERT INTO scl_p
SELECT s.n, TIMESTAMPDIFF(SECOND, '{at}', s.ordered_at), s.MEMBER_ID, k.SKU_ID, k.STYLE_ID, k.PRICE_HIST_ID, k.STOCK_ID, k.DISPLAY_CONTENT_HIST_ID, k.price,
  CONCAT(DATE_FORMAT(s.ordered_at, '%Y%m%d'), '-', {code(f's.n + {start_no} + 30000000')}),
  CONCAT(DATE_FORMAT(s.ordered_at, '%Y%m%d'), '-', {code(f's.n + {start_no} + 500000000')}),
  CONCAT('8', LPAD(s.n + {start_no}, 11, '0')), k.STYLE_NO, k.STYLE_NM, k.color_nm, k.size_nm, k.image_url, m.MEMBER_NM
FROM {src} s JOIN scl_sku_n k ON k.rn = s.sku_rn JOIN MBR_MEMBER m ON m.MEMBER_ID = s.MEMBER_ID;""", owner=True)
