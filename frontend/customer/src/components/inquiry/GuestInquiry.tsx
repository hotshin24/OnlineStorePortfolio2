"use client";

import Link from "next/link";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { TOPIC } from "@/config/inquiry";
import { getGuestOptions, inquiryErrorText, postGuestInquiry, sendCode, type Code, type InquiryError } from "@/lib/inquiries";
import { useSession } from "@/components/layout/session";
import { CodeForm } from "@/components/ui/CodeForm";
import { Field } from "@/components/ui/Field";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import { Loading } from "@/components/ui/Loading";
import form from "@/components/ui/Form.module.css";
import account from "@/components/account/Account.module.css";
import { checkWho, digits, GuestContact, masked, NOBODY, type WhoErrors } from "./GuestContact";
import { Photos, TextArea } from "./Parts";
import { usePhotos } from "./usePhotos";
import styles from "./Inquiry.module.css";

// 비회원 문의 (G1, CL-221 A, IM-1573 A): 글을 다 쓴 뒤 휴대폰을 확인한다.
// 확인 전에는 번호만 서버로 가고, 글·이름·사진은 이 화면의 메모리에만 있다(저장소에도 두지 않는다). 확인 번호와 함께 한 번에 보낸다.
type Options = Awaited<ReturnType<typeof getGuestOptions>>;
const STEPS = ["Your question", "Confirm your number", "Done"];

export function GuestInquiry() {
  const [options, setOptions] = useState<Options | null>(null);
  const [failed, setFailed] = useState<InquiryError | null>(null);
  const [tries, setTries] = useState(0);
  useEffect(() => {
    let on = true;
    getGuestOptions()
      .then((o) => on && setOptions(o))
      .catch((e) => on && setFailed(e));
    return () => {
      on = false;
    };
  }, [tries]);
  if (options) return <Editor options={options} />;
  if (!failed) return <Loading />;
  return (
    <p className={form.alert} role="alert">
      {inquiryErrorText(failed.status === 0 ? { status: 500 } : failed)}{" "}
      <button type="button" className={form.textLink} onClick={() => (setFailed(null), setTries(tries + 1))}>
        Try again
      </button>
    </p>
  );
}

