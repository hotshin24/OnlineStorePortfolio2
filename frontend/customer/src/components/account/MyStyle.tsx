"use client";

import { useRouter } from "next/navigation";
import { useCallback, useEffect, useState, type FormEvent } from "react";
import { TASTE_COLORS, TASTE_MAX_CATEGORIES, TASTE_TERMS, TASTE_TERMS_VERSION } from "@/config/taste";
import { day } from "@/lib/day";
import type { ReviewError } from "@/lib/reviews";
import { getTaste, resetTaste, saveInterests, setPersonalized, type Interests, type Taste, type TasteItem } from "@/lib/taste";
import { useLeaveGuard } from "@/components/inquiry/useLeaveGuard";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import { Loading } from "@/components/ui/Loading";
import form from "@/components/ui/Form.module.css";
import table from "@/components/ui/Table.module.css";
import account from "./Account.module.css";
import styles from "./MyStyle.module.css";

// 취향 (T1, IM-1572 A): 고객이 고른 것과 구매로 계산한 것을 나눠 보인다. 계산은 꺼진 채로 시작하고, 켜기 전에 확정된 글을 모두 보인다(개인화글-1 A).
// 점수는 화면이 계산하지 않는다. 가격과 할인에는 쓰지 않는다.
type Cat = { id: number; name: string };
const errorText = (e: ReviewError) => {
  switch (e.code) {
    case "MEMBER_WITHDRAWAL_PENDING":
      return "Your account is scheduled for deletion. Cancel the deletion in My Profile to use this.";
    case "TASTE_NOT_OPEN":
      return "Personalization isn't available yet.";
    case "TASTE_TERMS_CHANGED":
      return "This information has been updated. Please refresh the page and read it again.";
    default:
      return e.status === 401 ? "Please sign in again." : "Something went wrong. Please try again.";
  }
};
const flip = <T,>(list: T[], v: T) => (list.includes(v) ? list.filter((x) => x !== v) : [...list, v]);
const same = (a: Interests, b: Interests) => [a, b].map((x) => [[...x.categoryIds].sort(), [...x.colors].sort()].join("|")).every((v, _, all) => v === all[0]);
const picked = (t: Taste): Interests => {
  const mine = t.items.filter((x) => x.source === "EXPLICIT");
  return { categoryIds: mine.flatMap((x) => x.target.categoryId ?? []), colors: mine.flatMap((x) => x.target.code ?? []) };
};

export function MyStyle({ categories }: { categories: Cat[] }) {
  const [taste, setTaste] = useState<Taste | null>(null);
  const [failed, setFailed] = useState(false);
  const read = useCallback(
    () =>
      getTaste()
        .then((t) => (setTaste(t), setFailed(false)))
        .catch(() => setFailed(true)),
    [],
  );
  useEffect(() => void read(), [read]);
  return (
    <>
      <h1 className={account.title}>
        <strong>My Style</strong>
      </h1>
      <p className={account.text}>We use this to help you find items. It never changes prices or discounts.</p>
      {taste ? (
        <>
          <MyInterests taste={taste} categories={categories} onSaved={setTaste} />
          <Scores taste={taste} onChange={setTaste} />
        </>
      ) : failed ? (
        <p className={form.alert} role="alert">
          Your style couldn&apos;t be loaded.{" "}
          <button type="button" className={form.textLink} onClick={() => (setFailed(false), void read())}>
            Try again
          </button>
        </p>
      ) : (
        <Loading />
      )}
    </>
  );
}

