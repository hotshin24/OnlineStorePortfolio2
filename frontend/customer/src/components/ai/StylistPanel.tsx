"use client";

import { useId, useState } from "react";
import { Field } from "@/components/ui/Field";
import { AGENT } from "@/lib/ai";
import { formatPrice } from "@/lib/format";
import { readOutfit } from "@/lib/outfit";
import { readChoices } from "@/lib/productSearch";
import { AiConversation } from "./AiConversation";
import { readNotApplied } from "./NotApplied";
import { OutfitAnswer } from "./OutfitAnswer";
import styles from "./Stylist.module.css";

const FOR = ["Men", "Women"], OCCASIONS = ["Work", "Date", "Trip", "Party", "Everyday"];

/** 서랍의 "Style me" 탭 (사용자 승인 2026-12-25). styleNo: 이 상품에서 시작한 코디 */
export function StylistPanel({ styleNo, styleNm, onRemove }: { styleNo?: string; styleNm?: string; onRemove: () => void }) {
  return (
    <AiConversation
      agentCd={AGENT.style}
      label="Style me"
      placeholder="Change one piece, color or budget"
      context={styleNo ? { screenCd: "PRODUCT_DETAIL", targetNo: styleNo } : undefined}
      intro={(ask) => <Brief start={styleNo ? (styleNm ?? styleNo) : undefined} onRemove={onRemove} onAsk={ask} />}
      render={(v) => {
        const raw = v.turn.run?.answer, outfit = readOutfit((raw as { outfit?: unknown } | null)?.outfit), choices = readChoices(raw);
        const notApplied = readNotApplied((raw as { notApplied?: unknown } | null)?.notApplied);
        return outfit || choices || notApplied.length ? <OutfitAnswer key={v.turn.key} view={v} start={outfit} choices={choices} notApplied={notApplied} /> : null;
      }}
    />
  );
}

/** 고른 값을 한 문장으로 이어 묻는다. 보낸 문장은 대화에 그대로 보인다 */
function Brief({ start, onRemove, onAsk }: { start?: string; onRemove: () => void; onAsk: (q: string) => void }) {
  const id = useId();
  const [who, setWho] = useState("");
  const [occasion, setOccasion] = useState("");
  const [wish, setWish] = useState("");
  const [budget, setBudget] = useState("");
  const [error, setError] = useState("");
  const won = budget.replace(/[,\s₩]/g, "");

  function submit() {
    if (won && (!/^[0-9]{1,9}$/.test(won) || Number(won) < 1)) return setError("Enter an amount above 0, numbers only.");
    const parts = [start ? "An outfit with this item" : "An outfit", who && `for ${who.toLowerCase()}`, occasion && `for ${occasion === "Everyday" ? "everyday wear" : `a ${occasion.toLowerCase()}${occasion === "Work" ? " day" : ""}`}`, won && `up to ${formatPrice(Number(won))} in total`];
    onAsk(`${parts.filter(Boolean).join(", ")}.${wish.trim() ? ` ${wish.trim()}` : ""}`);
  }
  const radios = (name: string, legend: string, list: string[], value: string, set: (v: string) => void) => (
    <fieldset className={styles.fieldset}>
      <legend>{legend}</legend>
      {list.map((v) => (
        <label key={v} className={styles.check}>
          <input type="radio" name={`${id}-${name}`} checked={value === v} onChange={() => set(v)} />
          <span>{v}</span>
        </label>
      ))}
    </fieldset>
  );
  return (
    <form className={styles.brief} aria-label="Outfit request" noValidate onSubmit={(e) => (e.preventDefault(), submit())}>
      {start && (
        <p>
          Starting with {start}.{" "}
          <button type="button" className={styles.link} onClick={onRemove}>
            Remove
          </button>
        </p>
      )}
      {radios("for", "For", FOR, who, setWho)}
      {radios("occasion", "Occasion", OCCASIONS, occasion, setOccasion)}
      <Field label="Style or things you own (optional)" value={wish} maxLength={200} onChange={(e) => setWish(e.target.value)} hint="Please don't include your height, weight or health details." />
      <Field label="Total budget (₩, optional)" value={budget} inputMode="numeric" error={error || undefined} onChange={(e) => (setBudget(e.target.value), setError(""))} />
      <button type="submit" className={styles.main}>
        Suggest an outfit
      </button>
    </form>
  );
}
