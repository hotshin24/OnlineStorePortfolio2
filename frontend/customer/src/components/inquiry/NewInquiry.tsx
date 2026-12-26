"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { TOPIC, TOPIC_GROUP } from "@/config/inquiry";
import { day } from "@/lib/day";
import { getOptions, postInquiry, type InquiryError, type NewInquiry as Draft, type Options } from "@/lib/inquiries";
import { getOrder, listOrders, type OrderSummary, type OrderView } from "@/lib/order";
import { ChoiceChips } from "@/components/ui/ChoiceChips";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import { Field } from "@/components/ui/Field";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import { Loading } from "@/components/ui/Loading";
import form from "@/components/ui/Form.module.css";
import account from "@/components/account/Account.module.css";
import { Photos, SendError, TextArea } from "./Parts";
import { useLeaveGuard } from "./useLeaveGuard";
import { usePhotos } from "./usePhotos";
import styles from "./Inquiry.module.css";

// 문의 쓰기 (S4, IM-1360 A·1362 A). 고객이 직접 할 수 있는 일(반품, 취소)은 링크로 알리되 문의도 그대로 받는다.
// 답이 언제 올지는 약속하지 않는다 (CL-211 A).

const LIST = "/account/inquiries";
const DAMAGE = "DELIVERY_SHORTAGE_DAMAGE", REPAIR = "AFTER_SERVICE";
const NO_ORDER = ["MEMBER", "ETC"];
const KINDS = [{ value: "", label: "Nothing wrong" }, { value: "SHORTAGE", label: "Didn't arrive" }, { value: "DAMAGE", label: "Damaged" }];

export type Start = { type?: string; orderNo?: string; styleNo?: string; from?: string };
type Report = Record<string, { kind: string; qty: string }>;

const itemsOf = (o: OrderView | null) => (o?.items ?? []).map((i) => ({ no: i.orderItemNo!, qty: (i.orderQty ?? 0) - (i.canceledQty ?? 0), name: [i.styleNm, i.colorDisplayNm, i.sizeNm].filter(Boolean).join(" · ") }));
const monthsAgo = (n: number) => {
  const d = new Date();
  d.setMonth(d.getMonth() - n);
  return d.toLocaleDateString("en-CA");
};

export function NewInquiry({ start }: { start: Start }) {
  const [options, setOptions] = useState<Options | null>(null);
  const [failed, setFailed] = useState<InquiryError | null>(null);
  const [tries, setTries] = useState(0);
  useEffect(() => {
    let on = true;
    getOptions()
      .then((o) => on && setOptions(o))
      .catch((e) => on && setFailed(e));
    return () => {
      on = false;
    };
  }, [tries]);
  if (options) return <Editor options={options} start={start} />;
  if (!failed) return <Loading />;
  return (
    <>
      <Title />
      <SendError e={failed.status === 0 ? { status: 500 } : failed} />
      <button type="button" className={account.btnLine} onClick={() => (setFailed(null), setTries(tries + 1))}>
        Try again
      </button>
    </>
  );
}

function Title() {
  return (
    <>
      <Link href={LIST} className={account.back}>
        Back
      </Link>
      <h1 className={account.title}>
        <strong>My Inquiries</strong>
        <span>Ask a Question</span>
      </h1>
    </>
  );
}

