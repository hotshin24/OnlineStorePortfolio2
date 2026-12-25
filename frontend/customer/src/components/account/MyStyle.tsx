"use client";

import { useRouter } from "next/navigation";
import { useCallback, useEffect, useState, type FormEvent } from "react";
import { TASTE_MAX_CATEGORIES, TASTE_SIZES } from "@/config/taste";
import { day } from "@/lib/day";
import type { ReviewError } from "@/lib/reviews";
import { getTaste, resetTaste, saveInterests, setPersonalized, type Interests, type Taste } from "@/lib/taste";
import { useLeaveGuard } from "@/components/inquiry/useLeaveGuard";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import { Loading } from "@/components/ui/Loading";
import form from "@/components/ui/Form.module.css";
import table from "@/components/ui/Table.module.css";
import account from "./Account.module.css";
import styles from "./MyStyle.module.css";

// 취향 (T1, IM-1572 A): 고객이 고른 것과 구매로 셈한 것을 나눠 보인다. 셈은 꺼진 채로 시작하고, 켜기·끄기·처음부터와 근거·셈한 때·정책 버전을 모두 보인다.
// 점수는 화면이 셈하지 않는다. 가격과 할인에는 쓰지 않는다.
type Cat = { key: string; name: string };
const errorText = (e: ReviewError) =>
  e.status === 401 ? "Please sign in again." : e.code === "MEMBER_WITHDRAWAL_PENDING" ? "Your account is scheduled for deletion. Cancel the deletion in My Profile to use this." : "Something went wrong. Please try again.";
const same = (a: Interests, b: Interests) => [...a.categories].sort().join() === [...b.categories].sort().join() && TASTE_SIZES.every(([k]) => (a.sizes[k] ?? null) === (b.sizes[k] ?? null));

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
          <MyInterests first={taste.interests} options={taste.sizeOptions} categories={categories} />
          <Scores taste={taste} categories={categories} reload={read} />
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

function MyInterests({ first, options, categories }: { first: Interests; options: Taste["sizeOptions"]; categories: Cat[] }) {
  const router = useRouter();
  const [saved, setSaved] = useState(first);
  const [draft, setDraft] = useState(first);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<{ ok: boolean; text: string } | null>(null);
  const dirty = !same(saved, draft);
  const [leave, setLeave] = useLeaveGuard(dirty && !busy);
  const edit = (d: Interests) => (setDraft(d), setMessage(null));
  const full = draft.categories.length >= TASTE_MAX_CATEGORIES;

  async function save(e: FormEvent) {
    e.preventDefault();
    if (busy || !dirty) return;
    setBusy(true);
    try {
      await saveInterests(draft);
      setSaved(draft);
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
            {categories.map((c) => {
              const on = draft.categories.includes(c.key);
              return (
                <li key={c.key}>
                  <label className={form.check}>
                    <input type="checkbox" checked={on} disabled={!on && full} onChange={() => edit({ ...draft, categories: on ? draft.categories.filter((k) => k !== c.key) : [...draft.categories, c.key] })} />
                    <span>{c.name}</span>
                  </label>
                </li>
              );
            })}
          </ul>
        </fieldset>
        <div className={styles.sizes}>
          {TASTE_SIZES.filter(([k]) => options[k]?.length).map(([k, label]) => (
            <ListboxSelect key={k} size="form" label={label} value={draft.sizes[k] ?? ""} options={[{ value: "", label: "Not set" }, ...options[k].map((s) => ({ value: s, label: s }))]} onChange={(v) => edit({ ...draft, sizes: { ...draft.sizes, [k]: v || null } })} />
          ))}
        </div>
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

function Scores({ taste, categories, reload }: { taste: Taste; categories: Cat[]; reload: () => Promise<void> }) {
  const [ask, setAsk] = useState<"off" | "reset" | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState("");

  async function run(job: () => Promise<void>, done: string) {
    if (busy) return;
    setBusy(true);
    setError(null);
    setMessage("");
    try {
      await job();
      await reload();
      setAsk(null);
      setMessage(done);
    } catch (e) {
      setError(errorText(e as ReviewError));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className={account.block} aria-labelledby="scores">
      <h2 id="scores" className={account.sectionTitle}>
        Based on your orders
      </h2>
      <label className={form.check}>
        <input type="checkbox" role="switch" checked={taste.personalized} disabled={busy} onChange={(e) => (e.target.checked ? void run(() => setPersonalized(true), "Personalization is on.") : setAsk("off"))} />
        <span>Personalize with my orders</span>
      </label>
      {!taste.personalized && <p className={account.text}>This is off. We don&apos;t calculate anything from your orders until you turn it on.</p>}
      <p className={message ? form.notice : styles.quiet} role="status">
        {message}
      </p>
      {error && ask === null && (
        <p className={form.alert} role="alert">
          {error}
        </p>
      )}
      {taste.personalized && taste.scores.length === 0 && <p className={account.text}>No scores yet. They appear after your first order is completed.</p>}
      {taste.personalized && taste.scores.length > 0 && (
        <>
          <div className={table.wrap}>
            <table className={table.table}>
              <caption className={form.srOnly}>Your style scores</caption>
              <thead>
                <tr>
                  <th scope="col">Category</th>
                  <th scope="col">Score</th>
                  <th scope="col">Why</th>
                </tr>
              </thead>
              <tbody>
                {taste.scores.map((s) => (
                  <tr key={s.category}>
                    <th scope="row">{categories.find((c) => c.key === s.category)?.name ?? s.category}</th>
                    <td>
                      <span className={styles.score}>
                        <meter min={0} max={100} value={s.score} aria-hidden="true" /> {s.score}
                      </span>
                    </td>
                    <td>
                      {s.orderCount} {s.orderCount === 1 ? "order" : "orders"} in the last {s.months} months
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <p className={styles.sub}>
            {taste.calculatedAt && `Updated on ${day(taste.calculatedAt)}`}
            {taste.policyVersion && ` · Policy version ${taste.policyVersion}`}
          </p>
        </>
      )}
      <details className={styles.how}>
        <summary>How is this calculated?</summary>
        <p>We count items you kept. Returns because of our mistake, such as a defect or a wrong item, don&apos;t count against a category.</p>
        <p>We don&apos;t use your browsing, messages, reviews or any sensitive information, and we don&apos;t share your scores or orders with outside AI services.</p>
      </details>
      {taste.personalized && (
        <button type="button" className={form.textLink} onClick={() => (setError(null), setAsk("reset"))}>
          Reset my scores
        </button>
      )}
      <ConfirmDialog open={ask === "off"} title="Turn off personalization?" confirmLabel="Turn off" busy={busy} error={error} onConfirm={() => run(() => setPersonalized(false), "Personalization is off. Your scores were deleted.")} onClose={() => (setAsk(null), setError(null))}>
        <p>Your scores will be deleted. Interests you picked stay.</p>
      </ConfirmDialog>
      <ConfirmDialog open={ask === "reset"} title="Reset your scores?" confirmLabel="Reset" busy={busy} error={error} onConfirm={() => run(resetTaste, "Your scores were reset.")} onClose={() => (setAsk(null), setError(null))}>
        <p>We&apos;ll delete them and start again from orders you place from now on.</p>
      </ConfirmDialog>
    </section>
  );
}
