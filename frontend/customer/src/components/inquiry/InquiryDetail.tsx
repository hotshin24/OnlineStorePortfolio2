"use client";

import Link from "next/link";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { INQUIRY_EVENT, INQUIRY_STATUS, RIGHTS_REQUESTS, RIGHTS_RESULT, TOPIC } from "@/config/inquiry";
import { day } from "@/lib/day";
import { confirmIdentity, getOptions, inquiryErrorText, memberDesk, type Desk, type Inquiry, type InquiryError, type Message, type Options } from "@/lib/inquiries";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import { Loading } from "@/components/ui/Loading";
import form from "@/components/ui/Form.module.css";
import account from "@/components/account/Account.module.css";
import viewer from "@/components/review/ProductReviews.module.css";
import { IdentityDialog } from "@/components/auth/IdentityDialog";
import { useOwnPhotos } from "@/components/review/OwnPhoto";
import { Photos, SendError, TextArea } from "./Parts";
import { usePhotos } from "./usePhotos";
import styles from "./Inquiry.module.css";

// 문의 한 건 (S5). 여는 순간 서버가 답을 읽은 것으로 적는다. 글은 모두 글자로만 그린다.

const LIST = "/account/inquiries";
const time = (at: string) => `${day(at)}, ${at.slice(11, 16)}`;

