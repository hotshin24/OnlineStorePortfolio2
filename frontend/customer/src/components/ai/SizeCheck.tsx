"use client";

import { useEffect, useId, useRef, useState } from "react";
import { Field } from "@/components/ui/Field";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import form from "@/components/ui/Form.module.css";
import table from "@/components/ui/Table.module.css";
import { checkSize, measuredParts, partLabel, partsFor, type MeasuredOn, type SizeInput, type SizeResult } from "@/lib/sizeCheck";
import styles from "./Size.module.css";

const LIKE: Record<string, { text: string; to: MeasuredOn; label: string }> = {
  LOOKS_LIKE_BODY: { text: "That looks like a body measurement.", to: "BODY", label: "Compare as my body" },
  LOOKS_LIKE_GARMENT: { text: "That looks like clothes laid flat.", to: "GARMENT", label: "Compare as clothes" },
};
const cm = (n: number) => `${Math.abs(n)} cm`;
const difference = (n: number | null) => (n === null ? "-" : n === 0 ? "Same" : `${cm(n)} ${n > 0 ? "larger" : "smaller"}`);
const room = (n: number | null) => (n === null ? "-" : n === 0 ? "No room" : n > 0 ? `${cm(n)} of room` : `${cm(n)} smaller than you`);

/** 치수 한 부위를 우리 서버에서 견준다. AI를 부르지 않는다. 넣은 값은 이 칸의 상태로만 있고, 쪽을 떠나면 비운다. "맞는다"고 말하지 않는다 */
export function SizeCheck({ styleNo, styleNm }: { styleNo: string; styleNm?: string }) {
  const id = useId();
  const [item, setItem] = useState<{ name: string; parts: string[] } | "failed" | null>(null);
  const [on, setOn] = useState<MeasuredOn>("GARMENT");
  const [part, setPart] = useState<string | null>(null);
  const [value, setValue] = useState("");
  const [unit, setUnit] = useState<"CM" | "INCH">("CM");
  const [error, setError] = useState("");
  const [problem, setProblem] = useState("");
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<SizeResult | null>(null);
  const box = useRef<HTMLDivElement>(null);
  const field = useRef<HTMLDivElement>(null);
  const asked = useRef(0);

  useEffect(() => {
    let alive = true;
    measuredParts(styleNo).then((x) => alive && setItem(x), () => alive && setItem("failed"));
    return () => {
      alive = false;
    };
  }, [styleNo]);
  // 다른 쪽으로 갔다가 뒤로 와도 앞 사람의 치수가 남지 않게 (브라우저가 화면을 통째로 되살리는 때)
  useEffect(() => {
    const clear = () => (asked.current++, setValue(""), setResult(null), setProblem(""), setError(""), setBusy(false));
    window.addEventListener("pagehide", clear);
    return () => window.removeEventListener("pagehide", clear);
  }, []);
  useEffect(() => {
    if (result) box.current?.focus();
  }, [result]);

  const parts = item && item !== "failed" ? partsFor(item.parts, on) : [];
  const chosen = part && parts.includes(part) ? part : null;
  /** 넣은 것이 바뀌면 앞의 결과는 그 값의 것이 아니다 */
  const edit = (f: () => void) => (asked.current++, setResult(null), setProblem(""), setError(""), setBusy(false), f());

  async function compare(as: MeasuredOn = on, confirmed = false) {
    const v = value.trim().replace(",", ".");
    if (!chosen) return setProblem("Please choose a part.");
    if (!/^[0-9]{1,3}(\.[0-9])?$/.test(v) || Number(v) < 1 || Number(v) > 300) return setError("Enter a number from 1 to 300, with up to one decimal place.");
    const mine = ++asked.current;
    setBusy(true);
    setProblem("");
    setResult(null);
    try {
      const input: SizeInput = { measuredOn: as, part: chosen, value: v, unit, ...(confirmed ? { confirmed: true as const } : undefined) };
      const r = await checkSize(styleNo, input);
      if (mine === asked.current) setResult(r);
    } catch (e) {
      if (mine !== asked.current) return;
      const { status } = e as { status?: number };
      setProblem(status === 429 ? "Please wait a moment and try again." : status === 404 ? "This item is no longer available." : status === 400 ? "We couldn't use that number. Please check it." : "We couldn't compare just now. Please try again.");
    } finally {
      if (mine === asked.current) setBusy(false);
    }
  }

  const like = result?.ask ? LIKE[result.ask] : undefined;
  const body = result?.measuredOn === "BODY";
  return (
    <section aria-labelledby={`${id}-h`}>
      <p>Sizing for {styleNm ?? (item && item !== "failed" ? item.name : "this item")}</p>
      <h3 id={`${id}-h`} className={styles.title}>
        Compare measurements
      </h3>
      <p className={styles.small}>We compare on our own server. Your numbers aren&apos;t saved or sent to AI.</p>
      {item === null ? (
        <p role="status">Loading measurements…</p>
      ) : item === "failed" ? (
        <p className={form.alert} role="alert">
          We couldn&apos;t load this item. Please try again later.
        </p>
      ) : !item.parts.length ? (
        <p>We don&apos;t have measurements for this item.</p>
      ) : (
        <form className={styles.form} aria-label="Your measurement" noValidate autoComplete="off" onSubmit={(e) => (e.preventDefault(), void compare())}>
          <fieldset className={styles.fieldset}>
            <legend>What did you measure?</legend>
            {(["GARMENT", "BODY"] as const).map((x) => (
              <label key={x} className={styles.check}>
                <input type="radio" name={`${id}-on`} checked={on === x} onChange={() => edit(() => setOn(x))} />
                <span>{x === "GARMENT" ? "Clothes I own, laid flat" : "My body"}</span>
              </label>
            ))}
          </fieldset>
          {parts.length ? (
            <>
              <ListboxSelect label="Part" size="form" options={parts.map((p) => ({ value: p, label: partLabel(p) }))} value={chosen} onChange={(p) => edit(() => setPart(p))} />
              <div ref={field}>
                <Field label="Measurement" value={value} inputMode="decimal" autoComplete="off" maxLength={5} error={error || undefined} onChange={(e) => edit(() => setValue(e.target.value))} />
              </div>
              <fieldset className={styles.fieldset}>
                <legend>Unit</legend>
                {(["CM", "INCH"] as const).map((x) => (
                  <label key={x} className={styles.check}>
                    <input type="radio" name={`${id}-unit`} checked={unit === x} onChange={() => edit(() => setUnit(x))} />
                    <span>{x === "CM" ? "cm" : "inch"}</span>
                  </label>
                ))}
              </fieldset>
              <button type="submit" className={styles.main} aria-busy={busy || undefined}>
                {busy ? "Comparing…" : "Compare"}
              </button>
            </>
          ) : (
            <p>We can&apos;t compare this item with your body. Measure clothes you own instead.</p>
          )}
        </form>
      )}
      {problem && (
        <p className={form.alert} role="alert">
          {problem}
        </p>
      )}
      {result?.ask && (
        <div ref={box} tabIndex={-1} role="status" className={form.notice}>
          {like ? (
            <>
              <p>{like.text}</p>
              <p className={styles.links}>
                <button type="button" className={styles.link} onClick={() => (setOn(like.to), void compare(like.to, true))}>
                  {like.label}
                </button>
                <button type="button" className={styles.link} onClick={() => void compare(on, true)}>
                  My first choice is right
                </button>
                <button type="button" className={styles.link} onClick={() => (setResult(null), field.current?.querySelector("input")?.focus())}>
                  Change the number
                </button>
              </p>
            </>
          ) : (
            <p>We can&apos;t compare this part with your body. Measure clothes you own instead.</p>
          )}
        </div>
      )}
      {result && !result.ask && (
        <div ref={box} tabIndex={-1} role="region" aria-label="Size comparison" className={styles.result}>
          <p>{body ? "This shows how much room there is" : "Closest first. This shows the difference"} in cm, not whether it will fit you.</p>
          <table className={table.table}>
            <caption>
              {partLabel(result.part)}, compared with {body ? "your body" : "your clothes"}
            </caption>
            <thead>
              <tr>
                <th scope="col">Size</th>
                <th scope="col">This item</th>
                <th scope="col">{body ? "Room" : "Difference"}</th>
                <th scope="col">Stock</th>
              </tr>
            </thead>
            <tbody>
              {result.rows.map((r) => (
                <tr key={`${r.piece ?? ""}.${r.size}`}>
                  <th scope="row">
                    {r.size}
                    {r.piece !== null && <small> Piece {r.piece}</small>}
                  </th>
                  <td>{r.garmentCm} cm</td>
                  <td>{body ? room(r.roomCm) : difference(r.differenceCm)}</td>
                  <td>{r.inStock ? "In stock" : "Sold out"}</td>
                </tr>
              ))}
            </tbody>
          </table>
          {body && result.part !== "FOOT_LENGTH" && <p className={styles.small}>This item is measured laid flat. We doubled it to compare with a measurement around your body.</p>}
        </div>
      )}
    </section>
  );
}
