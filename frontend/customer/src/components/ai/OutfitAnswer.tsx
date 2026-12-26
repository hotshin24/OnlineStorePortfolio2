"use client";

import Image from "next/image";
import Link from "next/link";
import { useId, useRef, useState } from "react";
import { useShell } from "@/components/layout/ShellProvider";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import form from "@/components/ui/Form.module.css";
import { mediaSrc } from "@/config/site";
import { SIZE_ENABLED } from "@/lib/ai";
import { formatPrice } from "@/lib/format";
import { addOutfit, changeOutfit, partName, undoOutfit, type BagResult, type Outfit, type Pick, type Piece, type Swap, type Swaps } from "@/lib/outfit";
import { productHref, type ProductCardData } from "@/lib/product";
import type { ChoiceSet } from "@/lib/productSearch";
import type { AnswerView } from "./AiConversation";
import { AnswerNotes } from "./AnswerParts";
import { NotApplied } from "./NotApplied";
import { Choices } from "./Choices";
import ai from "./Ai.module.css";
import styles from "./Stylist.module.css";

const STATE: Record<BagResult["state"], string> = {
  failed: "Could not add", added: "Added", ready: "Available, not added", soldOut: "Sold out, not added", limit: "You already have the most we sell per order, not added", full: "Your bag is full, not added",
};
const toPick = (p: Piece): Pick => ({ part: p.part, styleNo: p.styleNo, colorCd: p.colorCd, skuId: p.skuId, include: p.included });
const chip = (p: ProductCardData | null, colorCd: string | null) => p?.colors?.find((c) => c.colorCd === colorCd) ?? p?.colors?.[0];
const items = (n: number) => `${n} ${n === 1 ? "item" : "items"}`;

/** 코디 한 벌. 바꾸기, 사이즈, 빼기는 AI를 부르지 않고 누를 때마다 서버가 가격, 재고, 합계를 다시 준다 (사용자 승인 2026-12-25) */
export function OutfitAnswer({ view: v, start, choices, notApplied = [] }: { view: AnswerView; start: Outfit | null; choices: ChoiceSet | null; notApplied?: string[] }) {
  return (
    <article className={ai.answer} aria-label="AI answer">
      <span className={ai.badge}>{v.answer.fake ? "Test model answer (no external AI is called)" : "AI answer"}</span>
      <NotApplied items={notApplied} />
      {v.answer.text && <p>{v.answer.text}</p>}
      {start && <OutfitBox view={v} start={start} />}
      {choices && <Choices set={choices} now={[]} off={!v.active} onChoose={(o) => v.ask(o.label, { choice: { runNo: v.turn.run!.runNo, optionNo: o.optionNo } })} />}
      <AnswerNotes answer={v.answer} partial={v.partial} />
      {start && v.active && (
        <button type="button" className={ai.link} onClick={() => v.ask("Show me a different outfit")}>
          Try another outfit
        </button>
      )}
    </article>
  );
}

