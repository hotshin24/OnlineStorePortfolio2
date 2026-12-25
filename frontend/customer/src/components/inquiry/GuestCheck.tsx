"use client";

import { useCallback, useEffect, useRef, useState, type FormEvent } from "react";
import { IdentityDialog } from "@/components/auth/IdentityDialog";
import { closeGuestInquiry, guestDesk, inquiryErrorText, openGuestInquiry, recoverGuestInquiry, sendCode, type Code, type InquiryError } from "@/lib/inquiries";
import { CodeForm } from "@/components/ui/CodeForm";
import { Field } from "@/components/ui/Field";
import form from "@/components/ui/Form.module.css";
import account from "@/components/account/Account.module.css";
import { checkWho, digits } from "./GuestContact";
import { InquiryDetail } from "./InquiryDetail";
import styles from "./Inquiry.module.css";

// 비회원 문의 다시 보기 (G2). 확인 한 번에 그 문의 하나만 열린다. 맞는 문의가 없어도 같은 화면과 같은 말로 넘어간다:
// 여기서 다르게 보이면 남의 번호로 문의가 있는지 알아낼 수 있다.
const NO = /^Q\d{8}-\d{6}$/;

export function GuestCheck() {
  const [no, setNo] = useState("");
  const [mobile, setMobile] = useState("");
  const [errors, setErrors] = useState<{ no?: string; mobile?: string }>({});
  const [code, setCode] = useState<Code | null>(null);
  const [open, setOpen] = useState(false);
  const [lost, setLost] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<InquiryError | null>(null);
  const [verifying, setVerifying] = useState(false);
  const formRef = useRef<HTMLFormElement>(null);
  const inquiryNo = no.trim().toUpperCase();
  const onLost = useCallback(() => setLost(true), []);

  // 뒤로 가기로 되살아난 쪽에 앞 사람의 문의가 남지 않게
  useEffect(() => {
    const back = (e: PageTransitionEvent) => e.persisted && window.location.reload();
    window.addEventListener("pageshow", back);
    return () => window.removeEventListener("pageshow", back);
  }, []);

  async function run(job: () => Promise<void>) {
    setBusy(true);
    setError(null);
    try {
      await job();
    } catch (e) {
      setError(e as InquiryError);
    } finally {
      setBusy(false);
    }
  }
  const ask = () => run(async () => setCode(await sendCode({ purpose: "VIEW", mobile: digits(mobile), inquiryNo })));
  function submit(e: FormEvent) {
    e.preventDefault();
    if (busy) return;
    const bad = { no: NO.test(inquiryNo) ? undefined : "Enter the inquiry number, for example Q20261225-104233.", mobile: checkWho({ name: "", mobile, agreed: true }).mobile };
    setErrors(bad);
    if (bad.no || bad.mobile) return formRef.current?.querySelector<HTMLElement>(`[data-part="${bad.no ? "no" : "mobile"}"] input`)?.focus();
    void ask();
  }
  const leave = () => {
    closeGuestInquiry().catch(() => {}); // 못 끝내도 30분 뒤 서버가 끝낸다
    setOpen(false);
    setLost(false);
    setCode(null);
    setNo("");
    setMobile("");
  };

  const opened = () => (setCode(null), setLost(false), setOpen(true));
  // 남이 일부러 잠가도 주인은 기다리지 않는다: 잠겼거나 그날 문자를 다 쓴 때만 본인인증으로 연다
  const recovery = ["GUEST_CODE_LOCKED", "CODE_DAILY_LIMIT", "RECOVERY_MISMATCH"].includes(error?.code ?? "") && (
    <div className={styles.tip}>
      <p>If this is your inquiry, you can open it now by verifying your identity. The name and mobile number must match the ones you gave us.</p>
      <button type="button" className={account.btnLine} disabled={busy} onClick={() => setVerifying(true)}>
        Verify your identity
      </button>
    </div>
  );
  const dialog = verifying && (
    <IdentityDialog
      method="MOBILE_PHONE"
      purpose="GUEST_INQUIRY_RECOVERY"
      onClose={() => setVerifying(false)}
      onVerified={() => (setVerifying(false), void run(async () => (await recoverGuestInquiry(inquiryNo), opened())))}
    />
  );
  const codeForm = code && (
    <CodeForm
      key={code.codeId}
      intro={<p>If the number and the inquiry match, you&apos;ll get a code.</p>}
      {...code}
      label="Show my inquiry"
      busy={busy}
      error={error && inquiryErrorText(error)}
      onSubmit={(answer) => run(async () => (await openGuestInquiry({ inquiryNo, codeId: code.codeId, code: answer }), opened()))}
      onResend={ask}
    />
  );

  if (open)
    return (
      <>
        <p className={styles.sub}>For your security, this page closes after 30 minutes.</p>
        <button type="button" className={form.textLink} onClick={leave}>
          Done
        </button>
        {lost && (
          <div className={styles.tip}>
            <p role="alert">Please confirm your number again. What you wrote is still here.</p>
            {codeForm ?? (
              <button type="button" className={account.btnLine} disabled={busy} onClick={ask}>
                Send a code
              </button>
            )}
            {!codeForm && error && (
              <p className={form.alert} role="alert">
                {inquiryErrorText(error)}
              </p>
            )}
            {recovery}
            {dialog}
          </div>
        )}
        <InquiryDetail no={inquiryNo} sent={false} desk={guestDesk} onLost={onLost} />
      </>
    );
  if (codeForm)
    return (
      <>
        {codeForm}
        {recovery}
        {dialog}
        <button type="button" className={form.textLink} onClick={() => (setCode(null), setError(null))}>
          Change the number
        </button>
      </>
    );
  return (
    <form ref={formRef} className={styles.form} noValidate onSubmit={submit}>
      <div data-part="no">
        <Field label="Inquiry number (required)" autoComplete="off" maxLength={16} value={no} error={errors.no} onChange={(e) => setNo(e.target.value)} />
      </div>
      <div data-part="mobile">
        <Field label="Mobile number (required)" type="tel" inputMode="numeric" autoComplete="tel" maxLength={13} value={mobile} error={errors.mobile} onChange={(e) => setMobile(e.target.value)} />
      </div>
      {error && (
        <p className={form.alert} role="alert">
          {inquiryErrorText(error)}
        </p>
      )}
      <button type="submit" className={account.btnDarkFull} disabled={busy} aria-busy={busy}>
        {busy ? "Sending a code…" : "Send a code"}
      </button>
      {recovery}
      {dialog}
    </form>
  );
}