/** desk: 비회원이면 그 문의 하나만 여는 길. onLost: 그 권한이 끝났을 때 */
export function InquiryDetail({ no, sent, desk = memberDesk, onLost }: { no: string; sent: boolean; desk?: Desk; onLost?: () => void }) {
  const [q, setQ] = useState<Inquiry | null>(null);
  const [failed, setFailed] = useState<InquiryError | null>(null);
  const [tries, setTries] = useState(0);
  const [message, setMessage] = useState(sent ? "We've received your question. You'll find our reply here." : "");
  const [asking, setAsking] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<InquiryError | null>(null);
  const reload = () => (setFailed(null), setTries((n) => n + 1));
  useEffect(() => {
    let on = true;
    desk
      .get(no)
      .then((v) => on && setQ(v))
      .catch((e) => on && setFailed(e));
    return () => {
      on = false;
    };
  }, [no, tries, desk]);

  // 보이는 동안 5초마다 새 답을 확인한다 (CL-226 A). 상담원과 실시간으로 이어진 것이 아니므로 그렇게 말하지 않는다
  const live = !!q && q.status !== "CLOSED" && q.status !== "WITHDRAWN";
  const shown = useRef(q);
  useEffect(() => {
    shown.current = q;
  }, [q]);
  useEffect(() => {
    if (!live) return;
    let on = true, seen: string | number | null = null, wait = 5_000, timer: ReturnType<typeof setTimeout> | undefined;
    const agents = (v: Inquiry | null) => v?.messages.filter((m) => m.writer === "AGENT").length ?? 0;
    async function ask() {
      clearTimeout(timer);
      if (!on || document.hidden) return; // 다시 보이면 visibilitychange가 잇는다
      try {
        const now = await desk.version(no);
        const before = shown.current;
        if (on && (seen === null ? now.status !== before?.status : now.version !== seen)) {
          const v = await desk.get(no);
          if (!on) return;
          setQ(v);
          if (agents(v) > agents(before)) setMessage("There's a new reply.");
        }
        seen = now.version;
        wait = 5_000;
      } catch (e) {
        const s = (e as InquiryError).status;
        if (s === 401 || s === 404) return void (s === 401 && onLost?.());
        wait = 30_000;
      }
      if (on) timer = setTimeout(ask, wait);
    }
    const back = () => void ask();
    void ask();
    document.addEventListener("visibilitychange", back);
    return () => {
      on = false;
      clearTimeout(timer);
      document.removeEventListener("visibilitychange", back);
    };
  }, [no, live, desk, onLost]);

  const member = desk === memberDesk;
  const back = member && (
    <Link href={LIST} className={account.back}>
      Back
    </Link>
  );
  if (failed && !q)
    return (
      <>
        {back}
        <p className={form.alert} role="alert">
          {failed.status === 0 ? "This inquiry couldn't be loaded." : inquiryErrorText(failed)}{" "}
          {failed.status !== 404 && (
            <button type="button" className={form.textLink} onClick={reload}>
              Try again
            </button>
          )}
        </p>
      </>
    );
  if (!q) return <Loading />;

  async function withdraw() {
    setBusy(true);
    setError(null);
    try {
      setQ(await desk.withdraw(no));
      setMessage("You've withdrawn this question.");
      setAsking(false);
    } catch (e) {
      const err = e as InquiryError;
      setError(err);
      if (err.status === 409) reload(); // 그사이 답이 왔다
    } finally {
      setBusy(false);
    }
  }

  const ended = q.status === "CLOSED" || q.status === "WITHDRAWN" || !q.canReply;
  const again = new URLSearchParams({ from: q.inquiryNo, type: q.type, ...(q.orderNo ? { orderNo: q.orderNo } : {}), ...(q.styleNo ? { styleNo: q.styleNo } : {}) });
  const orderGone = !q.orderNo && q.messages.some((m) => m.event === "UNPAID_ORDER_DELETED");
  return (
    <>
      {back}
      <h1 className={`${account.title} ${styles.heading}`}>
        <strong>{q.title}</strong>
      </h1>
      <p className={message ? form.notice : styles.quiet} role="status">
        {message}
      </p>
      <dl className={styles.facts}>
        <div>
          <dt>Topic</dt>
          <dd>{TOPIC[q.type] ?? "Inquiry"}</dd>
        </div>
        <div>
          <dt>Status</dt>
          <dd>{INQUIRY_STATUS[q.status] ?? q.status}</dd>
        </div>
        <div>
          <dt>Received</dt>
          <dd>{time(q.receivedAt)}</dd>
        </div>
        {(q.orderNo || orderGone) && (
          <div>
            <dt>Order</dt>
            <dd>{q.orderNo ? member ? <Link href={`/account/orders/${encodeURIComponent(q.orderNo)}`}>{q.orderNo}</Link> : q.orderNo : "This unpaid order has been deleted."}</dd>
          </div>
        )}
        {q.productName && (
          <div>
            <dt>Product</dt>
            <dd>{q.styleNo ? <Link href={`/products/${encodeURIComponent(q.styleNo)}`}>{q.productName}</Link> : q.productName}</dd>
          </div>
        )}
        {q.rights && (
          <>
            <div>
              <dt>Request</dt>
              <dd>{RIGHTS_REQUESTS.find((r) => r.value === q.rights!.request)?.label ?? "Privacy request"}</dd>
            </div>
            <div>
              <dt>We&apos;ll reply by</dt>
              <dd>{day(q.rights.dueDate)}</dd>
            </div>
            <div>
              <dt>Result</dt>
              <dd>
                {q.rights.result ? (RIGHTS_RESULT[q.rights.result] ?? "Decided") : "Not decided yet"}
                {q.rights.resultAt && ` · ${day(q.rights.resultAt)}`}
              </dd>
            </div>
          </>
        )}
      </dl>
      {!member && q.rights?.identityRequired && <Identity onDone={setQ} onLost={onLost} />}
      {q.rights?.resultReason && <p className={styles.body}>{q.rights.resultReason}</p>}

      <Thread no={q.inquiryNo} messages={q.messages} photo={desk.photo} />

      {ended ? (
        <p className={styles.tip}>
          {q.status === "WITHDRAWN" ? "You withdrew this question." : "This inquiry is closed."} <Link href={member ? `${LIST}/new?${again}` : "/inquiry"}>Ask a new question about this</Link>
        </p>
      ) : (
        <Reply q={q} desk={desk} onLost={onLost} onSent={(v) => (setQ(v), setMessage("Your reply was sent."))} onClosed={reload} />
      )}
      {q.canWithdraw && (
        <button type="button" className={`${form.textLink} ${styles.withdraw}`} onClick={() => (setError(null), setAsking(true))}>
          Withdraw this question
        </button>
      )}
      <ConfirmDialog open={asking} title="Withdraw this question?" confirmLabel="Withdraw" busy={busy} error={error && inquiryErrorText(error)} confirmDisabled={error?.status === 409} onConfirm={withdraw} onClose={() => setAsking(false)}>
        <p>We&apos;ll stop working on it.</p>
      </ConfirmDialog>
    </>
  );
}