function Editor({ options, start }: { options: Options; start: Start }) {
  const router = useRouter();
  const formRef = useRef<HTMLFormElement>(null);
  const [type, setType] = useState(options.types.some((t) => t.code === start.type) ? start.type! : "");
  const [orders, setOrders] = useState<OrderSummary[] | null>(null);
  const [orderNo, setOrderNo] = useState(start.orderNo ?? "");
  const [order, setOrder] = useState<OrderView | null>(null);
  const [itemNo, setItemNo] = useState("");
  const [report, setReport] = useState<Report>({});
  const [styleNo, setStyleNo] = useState(start.styleNo ?? "");
  const [title, setTitle] = useState("");
  const [body, setBody] = useState("");
  const pics = usePhotos(options.photoMax, options.photoMaxBytes);
  const [errors, setErrors] = useState<Record<string, string | undefined>>({});
  const [error, setError] = useState<InquiryError | null>(null);
  const [busy, setBusy] = useState(false);
  const [leave, setLeave] = useLeaveGuard(!busy && (title !== "" || body !== "" || pics.photos.length > 0));

  useEffect(() => {
    let on = true;
    listOrders(monthsAgo(12), monthsAgo(0))
      .then((o) => on && setOrders(o))
      .catch(() => on && setOrders([]));   // 주문을 못 읽어도 주문 없이 물을 수 있다
    return () => {
      on = false;
    };
  }, []);
  useEffect(() => {
    if (!orderNo) return;
    let on = true;
    getOrder(orderNo)
      .then((o) => on && setOrder(o))
      .catch(() => on && setErrors((x) => ({ ...x, order: "We couldn't load this order. Please choose it again." })));
    return () => {
      on = false;
    };
  }, [orderNo]);

  const group = options.types.find((t) => t.code === type)?.group;
  const asksOrder = !!group && !NO_ORDER.includes(group);
  const damage = type === DAMAGE;
  const chosen = asksOrder && orderNo ? orderNo : "";
  const items = itemsOf(order?.orderNo === chosen ? order : null).filter((i) => i.qty > 0);
  const asksStyle = !chosen && (type === REPAIR || type === "PRODUCT_INFO");
  const groupOrder = Object.keys(TOPIC_GROUP);
  const topics = [...options.types]
    .sort((a, b) => groupOrder.indexOf(a.group) - groupOrder.indexOf(b.group))
    .map((t) => ({ value: t.code, label: TOPIC[t.code] ?? t.englishName }));
  // 결제하지 않은 주문은 받을 것이 없어 미수령·훼손 신고에서 뺀다
  const listed = (orders ?? []).filter((o) => o.orderStatusCd !== "PAYMENT_EXPIRED" && !(damage && o.orderStatusCd === "PAYMENT_PENDING"));
  const orderOptions = [
    ...(damage ? [] : [{ value: "", label: "No particular order" }]),
    ...(chosen && !listed.some((o) => o.orderNo === chosen) ? [{ value: chosen, label: `Order ${chosen}` }] : []),
    ...listed.map((o) => {
      const more = (o.orderItemCnt ?? 1) - 1;
      const name = (o.representativeProductNm ?? "").replace(/ 외 \d+건$/, "");
      return { value: o.orderNo!, label: `${day(o.orderedAt!)} · ${name}${more > 0 ? ` + ${more} more` : ""}` };
    }),
  ];

  function pickOrder(no: string) {
    setOrderNo(no);
    setItemNo("");
    setReport({});
    setErrors({});
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (busy || pics.picking) return;
    const lines = items.flatMap((i) => (report[i.no]?.kind ? [{ orderItemNo: i.no, kind: report[i.no].kind as "SHORTAGE" | "DAMAGE", qty: Number(report[i.no].qty) }] : []));
    const bad = {
      type: type ? undefined : "Choose a topic.",
      order: damage && !chosen ? "Choose the order." : undefined,
      report: damage && chosen && lines.length === 0 ? "Choose the item that's missing or damaged." : undefined,
      item: type === REPAIR && chosen && !itemNo ? "Choose the item to repair." : undefined,
      style: type === REPAIR && !chosen && !styleNo.trim() ? "Choose the order, or enter the product number." : undefined,
      title: title.trim() ? undefined : "Enter a title.",
      body: body.trim() ? undefined : "Enter your question.",
    };
    setErrors(bad);
    setError(null);
    const first = Object.entries(bad).find(([, v]) => v)?.[0];
    if (first) return formRef.current?.querySelector<HTMLElement>(`[data-part="${first}"] :is(button, input, textarea)`)?.focus();
    if (pics.bytes + 1024 * 1024 > options.requestMaxBytes) return setError({ status: 413 });
    const draft: Draft = {
      type,
      title: title.trim(),
      body: body.trim(),
      ...(chosen ? { orderNo: chosen } : {}),
      ...(chosen && itemNo && !damage ? { orderItemNo: itemNo } : {}),
      ...(asksStyle && styleNo.trim() ? { styleNo: styleNo.trim().toUpperCase() } : {}),
      ...(damage ? { deliveryReport: lines } : {}),
      ...(start.from ? { parentInquiryNo: start.from } : {}),
    };
    pics.mark();
    setBusy(true);
    try {
      const saved = await postInquiry(draft, pics.blobs);
      router.push(`${LIST}/${encodeURIComponent(saved.inquiryNo)}?sent=1`);
    } catch (x) {
      const err = x as InquiryError;
      if (err.code === "INQUIRY_PHOTO_INVALID") pics.mark(err.photoIndex, err.reason);
      setError(err);
      setBusy(false);
    }
  }

  const problem = (k: string) =>
    errors[k] && (
      <p className={styles.error} role="alert">
        {errors[k]}
      </p>
    );
  const detail = `/account/orders/${encodeURIComponent(chosen)}`;

  return (
    <>
      <Title />
      <form ref={formRef} className={styles.form} noValidate onSubmit={submit}>
        {start.from && <p className={styles.sub}>This follows your inquiry {start.from}.</p>}
        <div data-part="type">
          <ListboxSelect size="form" label="Topic (required)" placeholder="Choose a topic" options={topics} value={type || null} onChange={(v) => (setType(v), setErrors({}), setItemNo(""), setReport({}))} />
          {problem("type")}
        </div>

        {asksOrder && (
          <div data-part="order">
            <ListboxSelect size="form" label={damage ? "Order (required)" : "Order"} placeholder={orders ? "Choose an order" : "Loading your orders…"} disabled={!orders} options={orderOptions} value={damage && !chosen ? null : chosen} onChange={pickOrder} />
            {orders && damage && orderOptions.length === 0 && <p className={styles.sub}>We couldn&apos;t find an order from the last 12 months. Please choose another topic.</p>}
            {problem("order")}
          </div>
        )}
        {type === "RETURN" && (
          <p className={styles.tip}>You can request a return yourself in your order details. {chosen ? <Link href={detail}>Go to this order</Link> : <Link href="/account/orders">Order and Returns</Link>}</p>
        )}
        {type === "ORDER_CHANGE" && chosen && order?.orderNo === chosen && order.cancelable && (
          <p className={styles.tip}>
            You can cancel this order in your order details. <Link href={detail}>Go to this order</Link>
          </p>
        )}

        {!damage && items.length > 0 && (
          <div data-part="item">
            <ChoiceChips name="iq-item" legend="Item" options={[{ value: "", label: "The whole order" }, ...items.map((i) => ({ value: i.no, label: i.name }))]} value={itemNo} onChange={setItemNo} />
            {problem("item")}
          </div>
        )}
        {damage && items.length > 0 && (
          <fieldset className={`${form.fieldset} ${styles.report}`} data-part="report">
            <legend className={form.legend}>What&apos;s wrong? (required)</legend>
            {items.map((i) => {
              const r = report[i.no];
              return (
                <div key={i.no} className={styles.line}>
                  <ChoiceChips name={`iq-${i.no}`} legend={i.name} options={KINDS} value={r?.kind ?? ""} onChange={(kind) => setReport((x) => ({ ...x, [i.no]: { kind, qty: x[i.no]?.qty ?? "1" } }))} />
                  {r?.kind && (
                    <ListboxSelect
                      label="Quantity"
                      className={styles.qty}
                      options={Array.from({ length: i.qty }, (_, k) => ({ value: String(k + 1), label: String(k + 1) }))}
                      value={r.qty}
                      onChange={(qty) => setReport((x) => ({ ...x, [i.no]: { kind: r.kind, qty } }))}
                    />
                  )}
                </div>
              );
            })}
            {problem("report")}
            <p className={styles.sub}>Received a different item? Choose &ldquo;Didn&apos;t arrive&rdquo; for the item you ordered and tell us what you received.</p>
          </fieldset>
        )}
        {asksStyle && (
          <div data-part="style">
            <Field label={type === REPAIR ? "Product number" : "Product number (optional)"} maxLength={30} value={styleNo} error={errors.style} onChange={(e) => setStyleNo(e.target.value)} />
          </div>
        )}

        <div data-part="title">
          <Field label="Title (required)" maxLength={options.titleMax} value={title} error={errors.title} onChange={(e) => setTitle(e.target.value)} />
        </div>
        <div data-part="body">
          <TextArea id="iq-body" label="Your question (required)" max={options.bodyMax} value={body} error={errors.body} onChange={setBody} />
        </div>
        <Photos pics={pics} max={options.photoMax} />
        {error && <SendError e={error} />}
        <button type="submit" className={account.btnDarkFull} disabled={busy || pics.picking}>
          {busy ? "Sending…" : "Send"}
        </button>
      </form>
      <ConfirmDialog open={leave !== null} title="Leave without sending?" confirmLabel="Leave" cancelLabel="Stay" onConfirm={() => (setLeave(null), router.push(leave!))} onClose={() => setLeave(null)}>
        <p>What you wrote and the photos you added will be lost.</p>
      </ConfirmDialog>
    </>
  );
}