function MyInterests({ taste, categories, onSaved }: { taste: Taste; categories: Cat[]; onSaved: (t: Taste) => void }) {
  const router = useRouter();
  const saved = picked(taste);
  const [draft, setDraft] = useState(saved);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<{ ok: boolean; text: string } | null>(null);
  const dirty = !same(saved, draft);
  const [leave, setLeave] = useLeaveGuard(dirty && !busy);
  const edit = (d: Interests) => (setDraft(d), setMessage(null));
  const full = draft.categoryIds.length >= TASTE_MAX_CATEGORIES;

  // 메뉴에서 빠진 분류를 골라 두었으면 그것도 보여야 지울 수 있다
  const gone = taste.items.flatMap((x) => (x.source === "EXPLICIT" && x.target.categoryId && !categories.some((c) => c.id === x.target.categoryId) ? { id: x.target.categoryId, name: x.target.name } : []));

  async function save(e: FormEvent) {
    e.preventDefault();
    if (busy || !dirty) return;
    setBusy(true);
    try {
      const next = await saveInterests(draft);
      onSaved(next);
      setDraft(picked(next));
      setMessage({ ok: true, text: "Saved." });
    } catch (x) {
      setMessage({ ok: false, text: errorText(x as ReviewError) });
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className={account.block} aria-labelledby="interests">
      <h2 id="interests" className={account.sectionTitle}>
        Your interests
      </h2>
      <form onSubmit={save}>
        <fieldset className={styles.categories}>
          <legend>Categories you like (up to {TASTE_MAX_CATEGORIES})</legend>
          <ul>
            {[...categories, ...gone].map((c) => {
              const on = draft.categoryIds.includes(c.id);
              return (
                <li key={c.id}>
                  <label className={form.check}>
                    <input type="checkbox" checked={on} disabled={!on && full} onChange={() => edit({ ...draft, categoryIds: flip(draft.categoryIds, c.id) })} />
                    <span>{c.name}</span>
                  </label>
                </li>
              );
            })}
          </ul>
        </fieldset>
        <fieldset className={styles.categories}>
          <legend>Colors you like</legend>
          <ul>
            {TASTE_COLORS.map(([code, name]) => (
              <li key={code}>
                <label className={form.check}>
                  <input type="checkbox" checked={draft.colors.includes(code)} onChange={() => edit({ ...draft, colors: flip(draft.colors, code) })} />
                  <span>{name}</span>
                </label>
              </li>
            ))}
          </ul>
        </fieldset>
        <button type="submit" className={account.btnDark} disabled={!dirty} aria-busy={busy}>
          {busy ? "Saving…" : "Save"}
        </button>
        {message && (
          <p className={message.ok ? form.notice : form.alert} role={message.ok ? "status" : "alert"}>
            {message.text}
          </p>
        )}
      </form>
      <ConfirmDialog open={leave !== null} title="Leave without saving?" confirmLabel="Leave" cancelLabel="Stay" onConfirm={() => (setLeave(null), router.push(leave!))} onClose={() => setLeave(null)}>
        <p>Your changes to your interests won&apos;t be saved.</p>
      </ConfirmDialog>
    </section>
  );
}

function Scores({ taste, onChange }: { taste: Taste; onChange: (t: Taste) => void }) {
  const [ask, setAsk] = useState<"on" | "off" | "reset" | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState("");
  const on = taste.enabledAt !== null;
  const items = taste.items.filter((x) => x.source === "INFERRED");

  function open(what: "on" | "off" | "reset") {
    setError(null);
    setMessage("");
    setAsk(what);
  }
  async function run(job: () => Promise<Taste>, done: string) {
    if (busy) return;
    setBusy(true);
    setError(null);
    try {
      onChange(await job());
      setAsk(null);
      setMessage(done);
    } catch (e) {
      setError(errorText(e as ReviewError));
    } finally {
      setBusy(false);
    }
  }
  const close = () => (setAsk(null), setError(null));

  return (
    <section className={account.block} aria-labelledby="scores">
      <h2 id="scores" className={account.sectionTitle}>
        Based on your orders
      </h2>
      <label className={form.check}>
        {/* 누르면 바로 켜지지 않는다. 글을 읽고 창에서 켠다 */}
        <input type="checkbox" role="switch" checked={on} disabled={busy || (!on && !taste.consentVersion)} onChange={() => open(on ? "off" : "on")} />
        <span>Personalize my shopping</span>
      </label>
      {!on && <p className={account.text}>{taste.consentVersion ? "This is off. We don't work out anything from your orders until you turn it on." : "This isn't available yet. We don't work out anything from your orders."}</p>}
      <p className={message ? form.notice : styles.quiet} role="status">
        {message}
      </p>
      {on && items.length === 0 && <p className={account.text}>No results yet. They appear after your first order is completed.</p>}
      {on && items.length > 0 && (
        <>
          <div className={table.wrap}>
            <table className={table.table}>
              <caption className={form.srOnly}>What we worked out from your orders</caption>
              <thead>
                <tr>
                  <th scope="col">Interest</th>
                  <th scope="col">Score</th>
                  <th scope="col">Why</th>
                </tr>
              </thead>
              <tbody>{items.map(row)}</tbody>
            </table>
          </div>
          <p className={styles.sub}>
            {taste.calculatedAt && `Updated on ${day(taste.calculatedAt)}`}
            {taste.ruleVer && ` · Policy version ${taste.ruleVer}`}
          </p>
        </>
      )}
      <details className={styles.how}>
        <summary>How is this calculated?</summary>
        <p>We count items you kept. Returns because of our mistake, such as a defect or a wrong item, don&apos;t count against a category or color.</p>
        <p>We don&apos;t use what you view, search for, save, or say to our AI services.</p>
      </details>
      {on && (
        <button type="button" className={form.textLink} onClick={() => open("reset")}>
          Start over
        </button>
      )}
      <ConfirmDialog open={ask === "on"} title="Personalize my shopping" confirmLabel="Turn on" cancelLabel="Not now" busy={busy} error={error} onConfirm={() => run(() => setPersonalized(true, TASTE_TERMS_VERSION), "Personalization is on.")} onClose={close}>
        <p>{TASTE_TERMS.intro}</p>
        <ul className={styles.terms}>
          {TASTE_TERMS.points.map(([name, text]) => (
            <li key={name}>
              <b>{name}</b> {text}
            </li>
          ))}
        </ul>
        <p>{TASTE_TERMS.outro}</p>
      </ConfirmDialog>
      <ConfirmDialog open={ask === "off"} title="Turn off personalization?" confirmLabel="Turn off" busy={busy} error={error} onConfirm={() => run(() => setPersonalized(false, null), "Personalization is off. We've deleted the results we worked out from your orders. Interests you chose yourself are still saved, but we won't use them.")} onClose={close}>
        <p>We&apos;ll delete the results we worked out from your orders. Interests you chose yourself will stay.</p>
      </ConfirmDialog>
      <ConfirmDialog open={ask === "reset"} title="Start over?" confirmLabel="Start over" busy={busy} error={error} onConfirm={() => run(resetTaste, "You've started over.")} onClose={close}>
        <p>We&apos;ll delete the results so far and won&apos;t count orders placed before now. Interests you chose yourself will stay.</p>
      </ConfirmDialog>
    </section>
  );
}

function row(x: TasteItem) {
  const score = Math.round(x.score);
  return (
    <tr key={`${x.dimension}-${x.target.categoryId ?? x.target.code}`}>
      <th scope="row">{x.target.name}</th>
      <td>
        <span className={styles.score}>
          <meter min={0} max={100} value={score} aria-hidden="true" /> {score}
        </span>
      </td>
      <td>
        {x.orderCnt} {x.orderCnt === 1 ? "order" : "orders"} in the last 12 months
      </td>
    </tr>
  );
}