function Thread({ no, messages, photo }: { no: string; messages: Message[]; photo: Desk["photo"] }) {
  const urls = useOwnPhotos(no, messages.flatMap((m) => m.photos.filter((p) => !p.deleted).map((p) => p.attachmentId)), photo);
  const [open, setOpen] = useState<string | null>(null);
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    if (open) ref.current?.showModal();
    else ref.current?.close();
  }, [open]);
  return (
    <>
      <ol className={styles.thread} aria-label="Messages">
        {messages.map((m) => {
          if (m.writer === "SYSTEM") {
            const text = m.event === "STATUS_CHANGED" ? (m.eventDetail?.status === "CLOSED" ? "Customer Service closed this inquiry." : undefined) : INQUIRY_EVENT[m.event ?? ""];
            return (
              text && (
                <li key={m.messageId} className={styles.system}>
                  {text} <time dateTime={m.sentAt}>{day(m.sentAt)}</time>
                </li>
              )
            );
          }
          const mine = m.writer === "CUSTOMER";
          return (
            <li key={m.messageId} className={mine ? styles.mine : styles.theirs}>
              <p className={styles.who}>
                <b>{mine ? "You" : "Customer Service"}</b> <time dateTime={m.sentAt}>{time(m.sentAt)}</time>
              </p>
              {m.correctedMessageId && <p className={styles.sub}>This corrects our earlier reply.</p>}
              <p className={styles.body}>{m.body}</p>
              {m.photos.length > 0 && (
                <ul className={styles.photos}>
                  {m.photos.map((p, i) => (
                    <li key={p.attachmentId}>
                      {p.deleted ? (
                        <span className={styles.sub}>Photo no longer available</span>
                      ) : (
                        <button type="button" aria-label={`Open photo ${i + 1}`} disabled={!urls[p.attachmentId]} onClick={() => setOpen(urls[p.attachmentId])}>
                          {/* eslint-disable-next-line @next/next/no-img-element -- 본인만 보는 blob: 주소 */}
                          {urls[p.attachmentId] && <img src={urls[p.attachmentId]} alt="" />}
                        </button>
                      )}
                    </li>
                  ))}
                </ul>
              )}
            </li>
          );
        })}
      </ol>
      <dialog ref={ref} className={viewer.viewer} aria-label="Photo" onCancel={(e) => (e.preventDefault(), setOpen(null))} onClick={(e) => e.target === e.currentTarget && setOpen(null)}>
        {open && (
          <div className={viewer.viewerBox}>
            <div className={viewer.viewerBar}>
              <p>Photo</p>
              <button type="button" className={viewer.close} onClick={() => setOpen(null)}>
                Close
              </button>
            </div>
            {/* eslint-disable-next-line @next/next/no-img-element -- 위와 같음 */}
            <img src={open} alt="The photo you sent" />
          </div>
        )}
      </dialog>
    </>
  );
}

const FALLBACK = { bodyMax: 2000, photoMax: 5, photoMaxBytes: 10 * 1024 * 1024, requestMaxBytes: 50 * 1024 * 1024 };

