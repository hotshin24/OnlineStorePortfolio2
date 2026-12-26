"use client";

import Image from "next/image";
import { benefitText } from "@/lib/coupons";
import { formatPrice } from "@/lib/format";
import { fits, OTHER_CARD, payName, pickOf, choiceOf, type BetterPayment, type PaymentOffer } from "@/lib/paymentDiscount";
import { PAY_METHODS } from "@/lib/payment";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import form from "@/components/ui/Form.module.css";
import choices from "@/components/ui/ChoiceCards.module.css";
import styles from "./PaymentMethods.module.css";

// 결제 수단 고르기와 수단에 붙은 할인 (결제수단할인-화면 A). 할인이 붙는지, 얼마인지, 무엇이 더 유리한지는 서버의 미리 보기가 정한다.
// 다른 수단이 더 유리해도 알리기만 하고, 고객이 누를 때만 바꾼다 (PYC-255 A).
type Props = {
  method: string;
  /** 고른 카드사. "" = 고르지 않음 */
  card: string;
  onChange: (method: string, card: string) => void;
  offers: PaymentOffer[];
  /** 지금 고른 수단으로 받은 할인 */
  applied: { name: string; amt: number } | null;
  better: BetterPayment | null;
  /** 금액이 달라졌을 때: 앞 금액과 새 금액 */
  changed: { from: number; to: number } | null;
  /** 다른 카드로 낸 결제를 정리하는 동안: 같은 주문을 같은 수단으로만 다시 낸다 */
  locked: boolean;
  unavailable?: (code: string) => string | null;
};

export function PaymentMethods({ method, card, onChange, offers, applied, better, changed, locked, unavailable }: Props) {
  const cards = offers.filter((o) => o.condition.cardCompanyCd);
  const chosen = choiceOf(method, card);
  const here = offers.filter((o) => fits(o.condition, PAY_METHODS.find((m) => m.code === method)!) && (o.condition.cardCompanyCd === null || o.condition.cardCompanyCd === chosen.cardCompanyCd));
  const short = applied ? undefined : here.find((o) => o.stateCd === "MIN_PURCHASE" && o.shortAmt);
  const lesser = applied ? undefined : here.find((o) => o.stateCd === "LESS_BENEFICIAL");
  const out = applied ? undefined : here.find((o) => o.stateCd === "BUDGET_EXHAUSTED");
  const need = applied && here.find((o) => o.stateCd === "APPLIED" && o.name === applied.name);

  const hint = (code: string) => {
    const own = offers.find((o) => o.condition.cardCompanyCd === null && fits(o.condition, PAY_METHODS.find((m) => m.code === code)!));
    if (own) return benefitText(own.benefit);
    if (code !== "CARD" || cards.length === 0) return null;
    return cards.length === 1 ? `${benefitText(cards[0].benefit)} with ${payName(cards[0].condition)}` : "Discounts with selected cards";
  };

  return (
    <div className={styles.box}>
      <fieldset className={choices.group} disabled={locked}>
        <legend className={styles.srOnly}>Payment method</legend>
        {(["CARD", "EASY_PAY"] as const).map((kind) => <div key={kind}>
          <h3 className={choices.heading}>{kind === "CARD" ? "Card" : "Easy pay"}</h3>
          <div className={choices.cards}>{PAY_METHODS.filter((m) => m.paymentMethodCd === kind).map((m) => (
            <label key={m.code} className={choices.choice} data-selected={method === m.code}>
              <input type="radio" name="pay" value={m.code} checked={method === m.code} disabled={!!unavailable?.(m.code)} onChange={() => onChange(m.code, "")} />
              <span>{m.code === "CARD" && <svg aria-hidden="true" width="28" height="20" viewBox="0 0 28 20" fill="none"><rect x="1" y="1" width="26" height="18" rx="3" stroke="currentColor"/><path d="M1 6h26M5 14h7" stroke="currentColor"/></svg>}{m.code === "TOSS_PAY" ? <Image src="/payments/toss-pay.png" alt={m.label} width={124} height={40} className={choices.logo} unoptimized /> : <strong>{m.label}</strong>}<small className={choices.description}>{m.code === "CARD" ? "Credit or debit card" : "Continue with your wallet"}</small>{unavailable?.(m.code) && <span className={styles.hint}> {unavailable(m.code)}</span>}{hint(m.code) && <span className={styles.hint}> {hint(m.code)}</span>}</span><span className={choices.tick} aria-hidden="true">{method === m.code ? "✓" : ""}</span>
            </label>
          ))}</div>
        </div>)}
      </fieldset>
      {method === "CARD" && cards.length > 0 && !locked && (
        <ListboxSelect
          size="form"
          label="Card company"
          options={[
            { value: "", label: "Choose your card company" },
            ...cards.map((o) => ({ value: o.condition.cardCompanyCd!, label: `${payName(o.condition)} · ${benefitText(o.benefit)}` })),
            { value: OTHER_CARD, label: "Other card" },
          ]}
          value={card}
          onChange={(v) => onChange("CARD", v)}
        />
      )}
      {applied && (
        <div className={styles.applied}>
          <p>
            {applied.name} applied: −{formatPrice(applied.amt)}
          </p>
          {need && <p className={styles.sub}>This discount only works if you pay with {payName(need.condition, true)}.</p>}
        </div>
      )}
      {short && (
        <p className={styles.sub}>
          Spend {formatPrice(short.shortAmt!)} more to get {benefitText(short.benefit)} with {payName(short.condition)}.
        </p>
      )}
      {lesser && <p className={styles.sub}>Your other discount is better than {lesser.name}, so we kept that.</p>}
      {out && <p className={styles.sub}>{out.name} has just run out.</p>}
      {better && !locked && (
        <p className={styles.sub}>
          You&apos;d save {formatPrice(better.saveAmt)} more with {payName(better.condition)}.{" "}
          <button
            type="button"
            disabled={!!unavailable?.(pickOf(better.condition).method)}
            className={form.textLink}
            onClick={() => {
              const to = pickOf(better.condition);
              if (!unavailable?.(to.method)) onChange(to.method, to.card);
            }}
          >
            Use {payName(better.condition)}
          </button>
        </p>
      )}
      <p className={styles.changed} role="status">
        {changed && `Your total changed from ${formatPrice(changed.from)} to ${formatPrice(changed.to)}. Please check the items below again.`}
      </p>
    </div>
  );
}
