"use client";

import Link from "next/link";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { RIGHTS_REQUESTS } from "@/config/inquiry";
import { day } from "@/lib/day";
import { getGuestOptions, inquiryErrorText, postRights, sendCode, type Code, type InquiryError, type Proof, type RightsRequest } from "@/lib/inquiries";
import { useSession } from "@/components/layout/session";
import { ChoiceChips } from "@/components/ui/ChoiceChips";
import { CodeForm } from "@/components/ui/CodeForm";
import { Field } from "@/components/ui/Field";
import { Loading } from "@/components/ui/Loading";
import form from "@/components/ui/Form.module.css";
import account from "@/components/account/Account.module.css";
import { checkWho, digits, GuestContact, masked, NOBODY, type WhoErrors } from "./GuestContact";
import { TextArea } from "./Parts";
import styles from "./Inquiry.module.css";

// 개인정보와 권리 요청 (D1, CL-222 A, IM-1574 A). 접수까지만 화면에서 끝난다: 본인과 대리권의 확인, 승인은 사람이 한다.
// 신분증이나 위임장을 올리는 칸은 두지 않는다. 답할 날짜는 서버가 정한 것 그대로 보인다.
const FOR = [
  { value: "SELF", label: "Myself" },
  { value: "LEGAL_REPRESENTATIVE", label: "My child or ward" },
  { value: "DELEGATE", label: "Someone who asked me to act for them" },
];
const BODY_MAX = 2000;
type Errors = WhoErrors & Partial<Record<"request" | "requester" | "subject" | "page" | "body", string>>;

export function RightsRequestForm() {
  const session = useSession();
  const guest = session.status !== "signedIn";
  const formRef = useRef<HTMLFormElement>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  const [version, setVersion] = useState<string | null>(null);
  const [request, setRequest] = useState("");
  const [requester, setRequester] = useState("");
  const [subject, setSubject] = useState("");
  const [page, setPage] = useState("");
  const [body, setBody] = useState("");
  const [who, setWho] = useState(NOBODY);
  const [errors, setErrors] = useState<Errors>({});
  const [code, setCode] = useState<Code | null>(null);
  const [done, setDone] = useState<Awaited<ReturnType<typeof postRights>> | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<InquiryError | null>(null);
  useEffect(() => {
    getGuestOptions()
      .then((o) => setVersion(o.agreementVersion))
      .catch(() => {});
  }, []);
  useEffect(() => {
    if (code || done) heading.current?.focus();
  }, [code, done]);
  const report = request === "RIGHTS_INFRINGEMENT";
  const forOther = requester !== "" && requester !== "SELF";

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
  const ask = () => run(async () => setCode(await sendCode({ purpose: "SUBMIT", mobile: digits(who.mobile) })));
  const send = (proof?: Proof) =>
    run(async () => {
      const v: RightsRequest = { request, requester: requester as RightsRequest["requester"], body: body.trim(), ...(forOther ? { subjectName: subject.trim() } : {}), ...(report ? { pageUrl: page.trim() } : {}) };
      setDone(await postRights(proof ? { ...v, ...proof, name: who.name.trim(), mobile: digits(who.mobile), agreementVersion: version! } : v, !!proof));
      setCode(null);
    });

  function submit(e: FormEvent) {
    e.preventDefault();
    if (busy) return;
    const bad: Errors = {
      request: request ? undefined : "Choose what you'd like to do.",
      requester: requester ? undefined : "Choose who this is for.",
      subject: forOther && !subject.trim() ? "Enter their name." : undefined,
      page: report && !page.trim() ? "Enter the link to the page." : undefined,
      body: body.trim() ? undefined : "Tell us the details.",
      ...(guest ? checkWho(who) : {}),
    };
    setErrors(bad);
    setError(null);
    const first = Object.entries(bad).find(([, v]) => v)?.[0];
    if (first) return formRef.current?.querySelector<HTMLElement>(`[data-part="${first}"] :is(button, input, textarea)`)?.focus();
    if (guest && version === null) return setError({ status: 500 });
    void (guest ? ask() : send());
  }

  const problem = (k: keyof Errors) =>
    errors[k] && (
      <p className={styles.error} role="alert">
        {errors[k]}
      </p>
    );
  if (session.status === "unknown") return <Loading />;
  if (done)
    return (
      <>
        <h2 ref={heading} tabIndex={-1} className={account.sectionTitle}>
          We&apos;ve received your request
        </h2>
        <dl className={styles.facts}>
          <div>
            <dt>Request number</dt>
            <dd>{done.inquiryNo}</dd>
          </div>
          <div>
            <dt>Received</dt>
            <dd>{day(done.receivedAt)}</dd>
          </div>
          <div>
            <dt>We&apos;ll reply by</dt>
            <dd>{day(done.dueDate)}</dd>
          </div>
        </dl>
        <p>We may contact you to confirm more before we act on it.</p>
        <p>{guest ? <Link href="/inquiry/check">Check the progress with this number and your mobile number</Link> : <Link href={`/account/inquiries/${encodeURIComponent(done.inquiryNo)}`}>See the progress in My Inquiries</Link>}</p>
      </>
    );

  return (
    <>
      <form ref={formRef} className={styles.form} noValidate onSubmit={submit} hidden={!!code}>
        <p>Ask to see, correct, delete or stop the use of your personal data, or report a violation of your rights.</p>
        <div data-part="request">
          <ChoiceChips name="rr-request" legend="What would you like to do? (required)" options={RIGHTS_REQUESTS} value={request} onChange={setRequest} />
          {problem("request")}
          {request === "CONSENT_WITHDRAWAL" && !guest && (
            <p className={styles.tip}>
              You can turn marketing consents off yourself in <Link href="/account">My Profile</Link>.
            </p>
          )}
        </div>
        <div data-part="requester">
          <ChoiceChips name="rr-requester" legend="Who is this for? (required)" options={FOR} value={requester} onChange={setRequester} />
          {problem("requester")}
        </div>
        {forOther && (
          <div data-part="subject">
            <Field label="Their name (required)" maxLength={34} value={subject} error={errors.subject} onChange={(e) => setSubject(e.target.value)} />
            <p className={styles.tip}>We&apos;ll call you to confirm that you can act for them. Please don&apos;t send ID documents.</p>
          </div>
        )}
        {report && (
          <div data-part="page">
            <Field label="Link to the page (required)" type="url" maxLength={500} value={page} error={errors.page} onChange={(e) => setPage(e.target.value)} />
          </div>
        )}
        <div data-part="body">
          <TextArea id="rr-body" label="Details (required)" max={BODY_MAX} value={body} error={errors.body} onChange={setBody} />
        </div>
        <p className={styles.tip}>Please don&apos;t include ID numbers or copies of ID.</p>
        {guest ? <GuestContact who={who} errors={errors} onChange={setWho} /> : <p>We&apos;ll use the name and mobile number in your account.</p>}
        {!code && error && (
          <p className={form.alert} role="alert">
            {inquiryErrorText(error)}
          </p>
        )}
        <button type="submit" className={account.btnDarkFull} disabled={busy} aria-busy={busy}>
          {busy ? "Sending…" : guest ? "Continue" : "Send request"}
        </button>
      </form>
      {code && (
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
            error={error && inquiryErrorText(error)}
            onSubmit={(answer) => send({ codeId: code.codeId, code: answer })}
            onResend={ask}
          />
        </>
      )}
    </>
  );
}
