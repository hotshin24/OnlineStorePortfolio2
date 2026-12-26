"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useEffect, useState, type FormEvent } from "react";
import { loginMethods, PROVIDER_NAME, runSocial, socialErrorText, type LoginMethod, type Provider } from "@/lib/social";
import { requestWithdrawal, WITHDRAWAL_REASONS, type WithdrawalView } from "@/lib/account";
import type { ApiError } from "@/lib/auth";
import { formatPrice } from "@/lib/format";
import { INQUIRY_ENABLED } from "@/config/inquiry";
import { ALERTS_ENABLED, WISHLIST_ENABLED } from "@/config/wishlist";
import { getInquirySummary } from "@/lib/inquiries";
import { ymd } from "@/lib/orderStatus";
import { Field } from "@/components/ui/Field";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import form from "@/components/ui/Form.module.css";
import { useAccount } from "./AccountShell";
import styles from "./Account.module.css";
import { Loading } from "@/components/ui/Loading";
import { orLockText } from "@/lib/lockRetry";

// 탈퇴 신청 쪽 /account/delete (구현 IM-515 B: 시안에 없는 쪽을 따로 둠). 비밀번호를 다시 받고(C-298 A), 사유는 고르지 않아도 된다(C-153 B).
// 끝나지 않은 주문·환불이 있으면 확정이 미뤄진다는 안내(C-297 A)와 유예 기간 중 철회를 알린다.
// 소셜만 쓰는 회원은 비밀번호 대신 연결된 제공자로 다시 로그인한다 (고객 15, 구현 IM-925 A): 돌아오면 ?reauth=1, 재확인 쿠키 5분.
export function DeleteAccount() {
  const { me, reloadMe, balance } = useAccount();
  const money = balance === "error" ? null : balance;
  const [reason, setReason] = useState<string | null>(null);
  const [other, setOther] = useState("");
  const [password, setPassword] = useState("");
  const [agree, setAgree] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [done, setDone] = useState<WithdrawalView | null>(null);
  const [reauthDone, setReauthDone] = useState(false);
  const reauthed = useSearchParams().get("reauth") === "1" || reauthDone;
  const [methods, setMethods] = useState<LoginMethod[] | null>(null);
  const [redirecting, setRedirecting] = useState(false);

  useEffect(() => {
    loginMethods()
      .then(setMethods)
      .catch(() => setMethods([]));
  }, []);
  // 유예 중에는 문의를 볼 수 없어, 답을 기다리는 문의가 있으면 미리 알린다. 못 읽어도 탈퇴는 막지 않는다 (CL-214)
  const [waiting, setWaiting] = useState(0);
  useEffect(() => {
    if (INQUIRY_ENABLED) getInquirySummary().then((s) => setWaiting(s.waiting)).catch(() => {});
  }, []);
  const socialOnly = !!methods && methods.length > 0 && !methods.some((m) => m.loginTypeCd === "EMAIL" && m.connected);
  const socials = (methods ?? []).filter((m) => m.connected && m.loginTypeCd !== "EMAIL");

  // 제공자 재확인은 작은 브라우저 창 (구현 IM-931 A). 쪽 이동으로 돌아오면 ?reauth=1
  async function reauth(p: string) {
    setRedirecting(true);
    setError(null);
    try {
      const r = await runSocial(p as Provider, "REAUTH", "/account/delete");
      if (r?.result === "REAUTHED") setReauthDone(true);
    } catch (e) {
      const code = (e as ApiError).code;
      if (code !== "cancelled") setError(socialErrorText(code, p));
    } finally {
      setRedirecting(false);
    }
  }

  if (!me || !methods) return <Loading />;
  const ready = (socialOnly ? reauthed : password.length > 0) && agree && (reason !== "OTHER" || other.trim().length > 0);

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!ready || busy) return;
    setBusy(true);
    setError(null);
    try {
      const w = await requestWithdrawal(socialOnly ? null : password, reason, reason === "OTHER" ? other.trim() : null);
      setDone(w);
      await reloadMe();
    } catch (err) {
      const code = (err as ApiError)?.code;
      setError(
        code === "PASSWORD_MISMATCH"
          ? "Your password is incorrect."
          : code === "LOGIN_LOCKED"
            ? "Your account is locked after too many attempts. Unlock it with identity verification."
            : code === "SOCIAL_REAUTH_REQUIRED"
              ? "Your sign-in check has expired. Please sign in again with your social account."
              : orLockText(code, "We couldn't process your request. Please try again."),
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
        {money?.points && money.points.balanceAmt > 0 && <li>{formatPrice(money.points.balanceAmt)} in points will be removed when your account is deleted.</li>}
        {money?.storeCredit && money.storeCredit.balanceAmt > 0 && (
          <li>
            You have {formatPrice(money.storeCredit.balanceAmt)} in store credit. Please <Link href="/customer-service">contact Customer Service</Link> to withdraw it first.
          </li>
        )}
        {(WISHLIST_ENABLED || ALERTS_ENABLED) && <li>Your {[WISHLIST_ENABLED && "wishlist", ALERTS_ENABLED && "product alerts"].filter(Boolean).join(" and ")} will be deleted.</li>}
        {waiting > 0 && (
          <li>
            You have {waiting} {waiting === 1 ? "question" : "questions"} waiting for a reply. You won&apos;t be able to read our replies online after you ask to delete your account.
          </li>
        )}
        <li>If you sign up again with the same identity, new member benefits may be limited for a while.</li>
      </ul>
      <form className={styles.form} onSubmit={submit}>
        {error && (
          <p className={form.alert} role="alert">
            {error}
          </p>
        )}
        <ListboxSelect size="form" label="Reason for leaving (optional)" placeholder="Reason for leaving (optional)" options={WITHDRAWAL_REASONS} value={reason} onChange={setReason} />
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
        {socialOnly ? (
          reauthed ? (
            <p className={form.notice} role="status">
              Sign-in confirmed. You can delete your account within 5 minutes.
            </p>
          ) : (
            <div className={styles.form}>
              <p className={styles.text}>You sign in with a social account. To confirm it&apos;s you, sign in with it again.</p>
              {socials.map((m) => (
                <button key={m.loginTypeCd} type="button" className={styles.btnLineFull} disabled={redirecting} onClick={() => reauth(m.loginTypeCd)}>
                  {redirecting ? `Waiting for ${PROVIDER_NAME[m.loginTypeCd]}…` : `Confirm with ${PROVIDER_NAME[m.loginTypeCd]}`}
                </button>
              ))}
            </div>
          )
        ) : (
          <Field label="Password" type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} />
        )}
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
