import { freebieStatus, type OrderFreebie } from "../../lib/orderFreebies";
import styles from "./Checkout.module.css";

export function OrderFreebies({ item, preview = false }: { item?: OrderFreebie | null; preview?: boolean }) {
  return <section className={styles.facts} aria-label={preview ? "Gifts you may receive" : "Complimentary gift"}>
    <h3>{preview ? "Gifts you may receive" : "Complimentary gift"}</h3>
    {item === undefined ? <p>Gift information is currently unavailable.</p> : item === null ? <p>No gift reservation for this {preview ? "quote" : "order"}.</p> : <>
      <p>Gift with purchase</p>
      <p><strong>{item.name}</strong> · Quantity: {item.qty}</p>
      <p>{freebieStatus(item.statusCd, true)}</p>
      {item.waybills.length > 0 ? <ul>{item.waybills.map((w, index) => <li key={index}>Tracking number: {w.trackingNo} · Shipped: {w.shippedAt.replace("T", " ")}</li>)}</ul> : item.statusCd === "SHIPPED" && <p>Tracking number pending</p>}
      {preview && <p>Gift availability will be confirmed when you place your order.</p>}
    </>}
  </section>;
}
