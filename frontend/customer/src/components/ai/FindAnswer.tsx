"use client";

import { useEffect, useRef, useState, type ReactNode } from "react";
import form from "@/components/ui/Form.module.css";
import { aiApi } from "@/lib/ai";
import type { AiAnswer } from "@/lib/aiRun";
import { formatPrice } from "@/lib/format";
import { appendNew, checksOf, compareProducts, notFiltered, isBudget, MAX_COMPARE, readFound, SEARCH_SORTS, sourced, searchProducts, type ChoiceOption, type CompareTable, type Condition, type Found, type SearchAction } from "@/lib/productSearch";
import type { ProductCardData } from "@/lib/product";
import { AnswerNotes, AnswerTables } from "./AnswerParts";
import { Choices } from "./Choices";
import { CompactCard } from "./CompactCard";
import styles from "./FindAnswer.module.css";
import ai from "./Ai.module.css";

const ENDED = "This search has changed or ended. Ask again to continue.";
type Problem = { text: string; retry?: SearchAction };
type Pick = { styleNo: string; name: string; colorCd?: string };

/**
 * 상품 찾기의 답 (AI-108 B, 사용자 승인 2026-12-24 "A, B, B"): 조건 줄 → 답 글 → 상품 → 더 보기 → 비교 → 선택 단추.
 * 더 보기는 아래에 이어 붙이고, 정렬과 조건은 처음부터 다시 보인다. 누를 때마다 서버가 마지막으로 준 토큰을 보낸다.
 * tile: 사진 검색에서 상품과 같은 크기로 맨 앞에 놓을 것(고객의 사진). 있으면 넓은 화면에서 나란히 보인다 (사진검색-1 A).
 * active: 마지막 답일 때만 조건·정렬·더 보기·선택을 누를 수 있다. 담기, 링크, 비교는 지난 답에서도 된다.
 */