function Editor({ options }: { options: Options }) {
  const session = useSession();
  const formRef = useRef<HTMLFormElement>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  const [type, setType] = useState("");
  const [title, setTitle] = useState("");
  const [body, setBody] = useState("");
  const [who, setWho] = useState(NOBODY);
  const pics = usePhotos(options.photoMax, options.photoMaxBytes);
  const [errors, setErrors] = useState<WhoErrors & Partial<Record<"type" | "title" | "body", string>>>({});
  const [code, setCode] = useState<Code | null>(null);
  const [done, setDone] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<InquiryError | null>(null);
  const [copied, setCopied] = useState(false);
  const step = done ? 2 : code ? 1 : 0;
  useEffect(() => {
    if (step > 0) heading.current?.focus();
  }, [step]);

  async function ask() {
    setBusy(true);
    setError(null);
    try {
      setCode(await sendCode({ purpose: "SUBMIT", mobile: digits(who.mobile) }));
    } catch (e) {
      setError(e as InquiryError);
    } finally {
      setBusy(false);
    }
  }
  function next(e: FormEvent) {
    e.preventDefault();
    if (busy || pics.picking) return;
    const bad = { type: type ? undefined : "Choose a topic.", title: title.trim() ? undefined : "Enter a title.", body: body.trim() ? undefined : "Enter your question.", ...checkWho(who) };
    setErrors(bad);
    setError(null);
    const first = Object.entries(bad).find(([, v]) => v)?.[0];
    if (first) return formRef.current?.querySelector<HTMLElement>(`[data-part="${first}"] :is(button, input, textarea)`)?.focus();
    if (pics.bytes + 1024 * 1024 > options.requestMaxBytes) return setError({ status: 413 });
    void ask();
  }
  async function send(answer: string) {
    setBusy(true);
    setError(null);
    pics.mark();
    try {
      const r = await postGuestInquiry({ type, title: title.trim(), body: body.trim(), name: who.name.trim(), mobile: digits(who.mobile), agreementVersion: options.agreementVersion, codeId: code!.codeId, code: answer }, pics.blobs);
      setDone(r.inquiryNo);
    } catch (e) {
      const err = e as InquiryError;
      if (err.code === "INQUIRY_PHOTO_INVALID") {
        pics.mark(err.photoIndex, err.reason);
        setCode(null); // 사진을 고치러 앞 단계로. 쓴 글은 그대로 있다
      }
      setError(err);
    } finally {
      setBusy(false);
    }
  }

  const problem = error && (
    <>
      {inquiryErrorText(error)}
      {error.status === 0 && " Please try again."} {error.code?.startsWith("CODE_") && error.code !== "CODE_INVALID" && error.code !== "CODE_EXPIRED" && <Link href="/customer-service">Contact Us</Link>}
    </>
  );

  return (
    <>
      <ol className={styles.steps} aria-label="Steps">
        {STEPS.map((s, i) => (
          <li key={s} aria-current={i === step ? "step" : undefined}>
            {i + 1} {s}
          </li>
        ))}
      </ol>
      {session.status === "signedIn" && step === 0 && (
        <p className={styles.tip}>
          You&apos;re signed in. <Link href="/account/inquiries/new">Ask from your account</Link> to keep your questions and our replies together.
        </p>
      )}

      {/* 1단계는 감추기만 한다: 번호를 고치러 돌아와도 쓴 글과 사진이 그대로 */}
      <form ref={formRef} className={styles.form} noValidate onSubmit={next} hidden={step !== 0}>
        <p>You can ask without an account. We&apos;ll send a code to your mobile number to confirm it.</p>
        <div data-part="type">
          <ListboxSelect size="form" label="Topic (required)" placeholder="Choose a topic" options={options.types.map((t) => ({ value: t.code, label: TOPIC[t.code] ?? t.englishName }))} value={type || null} onChange={setType} />
          {errors.type && (
            <p className={styles.error} role="alert">
              {errors.type}
            </p>
          )}
        </div>
        <p className={styles.sub}>
          Asking about an order? See it in <Link href="/track-order">Track Your Order</Link>.
        </p>
        <div data-part="title">
          <Field label="Title (required)" maxLength={options.titleMax} value={title} error={errors.title} onChange={(e) => setTitle(e.target.value)} />
        </div>
        <div data-part="body">
          <TextArea id="gi-body" label="Your question (required)" max={options.bodyMax} value={body} error={errors.body} onChange={setBody} />
        </div>
        <p className={styles.tip}>Please don&apos;t include ID numbers, card numbers or passwords.</p>
        <Photos pics={pics} max={options.photoMax} />
        <GuestContact who={who} errors={errors} onChange={setWho} />
        {step === 0 && error && (
          <p className={form.alert} role="alert">
            {problem}
          </p>
        )}
        <button type="submit" className={account.btnDarkFull} disabled={busy || pics.picking} aria-busy={busy}>
          {busy ? "Sending a code…" : "Continue"}
        </button>
      </form>

      {step === 1 && code && (
        <>
          <h2 ref={heading} tabIndex={-1} className={account.sectionTitle}>
            Enter the 6-digit code
          </h2>
          <CodeForm
            key={code.codeId}
            intro={
              <p>
                We sent it to {masked(who.mobile)}.{" "}
                <button type="button" className={form.textLink} onClick={() => (setCode(null), setError(null))}>
                  Change number
                </button>
              </p>
            }
            {...code}
            label="Confirm and send"
            busy={busy}
            error={problem}
            onSubmit={send}
            onResend={ask}
          />
        </>
      )}

      {step === 2 && (
        <>
          <h2 ref={heading} tabIndex={-1} className={account.sectionTitle}>
            We&apos;ve received your question
          </h2>
          <p>
            Inquiry number <b>{done}</b>{" "}
            <button type="button" className={form.textLink} onClick={() => navigator.clipboard?.writeText(done).then(() => setCopied(true), () => {})}>
              Copy
            </button>
          </p>
          <p role="status" className={styles.quiet}>
            {copied && "Copied."}
          </p>
          <p>Keep this number. You&apos;ll need it and your mobile number to read our reply.</p>
          <p>
            <Link href="/inquiry/check">Check your inquiry</Link> · <Link href="/">Continue shopping</Link>
          </p>
        </>
      )}
    </>
  );
}
