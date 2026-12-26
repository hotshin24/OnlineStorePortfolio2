"use client";

import { PREVIEW_ENABLED } from "@/config/preview";
import { useState } from "react";
import { ymd, ymdHm } from "@/lib/orderStatus";
import { EVENT_TEXT, getEvents, parcelStatus, RECEIVED, type Parcel } from "@/lib/tracking";
import { useList } from "@/components/account/CursorList";
import form from "@/components/ui/Form.module.css";
import { Loading } from "@/components/ui/Loading";
import styles from "./Delivery.module.css";

// 택배 한 개: 지금 상태, 3단계, 송장번호, 접어 둔 기록 (IM-1356 A). 주문 상세, 회수, 로그인 없는 조회(기록 없이, IM-1357 A)가 함께 쓴다.

const STEPS = ["Shipped", "In transit", "Delivered"];
const RETURN_STEPS = ["Collected", "In transit", "Arrived"];

export function ParcelSteps({ step, returning }: { step: 1 | 2 | 3; returning?: boolean }) {
  return (
    <ol className={styles.steps} aria-label={returning ? "Return progress" : "Delivery progress"}>
      {(returning ? RETURN_STEPS : STEPS).map((s, i) => (
        <li key={s} className={i < step ? styles.done : undefined} aria-current={i + 1 === step ? "step" : undefined}>
          {s}
          {i < step && <span className={form.srOnly}> (completed)</span>}
        </li>
      ))}
    </ol>
  );
}

type Props = {
  parcel: Parcel;
  title: string;
  /** 이 택배에 담긴 상품. 택배가 하나면 비운다 */
  items?: string;
  /** 기록을 읽을 주문번호. 비우면 기록을 보이지 않는다 */
  historyOf?: string;
  /** 고객이 보내는 반품 택배: 우리 창고가 도착지다 */
  returning?: boolean;
};

export function ParcelCard({ parcel: p, title, items, historyOf, returning }: Props) {
  const s = parcelStatus(p, returning);
  const id = `pc-${p.trackingNo}`;
  return (
    <article className={styles.parcel} aria-labelledby={id}>
      <h3 id={id}>{title}</h3>
      <p className={styles.status}>{s.text}</p>
      {s.step ? <ParcelSteps step={s.step} returning={returning} /> : <div className={form.notice}>{s.notice}</div>}
      <dl>
        <dt>Carrier</dt>
        <dd>{p.carrierNm}</dd>
        <dt>Tracking number</dt>
        <dd>
          {PREVIEW_ENABLED ? (
            <>Demo tracking number · {p.trackingNo}</>
          ) : p.trackingUrl ? (
            <a href={p.trackingUrl} target="_blank" rel="noopener noreferrer">
              {p.trackingNo}
            </a>
          ) : (
            p.trackingNo
          )}
        </dd>
        {p.deliveredAt ? (
          <>
            <dt>{returning ? "Arrived" : "Delivered"}</dt>
            <dd>{ymd(p.deliveredAt)}</dd>
          </>
        ) : (
          s.step &&
          p.expectedDeliveryDt && (
            <>
              <dt>{returning ? "Expected at our warehouse" : "Expected by"}</dt>
              <dd>{ymd(p.expectedDeliveryDt)}</dd>
            </>
          )
        )}
        {!returning && p.deliveredAt && p.receiptMethodCd && RECEIVED[p.receiptMethodCd] && (
          <>
            <dt>Left at</dt>
            <dd>{RECEIVED[p.receiptMethodCd]}</dd>
          </>
        )}
      </dl>
      {items && <p className={styles.sub}>{items}</p>}
      {historyOf && p.hasHistory && p.trackingNo && <History orderNo={historyOf} trackingNo={p.trackingNo} />}
    </article>
  );
}

/** 접어 둔 기록: 처음 펼칠 때 읽는다 */
function History({ orderNo, trackingNo }: { orderNo: string; trackingNo: string }) {
  const [opened, setOpened] = useState(false);
  return (
    <details className={styles.history} onToggle={(e) => e.currentTarget.open && setOpened(true)}>
      <summary>Tracking history</summary>
      {opened && <Events orderNo={orderNo} trackingNo={trackingNo} />}
    </details>
  );
}

function Events({ orderNo, trackingNo }: { orderNo: string; trackingNo: string }) {
  const list = useList((cursor) => getEvents(orderNo, trackingNo, cursor), (e) => String(e.eventId));
  if (!list.page)
    return list.state === "error" ? (
      <p className={form.alert} role="alert">
        Tracking history couldn&apos;t be loaded.{" "}
        <button type="button" className={form.textLink} onClick={list.retry}>
          Try again
        </button>
      </p>
    ) : (
      <Loading />
    );
  return (
    <>
      {list.page.items.length === 0 ? (
        <p className={styles.sub}>No updates from the carrier yet.</p>
      ) : (
        <ol className={styles.events}>
          {list.page.items.map((e) => (
            <li key={e.eventId}>
              <time dateTime={`${e.occurredAt}+09:00`}>{ymdHm(e.occurredAt)}</time>
              <b>{EVENT_TEXT[e.statusCd] ?? "Update"}</b>
              {e.locationNm && <span lang="ko">{e.locationNm}</span>}
            </li>
          ))}
        </ol>
      )}
      {list.state === "moreError" && (
        <p className={form.alert} role="alert">
          Earlier updates couldn&apos;t be loaded. Please try again.
        </p>
      )}
      {list.page.nextCursor && (
        <button type="button" className={form.textLink} onClick={list.more} disabled={list.state === "busy"}>
          {list.state === "busy" ? "Loading…" : "Show earlier updates"}
        </button>
      )}
      <p className={styles.sub}>Updates come from the carrier and may be delayed.</p>
    </>
  );
}