export function FindAnswer({ runNo, answer, start, partial, active, onToken, onAsk, agentCd, tile, asked, seen }: {
  runNo: string; answer: AiAnswer<ProductCardData>; start: Found; partial: boolean; active: boolean; onToken: (token: string) => void; onAsk: (o: ChoiceOption) => void;
  /** 상품 찾기가 아닌 도우미(사진 검색)의 답이면 그 코드 */ agentCd?: string; tile?: ReactNode;
  /** 고객이 쓴 글. 사진 검색에서 적용한 조건과 나란히 보여 빠진 조건을 눈으로 알게 한다 (STB-159). 화면이 이 글을 해석하지는 않는다 */ asked?: string; seen?: { type: string | null; color: string | null } | null;
}) {
  const [found, setFound] = useState(start);
  const [busy, setBusy] = useState<string | null>(null);
  const [problem, setProblem] = useState<Problem | null>(null);
  const [refreshed, setRefreshed] = useState(false);   // 409를 한 번 겪어 답을 다시 읽음. 또 409면 이어 갈 수 없는 찾기다
  const [ended, setEnded] = useState(false);
  const [fresh, setFresh] = useState<string | null>(null);   // 더 보기로 처음 나온 상품: 초점을 옮긴다
  // 실행의 답에 든 단추는 번호로, 조회가 준 단추는 하는 일로 보낸다. 번호가 섞이지 않게 나눈다
  const [fromRun, setFromRun] = useState(true);
  const live = useRef(active);
  const countRef = useRef<HTMLParagraphElement>(null);
  const box = useRef<HTMLElement>(null);
  const side = !!tile;
  const { search, products, choices } = found;

  useEffect(() => {
    live.current = active;
    if (active) onToken(search.stateToken);
  }, [active, search.stateToken, onToken]);

  // 사진 검색의 답은 길다: 내 사진과 상품이 함께 보이게 답의 처음으로 굴린다
  useEffect(() => {
    if (side && active) box.current?.scrollIntoView({ block: "start" });
  }, [side, active]);

  async function run(act: SearchAction, key: string) {
    if (busy || ended || !active) return;
    setBusy(key);
    setProblem(null);
    try {
      const next = await searchProducts(search.stateToken, act, agentCd);
      if (!live.current) return;   // 그사이 새로 물었다: 늦게 온 결과로 지난 답을 바꾸지 않는다
      const more = "action" in act && act.action === "MORE";
      const all = more ? appendNew(products, next.products) : appendNew([], next.products);
      setFound({ ...next, products: all });
      setFromRun(false);
      setRefreshed(false);
      if (more && all.length > products.length) setFresh(all[products.length].styleNo!);
      else countRef.current?.focus();
    } catch (e) {
      if (live.current) await failed(e as { status?: number; code?: string }, act);
    } finally {
      setBusy(null);
    }
  }

  async function failed(e: { status?: number; code?: string }, act: SearchAction) {
    if (e.code === "AI_STATE_CHANGED") {
      if (refreshed) return void (setEnded(true), setProblem({ text: ENDED }));
      try {
        const again = readFound((await aiApi.get(runNo)).answer);
        if (!again) throw e;
        setFound(again);
        setFromRun(true);
        setRefreshed(true);
        setProblem({ text: "We refreshed this search. Please try again." });
      } catch {
        setEnded(true);
        setProblem({ text: ENDED });
      }
    } else if (e.status === 401 || e.status === 403) setProblem({ text: "Please sign in again." });
    else if (e.status === 429) setProblem({ text: "Please wait a moment and try again.", retry: act });
    else if (e.status === 400) setProblem({ text: "We couldn't use that value. Please try another one." });
    else setProblem({ text: "We couldn't update the results. Your current results are still here.", retry: act });
  }

  function choose(o: ChoiceOption) {
    if (o.kind === "TEXT") onAsk(o);
    else if (fromRun) void run({ choice: { runNo, optionNo: o.optionNo } }, `o${o.optionNo}`);
    else void run(o.op === "REMOVE" ? { action: "REMOVE", kind: o.kind, value: o.value } : { action: "SET", kind: o.kind, value: o.value ?? "" }, `o${o.optionNo}`);
  }

  const n = search.totalCount;
  const before = side && n !== null && search.withoutPriceCount !== null && search.withoutPriceCount > n ? search.withoutPriceCount : null;
  const missed = seen ? notFiltered(seen, search.conditions) : [];
  const off = !active || !!busy || ended;
  return (
    <article ref={box} className={ai.answer} aria-label="AI answer" aria-busy={!!busy || undefined}>
      <span className={ai.badge}>{answer.fake ? "Test model answer (no external AI is called)" : "AI answer"}</span>
      {side && <p>Similar items by type and color. They may not be the item in your photo.</p>}
      <div className={`${styles.search} ${side ? styles.searchWide : ""}`}>
        {side && asked && <p className={styles.asked}>You asked: “{asked}”</p>}
        {side && seen && <p className={styles.asked}>Seen in your photo: {[seen.type, seen.color].filter(Boolean).map((x) => codeWords(x!)).join(" · ")}</p>}
        {side && missed.length > 0 && <p className={form.alert} role="note">Seen in your photo but not in the filters: {missed.map(codeWords).join(", ")}.</p>}
        {side && <h3 className={styles.asked}>Applied filters{search.conditions.length === 0 && ": none"}</h3>}
        {search.conditions.length > 0 && (
          <ul className={styles.conditions} aria-label="What we looked for">
            {search.conditions.map((c) => (
              <ConditionChip
                key={`${c.kind}:${c.value}`}
                condition={c}
                named={side}
                off={off}
                onRemove={() => run({ action: "REMOVE", kind: c.kind, value: c.value }, "remove")}
                onBudget={(v) => run({ action: "SET", kind: "MAX_PRICE", value: v }, "budget")}
              />
            ))}
          </ul>
        )}
        {search.relaxed.length > 0 && <p className={styles.small}>Nothing matched your preference, so we left out: {search.relaxed.map((c) => c.label).join(", ")}.</p>}
        {/* removed의 source는 그 조건이 처음 들어온 곳이라 쓰지 않는다. 빼 달라고 한 곳은 늘 고객의 글이다 */}
        {search.removed.length > 0 && <p className={styles.small}>Removed: {search.removed.map((c) => c.label).join(", ")} (from your message)</p>}
        {search.notApplied.length > 0 && <p className={form.notice} role="note">We couldn&apos;t filter by: {search.notApplied.join(", ")}. Please check these yourself.</p>}
        {before !== null && <p className={styles.narrowed}>{before.toLocaleString("en-US")} <span aria-hidden="true">→</span><span className={styles.srOnly}>narrowed to</span> {n!.toLocaleString("en-US")} <small>with your price filter</small></p>}
        <p ref={countRef} role="status" tabIndex={-1} className={styles.count}>
          {n === null ? "" : n === 0 ? "No matches." : `${n.toLocaleString("en-US")}${search.exact ? "" : "+"} ${n === 1 && search.exact ? "match" : "matches"} · showing ${products.length}`}
        </p>
        {(n === null || n > 1) && products.length > 0 && (
          <div role="group" aria-label="Sort" className={styles.sorts}>
            {SEARCH_SORTS.map((s) => (
              <button key={s.value} type="button" className={styles.sort} aria-pressed={search.sort === s.value} disabled={off} onClick={() => search.sort !== s.value && run({ action: "SORT", sort: s.value }, s.value)}>
                {s.label}
              </button>
            ))}
          </div>
        )}
      </div>
      {/* 사진 검색의 답 글은 서버가 위의 문장과 같은 뜻으로 쓴 것이라 두 번 보이지 않는다 */}
      {fromRun && answer.text && !(side && answer.text.includes("may not be the item in your photo")) && <p>{answer.text}</p>}
      {fromRun && <AnswerTables answer={answer} />}
      <Results found={found} fresh={fresh} tile={tile} />
      {products.length > 0 &&
        (search.remainingCount === 0 ? (
          <p className={styles.small}>
            You&apos;ve seen them all.{n !== null && search.exact && n > products.length && ` ${n - products.length === 1 ? "1 was" : `${n - products.length} were`} shown earlier in this chat.`}
          </p>
        ) : (
          active && (
            <button type="button" className={styles.more} disabled={off} aria-busy={busy === "more" || undefined} onClick={() => run({ action: "MORE" }, "more")}>
              {busy === "more" ? "Loading…" : search.remainingCount === null ? "Show more" : `Show ${Math.min(4, search.remainingCount)} more`}
            </button>
          )
        ))}
      {problem && (
        <p className={form.alert} role="alert">
          {problem.text}{" "}
          {problem.retry && (
            <button type="button" className={ai.link} disabled={off} onClick={() => run(problem.retry!, "retry")}>
              Try again
            </button>
          )}
        </p>
      )}
      {choices && <Choices set={choices} now={search.conditions} off={off} onChoose={choose} />}
      {fromRun && <AnswerNotes answer={answer} partial={partial} />}
    </article>
  );
}

