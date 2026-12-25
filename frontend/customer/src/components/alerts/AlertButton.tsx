"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState, type ReactNode } from "react";
import { day } from "@/lib/day";
import { alertIdOf, alertsOn, buyableNow, cancelAlert, getAlertSettings, putAlertSettings, requestAlert, settingOf, type AlertError, type AlertSettings, type AlertSource, type AlertTarget } from "@/lib/productAlerts";
import { savedErrorText } from "@/lib/wishlist";
import { useSignedInAction } from "@/components/layout/useSignedInAction";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import button from "@/components/ui/Button.module.css";
import form from "@/components/ui/Form.module.css";
import styles from "./ProductAlerts.module.css";

// 재입고·발매 알림 단추와 신청 창 (A1, IM-1562 A). 상품 상세, 찜 목록, 장바구니가 함께 쓴다.
// 고객이 이 상품 하나를 알려 달라고 한 것이라 광고 수신 동의와 다르다. 구매를 약속하지 않는다.
type Props = { target: AlertTarget; name: string; source: AlertSource; link?: boolean; onMessage: (m: ReactNode) => void };

export function AlertButton({ target, name, source, link = false, onMessage }: Props) {
  const router = useRouter();
  const alertId = alertIdOf(alertsOn.use(), target);
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const restock = target.type === "RESTOCK";
  // 이 종류를 쉬는 중이면 신청해도 오지 않으므로, 알리고 함께 켠다 (IM-1578 A)
  const [paused, setPaused] = useState<AlertSettings | null>(null);

  async function turnOn() {
    setBusy(true);
    setError(null);
    try {
      if (paused) await putAlertSettings({ ...paused, [settingOf(target.type)]: true });
      const a = await requestAlert(target, source);
      setOpen(false);
      onMessage(
        <>
          Alert is on{restock && a.expiresAt ? ` until ${day(a.expiresAt)}` : ""}. See your <Link href="/account/alerts">Product Alerts</Link>.
        </>,
      );
    } catch (e) {
      const err = e as AlertError;
      setError(err.code === "PRODUCT_ALERT_NOT_SOLD_OUT" && restock && (await buyableNow(target.skuId)) ? "Good news, this size is back in stock." : savedErrorText(err));
      if (err.status === 409 || err.status === 404) router.refresh();
    } finally {
      setBusy(false);
    }
  }

  async function turnOff() {
    if (busy) return;
    setBusy(true);
    onMessage("");
    try {
      await cancelAlert(alertId!);
      onMessage("Your alert is canceled.");
    } catch (e) {
      onMessage(savedErrorText(e as AlertError));
    } finally {
      setBusy(false);
    }
  }

  const press = useSignedInAction(() => {
    if (alertId) return void turnOff();
    onMessage("");
    setError(null);
    setPaused(null);
    setOpen(true);
    getAlertSettings().then((s) => !s[settingOf(target.type)] && setPaused(s), () => {});
  });
  const text = alertId ? (restock ? "Alert is on · Cancel" : "Launch alert is on · Cancel") : restock ? "Notify me when it's back" : "Notify me at launch";
  return (
    <>
      <button type="button" className={link ? form.textLink : `${button.btn} ${alertId ? button.line : button.dark} ${button.full} ${styles.wrap}`} onClick={press} aria-busy={busy || undefined}>
        {text}
        <span className={form.srOnly}>, {name}</span>
      </button>
      <ConfirmDialog open={open} title={restock ? "Notify me when it's back" : "Notify me at launch"} confirmLabel="Turn on alert" busy={busy} error={error} onConfirm={turnOn} onClose={() => setOpen(false)}>
        <p>
          <b>{name}</b>
        </p>
        <p>
          {restock
            ? "We'll message your registered mobile number once when this size is back. It doesn't reserve the item, and it may sell out again."
            : "We'll message your registered mobile number once when this color goes on sale."}
        </p>
        {paused && <p role="status">{restock ? "Back in stock" : "Launch"} alerts are off. Turning this on will switch them back on.</p>}
        <p>You can cancel anytime in Product Alerts.</p>
      </ConfirmDialog>
    </>
  );
}
