"use client";

import Link from "next/link";
import { useState, type FormEvent } from "react";
import { requestWithdrawal, WITHDRAWAL_REASONS, type WithdrawalView } from "@/lib/account";
import type { ApiError } from "@/lib/auth";
import { ymd } from "@/lib/orderStatus";
import { Field } from "@/components/ui/Field";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import form from "@/components/ui/Form.module.css";
import { useAccount } from "./AccountShell";
import styles from "./Account.module.css";
import { Loading } from "@/components/ui/Loading";

// 탈퇴 신청 쪽 /account/delete (구현 IM-515 B: 시안에 없는 쪽을 따로 둠). 비밀번호를 다시 받고(C-298 A), 사유는 고르지 않아도 된다(C-153 B).
// 끝나지 않은 주문·환불이 있으면 확정이 미뤄진다는 안내(C-297 A)와 유예 기간 중 철회를 알린다.
export function DeleteAccount() {
  const { me, reloadMe } = useAccount();
  const [reason, setReason] = useState<string | null>(null);
  const [other, setOther] = useState("");
  const [password, setPassword] = useState("");
  const [agree, setAgree] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [done, setDone] = useState<WithdrawalView | null>(null);

  if (!me) return <Loading />;
  const ready = password.length > 0 && agree && (reason !== "OTHER" || other.trim().length > 0);

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!ready || busy) return;
    setBusy(true);
    setError(null);
    try {
      const w = await requestWithdrawal(password, reason, reason === "OTHER" ? other.trim() : null);
      setDone(w);
      await reloadMe();
    } catch (err) {
      const code = (err as ApiError)?.code;
      setError(
        code === "PASSWORD_MISMATCH"
          ? "Your password is incorrect."
          : code === "LOGIN_LOCKED"
            ? "Your account is locked after too many attempts. Unlock it with identity verification."
            : "We couldn't process your request. Please try again.",
      );
    } finally {
      setBusy(false);
    }
  }

  const header = (
    <>
      <Link href="/account" className={styles.back}>
        Back
      </Link>
      <h1 className={styles.title}>
        <strong>My Profile</strong>
        <span>Delete Account</span>
      </h1>
    </>
  );

  if (done || me.memberStatusCd === "WITHDRAWAL_PENDING")
    return (
      <>
        {header}
        <div className={form.notice} role="status">
          <strong>Account deletion scheduled{done?.scheduledAt ? ` on ${ymd(done.scheduledAt)}` : ""}</strong>
          {done && done.pendingTransactionCnt! > 0
            ? `You have ${done.pendingTransactionCnt} order item(s) or refund(s) still in progress. Your account will be deleted after they are finished.`
            : "You can cancel the deletion from My Profile until then."}
        </div>
        <Link href="/account" className={styles.btnLine}>
          Go to My Profile
        </Link>
      </>
    );

  return (
    <>
      {header}
      <p className={styles.text}>Before you go, please check what happens when you delete your account:</p>
      <ul className={styles.list}>
        <li>Your account is deleted after a grace period. Until then you can cancel the deletion from My Profile.</li>
        <li>If you have orders or refunds still in progress, the deletion waits until they are finished.</li>
        <li>Order and payment records are kept for the period required by law, then destroyed.</li>
        <li>If you sign up again with the same identity, new member benefits may be limited for a while.</li>
      </ul>
      <form className={styles.form} onSubmit={submit}>
        {error && (
          <p className={form.alert} role="alert">
            {error}
          </p>
        )}
        <ListboxSelect label="Reason for leaving (optional)" placeholder="Reason for leaving (optional)" options={WITHDRAWAL_REASONS} value={reason} onChange={setReason} />
        {reason === "OTHER" && (
          <textarea
            className={styles.textarea}
            aria-label="Tell us more"
            placeholder="Tell us more"
            maxLength={160}
            value={other}
            onChange={(e) => setOther(e.target.value)}
          />
        )}
        <Field label="Password" type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} />
        <label className={form.check}>
          <input type="checkbox" checked={agree} onChange={(e) => setAgree(e.target.checked)} />I understand the above and want to delete my account.
        </label>
        <button type="submit" className={ready ? styles.btnDarkFull : styles.btnLineFull} disabled={!ready || busy}>
          {busy ? "Please wait…" : "Delete account"}
        </button>
      </form>
    </>
  );
}
