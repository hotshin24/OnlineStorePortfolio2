"use client";
import { useEffect, useRef, useState } from "react";
import { memberCall } from "@/lib/order";
import { useAccount } from "@/components/account/AccountShell";
import { formatPrice } from "@/lib/format";
import { Field } from "@/components/ui/Field";
import button from "@/components/ui/Button.module.css";
import styles from "./Points.module.css";
import form from "@/components/ui/Form.module.css";

type Payout = { id: number; amount: number; status: string; requestedAt: string; canceledAt: string | null; completedAt: string | null; failedAt: string | null };
const base = "/api/members/me/deposits/payouts";
const states: Record<string, string> = { REQUESTED: "Requested", CANCELED: "Canceled", PROCESSING: "Processing", COMPLETED: "Completed", FAILED: "Failed" };
const failure = (e: unknown) => {
  const err = e as { status?: number; code?: string };
  return err.code === "DEPOSIT_NOT_ENOUGH" ? "Your available cash credit is insufficient. Refresh your balance and try again." : err.status === 409 ? "This withdrawal has changed or cannot be canceled. Check the latest status." : err.status === 403 ? "You do not have permission to withdraw this credit." : "We couldn't complete the request. Try again using the same amount.";
};
export function PayoutPanel({ onChanged }: { onChanged: () => void }) {
  const { balance, reloadBalance } = useAccount();
  const cash = balance && balance !== "error" ? balance.storeCredit?.payoutableAmt : undefined;
  const [rows, setRows] = useState<Payout[]>([]), [cursor, setCursor] = useState<number | null>(null);
  const [loaded, setLoaded] = useState(false), [end, setEnd] = useState(false), [amount, setAmount] = useState("");
  const [busy, setBusy] = useState(false), [error, setError] = useState(""), [notice, setNotice] = useState("");
  const lock = useRef(false);
  // 성공 응답 전에는 키와 금액을 보존하여 응답 유실 후 재시도도 중복 예약하지 않는다.
  const [attempt, setAttempt] = useState<{ key: string; amount: number } | null>(null);
  const load = async (before: number | null = null) => {
    const page = await memberCall<Payout[]>(`${base}?size=20${before === null ? "" : `&beforeId=${before}`}`);
    setRows(old => before === null ? page : [...old, ...page]); setCursor(page.at(-1)?.id ?? before); setEnd(page.length === 0); setLoaded(true);
  };
  useEffect(() => { let active = true; memberCall<Payout[]>(`${base}?size=20`).then(page => { if (active) { setRows(page); setCursor(page.at(-1)?.id ?? null); setEnd(page.length === 0); setLoaded(true); } }).catch(e => { if (active) { setError(failure(e)); setLoaded(true); } }); return () => { active = false; }; }, []);
  const run = async (id?: number) => {
    if (lock.current) return;
    const n = Number(amount);
    if (id === undefined && (!Number.isSafeInteger(n) || n < 1 || n > 999999999999999 || cash === undefined)) return;
    lock.current = true; setBusy(true); setError("");
    try {
      if (id !== undefined) await memberCall(`${base}/${id}/cancel`, { method: "POST" });
      else {
        const pending = attempt ?? { key: crypto.randomUUID(), amount: n };
        setAttempt(pending);
        await memberCall(base, { method: "POST", body: JSON.stringify({ requestKey: pending.key, amount: pending.amount }) });
        setAttempt(null); setAmount("");
      }
      setNotice(id === undefined ? "Withdrawal requested." : "Withdrawal canceled.");
      reloadBalance(); onChanged(); await load();
    } catch (e) { if ((e as { status?: number }).status && (e as { status: number }).status < 500) setAttempt(null); setError(failure(e)); reloadBalance(); try { await load(); } catch { /* 기존 오류를 유지한다 */ } }
    finally { lock.current = false; setBusy(false); }
  };
  return <section className={styles.payout} aria-label="Credit withdrawals"><h2>Withdraw store credit</h2>
    <p>Available to withdraw: {cash === undefined ? "Unavailable" : formatPrice(cash)}</p>
    <form className={form.stack} onSubmit={e => { e.preventDefault(); void run(); }}>
      <Field label="Withdrawal amount (KRW)" type="number" min="1" max="999999999999999" step="1" required value={amount} disabled={busy || attempt !== null} onChange={e => setAmount(e.target.value)} />
      <button className={`${button.btn} ${button.dark}`} type="submit" disabled={busy || cash === undefined || !amount}>Request withdrawal</button>
      {attempt && <p>A pending request will be retried with the same amount to avoid duplicate withdrawals.</p>}
    </form>
    <p>Submitting a request does not transfer funds immediately. Contact customer service for processing times.</p>
    {error && <p role="alert" className={form.alert}>{error}</p>}{notice && <p role="status">{notice}</p>}
    <button className={form.textLink} disabled={busy} onClick={() => { setError(""); void load().catch(e => setError(failure(e))); }}>Refresh withdrawals</button>
    {!loaded && <p>Loading withdrawals…</p>}{loaded && !error && rows.length === 0 && <p>You have no withdrawal requests.</p>}
    <ul className={styles.list}>{rows.map(row => <li key={row.id}>#{row.id} · {formatPrice(row.amount)} · {states[row.status] ?? "Status unavailable"} · <time dateTime={row.requestedAt}>{row.requestedAt.replace("T", " ")}</time>{row.status === "REQUESTED" && <button className={form.textLink} disabled={busy} onClick={() => void run(row.id)} aria-label={`Cancel withdrawal ${row.id}`}>Cancel withdrawal</button>}</li>)}</ul>
    {!end && rows.length > 0 && <button className={form.textLink} disabled={busy} onClick={async () => { if (lock.current) return; lock.current = true; setBusy(true); try { await load(cursor); } catch (e) { setError(failure(e)); } finally { lock.current = false; setBusy(false); } }}>More withdrawals</button>}
  </section>;
}
