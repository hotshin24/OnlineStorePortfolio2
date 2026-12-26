import { freebieStatus, type OrderFreebie } from "../lib/orderFreebies";
import styles from "./ui/Page.module.css";
import table from "./ui/Table.module.css";

export function OrderFreebies({ item }: { item?: OrderFreebie | null }) {
  return <section className={styles.block} aria-label="사은품 지급·배송">
    <h2>사은품 지급·배송</h2>
    {item === undefined ? <p>사은품 정보를 제공하지 않는 응답입니다. 지급 여부를 확인할 수 없습니다.</p> : item === null ? <p>사은품 예약 기록 없음</p> : <div className={table.wrap}><table className={table.table}>
      <thead><tr><th scope="col">사은품 이름</th><th scope="col">수량</th><th scope="col">상태</th><th scope="col">송장·발송 일시</th></tr></thead>
      <tbody><tr><td>{item.name}</td><td>{item.qty}</td><td>{freebieStatus(item.statusCd)}</td><td>{item.waybills.length > 0 ? <ul>{item.waybills.map((w, index) => <li key={index}>{w.trackingNo} · {w.shippedAt.replace("T", " ")}</li>)}</ul> : item.statusCd === "SHIPPED" ? "송장 확인 중" : "—"}</td></tr></tbody>
    </table></div>}
  </section>;
}