const codeWords = (code: string) => code.charAt(0) + code.slice(1).toLowerCase().replace(/_/g, " ");

/** 상품과 비교. 비교는 고객이 고른 상품만, 값은 상품 상세 API에서 지금 읽는다 (AI를 부르지 않음) */
function Results({ found, fresh, tile }: { found: Found; fresh: string | null; tile?: ReactNode }) {
  const { products, search } = found;
  const [picking, setPicking] = useState(false);
  const [picks, setPicks] = useState<Pick[]>([]);
  const [table, setTable] = useState<CompareTable | null>(null);
  const [state, setState] = useState<"loading" | "failed" | null>(null);
  const asked = useRef(0);
  const tableRef = useRef<HTMLDivElement>(null);
  const lining = search.conditions.filter((c) => c.kind === "MATERIAL").map((c) => c.label).join(" or ");
  const chosen = picks.filter((p) => products.some((x) => x.styleNo === p.styleNo));   // 조건을 바꿔 사라진 상품은 뺀다

  useEffect(() => {
    if (table) tableRef.current?.focus();
  }, [table]);

  const toggle = (p: Pick) => setPicks((l) => (l.some((x) => x.styleNo === p.styleNo) ? l.filter((x) => x.styleNo !== p.styleNo) : [...l.filter((x) => products.some((y) => y.styleNo === x.styleNo)), p]));
  async function compare() {
    const no = ++asked.current;
    setState("loading");
    setTable(null);
    try {
      const t = await compareProducts(chosen);
      if (no !== asked.current) return;
      setTable(t);
      setState(null);
    } catch {
      if (no === asked.current) setState("failed");
    }
  }
  function close() {
    asked.current++;
    setPicking(false);
    setPicks([]);
    setTable(null);
    setState(null);
  }

  if (!products.length) return tile ? <ol className={`${styles.list} ${styles.tiles}`}><li>{tile}</li></ol> : null;
  return (
    <>
      <ol className={`${styles.list} ${tile ? styles.tiles : ""}`}>
        {tile && <li>{tile}</li>}
        {products.map((p) => {
          const on = chosen.some((x) => x.styleNo === p.styleNo);
          return (
            <li key={p.styleNo}>
              <CompactCard
                product={p}
                colorCd={p.colorCd}
                focus={fresh === p.styleNo}
                tall={!!tile}
                checks={tile ? (price, same) => checksOf(search, price, same) : undefined}
                why={[p.why, p.liningOnly && lining ? `${lining} is in the lining only.` : ""].filter(Boolean).join(" ")}
                pick={picking ? { on, off: !on && chosen.length >= MAX_COMPARE, toggle: (colorCd) => toggle({ styleNo: p.styleNo!, name: p.styleNm ?? "", colorCd }) } : undefined}
              />
            </li>
          );
        })}
      </ol>
      {products.length > 1 && !picking && (
        <button type="button" className={styles.compare} onClick={() => setPicking(true)}>
          Compare these
        </button>
      )}
      {picking && (
        <div className={styles.picking}>
          <p role="status">{chosen.length < 2 ? "Choose 2 to 4 items to compare." : `${chosen.length} items selected.`}</p>
          <button type="button" className={styles.compare} disabled={chosen.length < 2 || state === "loading"} onClick={compare}>
            {state === "loading" ? "Comparing…" : chosen.length < 2 ? "Compare" : `Compare ${chosen.length} items`}
          </button>
          <button type="button" className={ai.link} onClick={close}>
            Close comparison
          </button>
        </div>
      )}
      {state === "failed" && (
        <p className={form.alert} role="alert">
          We couldn&apos;t load these items. Please try again.
        </p>
      )}
      {table && (
        <div ref={tableRef} tabIndex={-1} className={styles.compareWrap} role="region" aria-label="Comparison">
          <table className={table.heads.length > 2 ? styles.compareWide : styles.compareTable}>
            <caption>From the product pages, checked just now</caption>
            <thead>
              <tr>
                <td />
                {table.heads.map((h) => (
                  <th key={h.styleNo} scope="col">
                    {h.name}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {table.rows.map((r) => (
                <CompareRow key={r.label} {...r} />
              ))}
            </tbody>
            {table.size && (
              <tbody>
                <tr>
                  <th scope="rowgroup" colSpan={table.heads.length + 1}>
                    Measurements, size {table.size}
                  </th>
                </tr>
                {table.measures.map((r) => (
                  <CompareRow key={r.label} {...r} />
                ))}
              </tbody>
            )}
          </table>
          {table.note && <p className={styles.small}>{table.note}</p>}
        </div>
      )}
    </>
  );
}

function CompareRow({ label, cells }: { label: string; cells: string[] }) {
  return (
    <tr>
      <th scope="row">{label}</th>
      {cells.map((c, i) => (
        <td key={i}>{c}</td>
      ))}
    </tr>
  );
}

/** 조건 하나. 예산은 눌러서 숫자로 고친다 */
function ConditionChip({ condition: c, named, off, onRemove, onBudget }: { condition: Condition; /** 사진 검색: 무엇의 조건이고 어디서 왔는지 */ named: boolean; off: boolean; onRemove: () => void; onBudget: (won: string) => void }) {
  const [draft, setDraft] = useState<string | null>(null);
  const [error, setError] = useState("");
  const won = (draft ?? "").replace(/[,\s₩]/g, "");
  function save() {
    if (!/^[0-9]{1,9}$/.test(won) || Number(won) < 1) return setError("Enter an amount in won, numbers only (up to 9 digits).");
    setDraft(null);
    setError("");
    onBudget(String(Number(won)));
  }
  if (draft !== null)
    return (
      <li className={styles.budget}>
        <form onSubmit={(e) => (e.preventDefault(), save())}>
          <label>
            Highest price (₩)
            <input autoFocus inputMode="numeric" value={draft} aria-invalid={!!error} onChange={(e) => (setDraft(e.target.value), setError(""))} />
          </label>
          <button type="submit" className={ai.link} disabled={off}>
            Update
          </button>
          <button type="button" className={ai.link} onClick={() => (setDraft(null), setError(""))}>
            Cancel
          </button>
          {error ? (
            <p role="alert" className={styles.error}>
              {error}
            </p>
          ) : (
            <p className={styles.small}>{/^[0-9]{1,9}$/.test(won) ? `Up to ${formatPrice(Number(won))}` : ""}</p>
          )}
        </form>
      </li>
    );
  return (
    <li className={styles.condition}>
      <span>
        {named || c.source ? sourced(c) : c.label}
        {!c.must && " (nice to have)"}
      </span>
      {isBudget(c.kind) && (
        <button type="button" className={styles.edit} disabled={off} aria-label={`Edit ${c.label}`} onClick={() => setDraft(Number(c.value).toLocaleString("en-US"))}>
          Edit
        </button>
      )}
      <button type="button" className={styles.remove} disabled={off} aria-label={`Remove ${c.label}`} onClick={onRemove}>
        ×
      </button>
    </li>
  );
}
