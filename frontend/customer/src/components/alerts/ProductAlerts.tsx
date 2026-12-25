"use client";

import Image from "next/image";
import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { mediaSrc } from "@/config/site";
import { day } from "@/lib/day";
import { productHref } from "@/lib/product";
import { cancelAlert, getAlerts, getAlertSettings, requestAlert, settingOf, type AlertError, type AlertRow, type AlertSettings as Settings } from "@/lib/productAlerts";
import { savedErrorText } from "@/lib/wishlist";
import { CursorList, useList } from "@/components/account/CursorList";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import form from "@/components/ui/Form.module.css";
import account from "@/components/account/Account.module.css";
import { AlertSettings } from "./AlertSettings";
import styles from "./ProductAlerts.module.css";

// 내 상품 알림 (A2, IM-1563 A). 하나를 그만 받으려면 신청 취소, 한동안 쉬려면 종류별 설정 (IM-1578 A).
const waiting = (a: AlertRow) => a.status === "WAITING" || a.status === "SEND_REQUESTED";
const label = (a: AlertRow) => [a.styleNm, a.colorDisplayNm, a.sizeCd].filter(Boolean).join(", ");

export function ProductAlerts() {
  const list = useList<AlertRow>(getAlerts, (a) => String(a.alertId));
  const [asking, setAsking] = useState<AlertRow | null>(null);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");
  const [error, setError] = useState<string | null>(null);
  // 읽지 못하면 설정 구역만 없고 목록은 그대로
  const [settings, setSettings] = useState<Settings | null>(null);
  const load = useCallback(() => void getAlertSettings().then(setSettings, () => setSettings(null)), []);
  useEffect(load, [load]);

  async function run(work: () => Promise<unknown>, done: string) {
    if (busy) return;
    setBusy(true);
    setMessage("");
    setError(null);
    try {
      await work();
      setAsking(null);
      setMessage(done);
      list.retry();
    } catch (e) {
      const text = savedErrorText(e as AlertError);
      if (asking) setError(text);
      else setMessage(text);
    } finally {
      setBusy(false);
    }
  }
  const again = (a: AlertRow) => run(() => requestAlert(a.type === "RESTOCK" ? { type: "RESTOCK", skuId: a.skuId! } : { type: "LAUNCH", styleColorId: a.styleColorId }, "PRODUCT_DETAIL"), "Alert is on again.");

  return (
    <>
      <h1 className={account.title}>
        <strong>Product Alerts</strong>
      </h1>
      <p className={account.text}>We&apos;ll message your registered mobile number once per alert.</p>
      {settings && <AlertSettings settings={settings} onChange={setSettings} onStale={load} />}
      <p className={message ? form.notice : styles.quiet} role="status">
        {message}
      </p>
      <CursorList list={list} className={styles.list} failed="Your alerts couldn't be loaded." empty="You don't have any product alerts.">
        {list.page?.items.map((a) => {
          const href = a.available && a.styleNo ? productHref(a.styleNo, a.colorCd) : null;
          return (
            <li key={a.alertId}>
              <article className={styles.row} aria-labelledby={`al-${a.alertId}`}>
                <div className={styles.thumb}>{a.thumbnailUrl && <Image src={mediaSrc(a.thumbnailUrl)!} alt="" fill sizes="80px" unoptimized />}</div>
                <div className={styles.side}>
                  <p className={styles.sub}>{a.type === "RESTOCK" ? "Back in stock" : "Launch"}</p>
                  <h2 id={`al-${a.alertId}`}>{href ? <Link href={href}>{a.styleNm}</Link> : a.styleNm}</h2>
                  <p className={styles.sub}>{[a.colorDisplayNm, a.sizeCd].filter(Boolean).join(" · ")}</p>
                  <p>{state(a)}</p>
                  {a.status === "WAITING" && settings && !settings[settingOf(a.type)] && <p className={styles.sub}>Paused. Turn on {a.type === "RESTOCK" ? "back in stock" : "launch"} alerts to get this.</p>}
                  {!a.available && <p className={styles.sub}>This item is no longer available.</p>}
                  {a.status === "FAILED" && (
                    <p className={styles.sub}>
                      Check your mobile number in <Link href="/account/edit">Edit Information</Link>.
                    </p>
                  )}
                  <div className={styles.buttons}>
                    {!waiting(a) && a.canRequestAgain && (
                      <button type="button" className={form.textLink} disabled={busy} onClick={() => again(a)}>
                        Ask again<span className={form.srOnly}> for {label(a)}</span>
                      </button>
                    )}
                    <button type="button" className={form.textLink} disabled={busy} onClick={() => (waiting(a) ? (setError(null), setAsking(a)) : void run(() => cancelAlert(a.alertId), "Removed."))}>
                      {waiting(a) ? "Cancel" : "Remove"}
                      <span className={form.srOnly}> alert for {label(a)}</span>
                    </button>
                  </div>
                </div>
              </article>
            </li>
          );
        })}
      </CursorList>
      {!!list.page?.items.length && <p className={styles.sub}>Sent alerts are removed from this list after a while.</p>}
      <ConfirmDialog open={asking !== null} title="Cancel this alert?" confirmLabel="Cancel alert" cancelLabel="Keep it" busy={busy} error={error} onConfirm={() => run(() => cancelAlert(asking!.alertId), "Your alert is canceled.")} onClose={() => setAsking(null)}>
        <p>We won&apos;t message you about {asking && label(asking)}.</p>
      </ConfirmDialog>
    </>
  );
}

function state(a: AlertRow): string {
  switch (a.status) {
    case "WAITING":
      // 발매의 expiresAt은 기다림이 끝나는 날이 아니라 보관 날짜다
      return `Waiting · Requested on ${day(a.requestedAt)}${a.type === "RESTOCK" && a.expiresAt ? ` · Ends on ${day(a.expiresAt)}` : ""}`;
    case "SEND_REQUESTED":
      return "Sending your message";
    case "SENT":
      return a.sentAt ? `Sent on ${day(a.sentAt)}` : "Sent";
    default:
      return "We couldn't reach you.";
  }
}
