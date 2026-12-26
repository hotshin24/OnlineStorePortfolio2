// 정책·상태 정의서에서 작성한 원천 SQL. 서버 매퍼와 집계 테이블을 사용하지 않는다.
const excluded = `NOT EXISTS (SELECT 1 FROM ORD_MEMBER_ORDER_DETAIL d WHERE d.ORDER_ID=o.ORDER_ID AND d.ORDER_TEST_ACCOUNT_YN='Y')`;
function dates(...values) {
  if(values.some(x=>typeof x!=='string'||!/^\d{4}-\d{2}-\d{2}$/.test(x)||!Number.isFinite(Date.parse(`${x}T00:00:00Z`))||new Date(`${x}T00:00:00Z`).toISOString().slice(0,10)!==x))throw Error('잘못된 SQL 날짜');
}
export function channelSql(p) {
  dates(p.from,p.until);
  return `SELECT COALESCE(JSON_ARRAYAGG(JSON_OBJECT('key',k,'value',CAST(v AS CHAR))),JSON_ARRAY()) FROM (
    SELECT k,SUM(v) v FROM (
      SELECT o.SALES_CHANNEL_CD k,o.PAYMENT_AMT+o.DEPOSIT_USED_AMT+o.POINT_USED_AMT v FROM ORD_ORDER o
      WHERE o.PAYMENT_COMPLETED_AT>='${p.from}' AND o.PAYMENT_COMPLETED_AT<'${p.until}' AND ${excluded}
      UNION ALL SELECT o.SALES_CHANNEL_CD,-f.REFUND_TOTAL_AMT FROM PAY_REFUND_REQUEST f JOIN ORD_ORDER o ON o.ORDER_ID=f.ORDER_ID
      WHERE f.COMPLETED_AT>='${p.from}' AND f.COMPLETED_AT<'${p.until}' AND f.REFUND_REQUEST_STATUS_CD='COMPLETED'
      AND o.PAYMENT_COMPLETED_AT IS NOT NULL AND ${excluded}
    ) movements GROUP BY k) totals`;
}
export function aiSql(p, calls=false) {
  dates(p.from,p.until);
  const query=calls
    ? `SELECT IF(v.MODEL_VENDOR_CD='FAKE','test','real') k,COUNT(*) v FROM SYS_AI_MODEL_CALL c JOIN SYS_AI_RUN r ON r.AI_RUN_ID=c.AI_RUN_ID JOIN SYS_AI_AGENT_VERSION v ON v.AI_AGENT_VERSION_ID=r.AI_AGENT_VERSION_ID WHERE r.ACCEPTED_AT>='${p.from}' AND r.ACCEPTED_AT<'${p.until}' GROUP BY k`
    : `SELECT v.AI_AGENT_CD k,COUNT(*) v FROM SYS_AI_RUN r JOIN SYS_AI_AGENT_VERSION v ON v.AI_AGENT_VERSION_ID=r.AI_AGENT_VERSION_ID WHERE r.ACCEPTED_AT>='${p.from}' AND r.ACCEPTED_AT<'${p.until}' AND (r.EXPECTED_COST_AMT>0 OR r.CHILD_SN=0 AND r.AI_BUDGET_TYPE_CD<>'TEST') GROUP BY k`;
  return `SELECT COALESCE(JSON_ARRAYAGG(JSON_OBJECT('key',k,'value',CAST(v AS CHAR))),JSON_ARRAY()) FROM (${query}) totals`;
}
export async function grouped(sql, query) {
  const [json]=await sql(query), rows=JSON.parse(json);
  if(!Array.isArray(rows) || rows.some(r=>typeof r.key!=='string'||typeof r.value!=='string')) throw Error('집계 형식');
  const map=new Map();
  for(const r of rows){if(map.has(r.key))throw Error('중복 키');map.set(r.key,r.value);}
  return map;
}
export function groupedCompare(result, compare, label, api, db, missingZero=false) {
  for(const key of new Set([...api.keys(),...db.keys()])) result.push(compare(`${label}/${key}`,api.get(key)??(missingZero?'0':null),db.get(key)??'0'));
  if(!api.size&&!db.size)result.push(compare(`${label}/자료 없음`,0,0));
}
export const stockSql = `SELECT COALESCE(SUM(FIRST_GENERAL_ORDERABLE_AT IS NOT NULL AND GREATEST(NORMAL_QTY-RESERVED_QTY-ALLOCATED_QTY-SAFETY_STOCK_QTY,0)=0),0),COALESCE(SUM(GREATEST(NORMAL_QTY-RESERVED_QTY-ALLOCATED_QTY-SAFETY_STOCK_QTY,0) BETWEEN 1 AND 5),0) FROM INV_STOCK`;
export const readySql = `SELECT COALESCE(SUM(SHIPMENT_REQUEST_STATUS_CD='READY'),0),COALESCE(SUM(SHIPMENT_REQUEST_STATUS_CD='WAREHOUSE_WORKING'),0) FROM DLV_SHIPMENT_REQUEST`;
export const exceptionSql = `SELECT COUNT(*) FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_STATUS_CD='CHECKING'`;
export function trendSql(from, until, delivered=false) {
  dates(from,until);
  const table=delivered?'DLV_SHIPMENT_WAYBILL':'DLV_SHIPMENT', col=delivered?'DELIVERED_AT':'SHIPPED_AT';
  return `SELECT COALESCE(JSON_ARRAYAGG(JSON_OBJECT('key',k,'value',CAST(v AS CHAR))),JSON_ARRAY()) FROM (SELECT DATE_FORMAT(${col},'%Y-%m-%d') k,COUNT(*) v FROM ${table} WHERE ${col}>='${from}' AND ${col}<'${until}' AND ${delivered?"SHIPMENT_WAYBILL_STATUS_CD<>'WAYBILL_CANCELED'":"SHIPMENT_STATUS_CD<>'DISPATCH_VOIDED'"} GROUP BY DATE_FORMAT(${col},'%Y-%m-%d')) totals`;
}