function OutfitBox({ view: v, start }: { view: AnswerView; start: Outfit }) {
  const id = useId();
  const { setBagOpen } = useShell();
  const run = v.turn.run!;
  const [outfit, setOutfit] = useState(start);
  const [picks, setPicks] = useState(() => start.pieces.map(toPick));
  const [swap, setSwap] = useState<{ part: string; skip: string[]; found: Swaps | null } | null>(null);
  const [busy, setBusy] = useState(false);
  const [adding, setAdding] = useState(false);
  const [problem, setProblem] = useState("");
  const [ended, setEnded] = useState(false);
  const [results, setResults] = useState<BagResult[] | null>(null);
  const [undo, setUndo] = useState<number[] | null>(null);
  const [note, setNote] = useState("");
  const no = useRef(0);
  const sizeRefs = useRef<Record<string, HTMLButtonElement | null>>({});
  const off = !v.active || ended || adding;

  /** 바꾼 것을 서버에 보내고 돌려받은 값만 보인다. 실패하면 바꾸기 전으로 돌린다 */
  async function send(next: Pick[], look?: { part: string; skip: string[] }) {
    const mine = ++no.current, before = picks;
    setPicks(next);
    setBusy(true);
    setProblem("");
    setResults(null);
    setUndo(null);
    setNote("");
    try {
      const r = await changeOutfit({ conversationNo: run.conversationNo!, runNo: run.runNo }, next, look);
      if (mine !== no.current) return null;
      setOutfit(r.outfit);
      if (look) setSwap({ ...look, found: r.swaps });
      return r.outfit;
    } catch (e) {
      if (mine !== no.current) return null;
      setPicks(before);
      if (look) setSwap(null);
      const { code, status } = e as { code?: string; status?: number };
      if (code === "AI_STATE_CHANGED") setEnded(true);
      setProblem(code === "AI_STATE_CHANGED" ? "Your outfit has changed. Please check the latest answer." : status === 401 || status === 403 ? "Please sign in again." : status === 429 ? "Please wait a moment and try again." : "We couldn't update your outfit. Nothing was changed.");
      return null;
    } finally {
      if (mine === no.current) setBusy(false);
    }
  }
  const change = (part: string, p: Partial<Pick>) => picks.map((x) => (x.part === part ? { ...x, ...p } : x));

  async function take(part: string, s: Swap) {
    setSwap(null);
    if (await send(change(part, { styleNo: s.product.styleNo!, colorCd: s.colorCd, skuId: null, include: true }))) sizeRefs.current[part]?.focus();
  }

  const wanted = picks.filter((p) => p.include);
  const empty = wanted.find((p) => p.skuId === null);
  async function add() {
    if (empty) {
      setProblem(`Please select a size for: ${wanted.filter((p) => p.skuId === null).map((p) => partName(p.part)).join(", ")}.`);
      sizeRefs.current[empty.part]?.focus();
      return;
    }
    if (adding) return;
    const shown = outfit;
    setAdding(true);
    try {
      const now = await send(picks);
      if (!now) return;
      if (now.totalAmt !== null && now.totalAmt !== shown.totalAmt) return setProblem(`Prices just changed, so nothing was added. The new total is ${formatPrice(now.totalAmt)}. Please check and add again.`);
      const r = await addOutfit(now);
      setResults(r);
      const added = now.pieces.filter((p) => p.included).filter((_, i) => r[i]?.state === "added").map((p) => p.skuId!);
      setUndo(added.length ? added : null);
    } catch {
      setProblem("We couldn't update your bag. Please check your bag before trying again.");
    } finally { setAdding(false); }
  }

  async function undoAdded() {
    if (!undo || adding) return;
    setAdding(true);
    try {
      const remaining = await undoOutfit(undo);
      setUndo(remaining.length ? remaining : null);
      setResults(null);
      setNote(remaining.length ? "Some items couldn't be removed. Please check your bag before trying again." : "Removed from your bag.");
    } finally { setAdding(false); }
  }

  const missing = outfit.pieces.find((p) => p.included && !p.inStock);
  const left = outfit.budgetAmt !== null && outfit.totalAmt !== null ? outfit.budgetAmt - outfit.totalAmt : null;
  const allAdded = !!results?.length && results.every((r) => r.state === "added");
  return (
    <section aria-labelledby={`${id}-h`} aria-busy={busy || undefined}>
      <h3 id={`${id}-h`} className={styles.title}>
        Your outfit
      </h3>
      <ul className={styles.pieces}>
        {outfit.pieces.map((p) => {
          const c = chip(p.product, p.colorCd), name = p.product?.styleNm ?? partName(p.part), photo = c?.thumbnailUrl ?? p.product?.thumbnailUrl;
          const pick = picks.find((x) => x.part === p.part)!, looking = swap?.part === p.part, swapId = `${id}-swap-${p.part}`;
          return (
            <li key={p.part} className={styles.piece}>
              <div className={styles.media}>{photo && <Image src={mediaSrc(photo)!} alt="" fill sizes="88px" unoptimized />}</div>
              <div className={styles.text}>
                <label className={styles.check}>
                  <input type="checkbox" checked={pick.include} disabled={off} onChange={(e) => void send(change(p.part, { include: e.target.checked }))} />
                  <span>
                    {partName(p.part)}
                    <span className={form.srOnly}>, include {name}</span>
                  </span>
                </label>
                {p.product ? <Link href={productHref(p.styleNo, c?.colorCd)}>{name}</Link> : <span>{name}</span>}
                <p className={styles.small}>{c?.colorDisplayNm}</p>
                <p>{p.inStock ? formatPrice(p.priceAmt) : "Sold out"}</p>
                {!!c?.sizes?.length && (
                  <ListboxSelect
                    label="Size"
                    options={c.sizes.map((s) => ({ value: String(s.skuId), label: `${s.sizeCd}${s.purchasable ? "" : " - Sold out"}`, disabled: !s.purchasable }))}
                    value={pick.skuId === null ? null : String(pick.skuId)}
                    disabled={off || !pick.include}
                    buttonRef={(el) => {
                      sizeRefs.current[p.part] = el;
                    }}
                    onChange={(value) => void send(change(p.part, { colorCd: c.colorCd ?? null, skuId: Number(value) }))}
                  />
                )}
                <p className={styles.links}>
                  <FindSize styleNo={p.styleNo} name={name} />
                  <button type="button" className={ai.link} disabled={off} aria-expanded={looking} aria-controls={swapId}
                    onClick={() => (looking ? setSwap(null) : (setSwap({ part: p.part, skip: [], found: null }), void send(picks, { part: p.part, skip: [] })))}>
                    Swap<span className={form.srOnly}> {name}</span>
                  </button>
                </p>
              </div>
              {looking && (
                <div id={swapId} className={styles.swaps}>
                  {!swap.found ? (
                    <p role="status">Looking for other options…</p>
                  ) : swap.found.items.length ? (
                    <>
                      <ul aria-label={`Other options for ${partName(p.part).toLowerCase()}`}>
                        {swap.found.items.map((s) => {
                          const sc = chip(s.product, s.colorCd), src = sc?.thumbnailUrl ?? s.product.thumbnailUrl;
                          return (
                            <li key={s.product.styleNo}>
                              <button type="button" className={styles.option} disabled={off} onClick={() => void take(p.part, s)}>
                                <span className={styles.thumb}>{src && <Image src={mediaSrc(src)!} alt="" fill sizes="48px" unoptimized />}</span>
                                <span>
                                  {s.product.styleNm} <small>{sc?.colorDisplayNm}</small>
                                  <br />
                                  {formatPrice(s.priceAmt)}
                                  {s.totalAmt !== null && <small> · Total {formatPrice(s.totalAmt)}</small>}
                                </span>
                              </button>
                            </li>
                          );
                        })}
                      </ul>
                      <button type="button" className={ai.link} disabled={off} onClick={() => void send(picks, { part: p.part, skip: [...swap.skip, ...swap.found!.items.map((s) => s.product.styleNo!)] })}>
                        Show others
                      </button>
                    </>
                  ) : (
                    <p role="status">
                      {swap.skip.length ? "You've seen every option." : "No other option within your budget."}
                      {swap.found.cheapestTotalAmt !== null && ` The lowest total would be ${formatPrice(swap.found.cheapestTotalAmt)}.`}
                    </p>
                  )}
                </div>
              )}
            </li>
          );
        })}
      </ul>
      <dl className={styles.total} aria-live="polite">
        <dt>Total ({items(wanted.length)})</dt>
        <dd>{outfit.totalAmt === null ? "-" : formatPrice(outfit.totalAmt)}</dd>
        {outfit.budgetAmt !== null && (
          <>
            <dt>{outfit.budgetBelow ? "Budget, under" : "Budget"}</dt>
            <dd>{formatPrice(outfit.budgetAmt)}</dd>
          </>
        )}
        {outfit.overBudgetAmt === null && left !== null && left >= 0 && (
          <>
            <dt>Left</dt>
            <dd>{formatPrice(left)}</dd>
          </>
        )}
      </dl>
      {missing && <p>Choose another {partName(missing.part).toLowerCase()} to see the total.</p>}
      {outfit.overBudgetAmt !== null && <p role="status">{outfit.overBudgetAmt > 0 ? `${formatPrice(outfit.overBudgetAmt)} over your budget.` : "This isn't under your budget."}</p>}
      {problem && (
        <p className={form.alert} role="alert">
          {problem}
        </p>
      )}
      <button type="button" className={empty ? styles.wait : styles.main} disabled={off || busy || !wanted.length} onClick={() => void add()}>
        {adding ? "Checking prices and stock…" : empty ? "Select sizes" : `Add ${items(wanted.length)} to bag`}
      </button>
      {results && (
        <div role="status" className={styles.results}>
          <p>{allAdded ? `Added ${items(results.length)} to your bag.` : results.some((r) => r.state === "added") ? "Some items were added. Please check the results below before adding again." : "Nothing was added. Please check the results below."}</p>
          <ul>
            {results.map((r) => (
              <li key={r.styleNo}>
                {r.name}: {r.error || STATE[r.state]}
              </li>
            ))}
          </ul>
        </div>
      )}
      {undo && (
        <p className={styles.links}>
          <button type="button" className={ai.link} onClick={() => setBagOpen(true)}>
            View bag
          </button>
          <button type="button" className={ai.link} disabled={adding} onClick={() => void undoAdded()}>
            Undo
          </button>
        </p>
      )}
      {note && <p role="status">{note}</p>}
      {v.active && left !== null && left > 0 && !outfit.pieces.some((p) => p.part === "OUTER") && outfit.pieces.length < 6 && (
        <button type="button" className={ai.link} onClick={() => v.ask("Add outerwear to this outfit")}>
          Add outerwear with the {formatPrice(left)} left
        </button>
      )}
    </section>
  );
}

function FindSize({ styleNo, name }: { styleNo: string; name: string }) {
  const { openAi } = useShell();
  if (!SIZE_ENABLED) return null;
  return (
    <button type="button" className={ai.link} onClick={() => openAi("size", styleNo, name)}>
      Find my size<span className={form.srOnly}> for {name}</span>
    </button>
  );
}