function Reply({ q, desk, onLost, onSent, onClosed }: { q: Inquiry; desk: Desk; onLost?: () => void; onSent: (v: Inquiry) => void; onClosed: () => void }) {
  const [limits, setLimits] = useState<Pick<Options, "bodyMax" | "photoMax" | "photoMaxBytes" | "requestMaxBytes">>(FALLBACK);
  const [body, setBody] = useState("");
  const [empty, setEmpty] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<InquiryError | null>(null);
  const pics = usePhotos(limits.photoMax, limits.photoMaxBytes);
  useEffect(() => {
    if (desk === memberDesk) getOptions().then(setLimits).catch(() => {});
  }, [desk]);

  async function send(e: FormEvent) {
    e.preventDefault();
    if (busy || pics.picking) return;
    setError(null);
    setEmpty(!body.trim());
    if (!body.trim()) return document.getElementById("iq-reply")?.focus();
    if (pics.bytes + 1024 * 1024 > limits.requestMaxBytes) return setError({ status: 413 });
    pics.mark();
    setBusy(true);
    try {
      const v = await desk.reply(q.inquiryNo, body.trim(), pics.blobs);
      setBody("");
      pics.clear();
      onSent(v);
    } catch (x) {
      const err = x as InquiryError;
      if (err.code === "INQUIRY_PHOTO_INVALID") pics.mark(err.photoIndex, err.reason);
      if (err.status === 401) onLost?.();
      setError(err);
    } finally {
      setBusy(false);
    }
  }

  return (
    <form className={styles.form} noValidate onSubmit={send} aria-labelledby="iq-reply-title">
      <div>
        <h2 id="iq-reply-title" className={account.sectionTitle}>
          {q.status === "WAITING_CUSTOMER" ? "We need your reply" : "Add a message"}
        </h2>
        {q.replyUntil && <p className={styles.sub}>You can reply here until {day(q.replyUntil)}.</p>}
      </div>
      <fieldset disabled={busy} className={form.fieldset} aria-label="Reply contents">
        <TextArea id="iq-reply" label="Your reply" max={limits.bodyMax} value={body} onChange={setBody} error={empty ? "Enter your reply." : undefined} />
        <Photos pics={pics} max={limits.photoMax} />
      </fieldset>
      {error && <SendError e={error} />}
      {/* 닫힌 문의: 쓴 글을 옮겨 적을 수 있게 칸은 그대로 두고, 새로 읽는 것은 고객이 누를 때 */}
      {error?.code === "INQUIRY_CLOSED" && (
        <button type="button" className={account.btnLineFull} onClick={onClosed}>
          Show this inquiry again
        </button>
      )}
      <button type="submit" className={account.btnDarkFull} disabled={busy || pics.picking}>
        {busy ? "Sending…" : "Send reply"}
      </button>
    </form>
  );
}

/** 비회원이 자기 개인정보를 요구했을 때: 문의를 열었다고 본인이 확인된 것은 아니라 한 번 더 확인한다 */
function Identity({ onDone, onLost }: { onDone: (q: Inquiry) => void; onLost?: () => void }) {
  const [verifying, setVerifying] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<InquiryError | null>(null);
  async function confirm() {
    setVerifying(false);
    setBusy(true);
    setError(null);
    try {
      onDone(await confirmIdentity());
    } catch (e) {
      if ((e as InquiryError).status === 401) onLost?.();
      setError(e as InquiryError);
    } finally {
      setBusy(false);
    }
  }
  return (
    <div className={styles.tip}>
      <p>We need to verify your identity before we can act on this request.</p>
      <button type="button" className={account.btnLine} disabled={busy} onClick={() => setVerifying(true)}>
        Verify your identity
      </button>
      {error && (
        <p className={form.alert} role="alert">
          {inquiryErrorText(error)}
        </p>
      )}
      {verifying && <IdentityDialog method="MOBILE_PHONE" purpose="PRIVACY_REQUEST" onClose={() => setVerifying(false)} onVerified={() => void confirm()} />}
    </div>
  );
}
