"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { getWithdrawal, passwordNoticeLater, revokeWithdrawal, type WithdrawalView } from "@/lib/account";
import { ymd } from "@/lib/orderStatus";
import form from "@/components/ui/Form.module.css";
import { useAccount } from "./AccountShell";
import { CommunicationPreferences } from "./CommunicationPreferences";
import { SignInMethods } from "./SignInMethods";
import styles from "./Account.module.css";
import { Loading } from "@/components/ui/Loading";
import { orLockText } from "@/lib/lockRetry";

// ① My Profile (시안 .myProfile, 구현 IM-510 A). 탈퇴 유예 중이면 위에 안내와 철회 (C-297 A, IM-240 A),
// 비밀번호 변경 안내 일자가 지났으면 90일 안내 (IM-513 A). Communication Preferences는 IM-514 A로 미뤘다가 IM-534 A로 아래에 둠.
const GRADE: Record<string, string> = { WELCOME: "Welcome", SILVER: "Silver", GOLD: "Gold", PLATINUM: "Platinum", BLACK: "Black" };

export function MyProfile() {
  const { me, reloadMe } = useAccount();
  const [withdrawal, setWithdrawal] = useState<WithdrawalView | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const pending = me?.memberStatusCd === "WITHDRAWAL_PENDING";

  useEffect(() => {
    if (pending) getWithdrawal().then(setWithdrawal).catch(() => setWithdrawal(null));
  }, [pending]);

  async function revoke() {
    setBusy(true);
    setError(null);
    try {
      await revokeWithdrawal();
      setWithdrawal(null);
      await reloadMe();
    } catch (e) {
      setError(orLockText((e as { code?: string })?.code, "We couldn't cancel the deletion. Please try again."));
    } finally {
      setBusy(false);
    }
  }

  async function later() {
    try {
      await passwordNoticeLater();
      await reloadMe();
    } catch {
      // 다음에 다시 보인다
    }
  }

  if (!me) return <Loading />;
  return (
    <>
      {error && (
        <p className={form.alert} role="alert">
          {error}
        </p>
      )}
      {pending && (
        <div className={form.notice} role="status">
          <strong>Account deletion scheduled{withdrawal?.scheduledAt ? ` on ${ymd(withdrawal.scheduledAt)}` : ""}</strong>
          {withdrawal && withdrawal.pendingTransactionCnt! > 0
            ? `You have ${withdrawal.pendingTransactionCnt} order item(s) or refund(s) still in progress. Your account will be deleted after they are finished. `
            : "Until then you can still cancel the deletion. "}
          Most account features are paused while deletion is scheduled.
          {withdrawal?.revocable !== false && (
            <div className={styles.noticeButtons}>
              <button type="button" className={styles.textLink} onClick={revoke} disabled={busy}>
                Cancel deletion
              </button>
            </div>
          )}
        </div>
      )}
      {!pending && me.passwordChangeNoticeDue && (
        <div className={form.notice} role="status">
          <strong>It&apos;s time to change your password</strong>
          For your security, we recommend changing your password every 90 days.
          <div className={styles.noticeButtons}>
            <Link href="/account/edit#password" className={styles.textLink}>
              Change now
            </Link>
            <button type="button" className={styles.textLink} onClick={later}>
              Remind me later
            </button>
          </div>
        </div>
      )}

      <h1 className={styles.title}>
        <strong>My Profile</strong>
        <span>Account Information</span>
      </h1>
      {!pending && (
        <div className={styles.actions}>
          <Link href="/account/edit" className={styles.btnDarkFull}>
            Edit information
          </Link>
          <Link href="/account/edit#password" className={styles.btnDarkFull}>
            Change password
          </Link>
        </div>
      )}
      <dl className={styles.facts}>
        <div>
          <dt>Name</dt>
          <dd>{me.name}</dd>
        </div>
        <div>
          <dt>Email Address</dt>
          <dd>{me.maskedEmail}</dd>
        </div>
        <div>
          <dt>Mobile</dt>
          <dd>{me.maskedMobilePhone ?? "Not registered"}</dd>
        </div>
        <div>
          <dt>Nickname</dt>
          <dd>{me.nickname || "—"}</dd>
        </div>
        <div>
          <dt>Member Number</dt>
          <dd>{me.memberNo}</dd>
        </div>
        <div>
          <dt>Membership Level</dt>
          <dd>{GRADE[me.gradeCd ?? ""] ?? me.gradeCd}</dd>
        </div>
      </dl>
      {!pending && <SignInMethods />}
      {!pending && <CommunicationPreferences />}
      {!pending && (
        <p className={styles.small}>
          <Link href="/account/delete" className={styles.textLink}>
            Delete account
          </Link>
        </p>
      )}
    </>
  );
}
