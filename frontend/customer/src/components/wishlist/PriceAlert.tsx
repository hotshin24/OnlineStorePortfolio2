"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { savedErrorText, setPriceAlert } from "@/lib/wishlist";
import type { ReviewError } from "@/lib/reviews";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import form from "@/components/ui/Form.module.css";
import styles from "./Wishlist.module.css";

// 찜한 상품의 가격 인하 알림 (W5·W6, C-406 조건부 A, IM-1570 A). 상품마다 따로 켜고 처음에는 꺼져 있다. 광고라서 이메일 수신 동의가 있어야 한다.
// sending이 거짓이면 신청만 남고 아직 보내지 않는다. 그 사실을 창과 켠 뒤의 글에 모두 적는다.
const LATER = "We aren't sending these emails yet. Your request is saved for when we start.";

export function PriceAlert({ styleColorId, name, on: first, sending, paused, onMessage }: { styleColorId: number; name: string; on: boolean; sending: boolean; paused: boolean; onMessage: (m: string) => void }) {
  const router = useRouter();
  const [on, setOn] = useState(first);
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [consent, setConsent] = useState(true);
  const [error, setError] = useState<string | null>(null);

  async function save(next: boolean) {
    if (busy) return;
    setBusy(true);
    setError(null);
    onMessage("");
    try {
      await setPriceAlert(styleColorId, next);
      setOn(next);
      setOpen(false);
      onMessage(next ? "Price drop alert is on." : "Price drop alert is off.");
    } catch (e) {
      const err = e as ReviewError;
      if (err.code === "MARKETING_CONSENT_REQUIRED") return setConsent(false);
      if (next) setError(savedErrorText(err));
      else onMessage(savedErrorText(err));
    } finally {
      setBusy(false);
    }
  }

  function press() {
    if (on) return void save(false);
    setConsent(true);
    setError(null);
    onMessage("");
    setOpen(true);
  }

  return (
    <>
      <p className={styles.alert}>
        <button type="button" className={form.textLink} onClick={press} aria-busy={busy || undefined}>
          {on ? "Price drop alert is on · Turn off" : "Email me if the price drops"}
          <span className={form.srOnly}>, {name}</span>
        </button>
        {/* 수신거부하면 켬은 남고 메일만 가지 않는다 (IM-1579 A). 오지 않는 까닭을 적는다 */}
        {on && paused ? (
          <span>
            Paused, because marketing emails are off. Turn them on in <Link href="/account#preferences">Communication Preferences</Link>.
          </span>
        ) : (
          on && !sending && <span>{LATER}</span>
        )}
      </p>
      <ConfirmDialog
        open={open}
        title="Email me if the price drops"
        confirmLabel={consent ? "Turn on alert" : "Communication Preferences"}
        cancelLabel={consent ? "Cancel" : "Close"}
        busy={busy}
        error={error}
        onConfirm={() => (consent ? save(true) : router.push("/account#preferences"))}
        onClose={() => setOpen(false)}
      >
        <p>
          <b>{name}</b>
        </p>
        {consent ? (
          <>
            <p>We&apos;ll email you if this item goes below the price when you saved it. This is a marketing email.</p>
            {!sending && <p>{LATER}</p>}
            <p>You can turn it off here anytime.</p>
          </>
        ) : (
          <p role="alert">Price drop alerts are marketing emails. Turn on marketing by email in Communication Preferences first, then come back to this item.</p>
        )}
      </ConfirmDialog>
    </>
  );
}
