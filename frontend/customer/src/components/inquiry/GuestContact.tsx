"use client";

import { Field } from "@/components/ui/Field";
import form from "@/components/ui/Form.module.css";
import styles from "./Inquiry.module.css";

// 비회원의 이름과 휴대폰, 수집 동의 (G1, D1이 함께 쓴다)
export type Who = { name: string; mobile: string; agreed: boolean };
export type WhoErrors = Partial<Record<"name" | "mobile" | "agreed", string>>;
export const NOBODY: Who = { name: "", mobile: "", agreed: false };
export const digits = (v: string) => v.replace(/\D/g, "");
export const masked = (v: string) => digits(v).replace(/^(\d{3})\d+(\d{4})$/, "$1-****-$2");
export const checkWho = (w: Who): WhoErrors => ({
  name: w.name.trim() ? undefined : "Enter your name.",
  mobile: /^01\d{8,9}$/.test(digits(w.mobile)) ? undefined : "Enter your mobile number, for example 010-1234-5678.",
  agreed: w.agreed ? undefined : "Please agree so that we can answer you.",
});

export function GuestContact({ who, errors, onChange }: { who: Who; errors: WhoErrors; onChange: (w: Who) => void }) {
  return (
    <>
      <div data-part="name">
        <Field label="Your name (required)" autoComplete="name" maxLength={34} value={who.name} error={errors.name} onChange={(e) => onChange({ ...who, name: e.target.value })} />
      </div>
      <div data-part="mobile">
        <Field label="Mobile number (required)" type="tel" inputMode="numeric" autoComplete="tel" maxLength={13} value={who.mobile} error={errors.mobile} onChange={(e) => onChange({ ...who, mobile: e.target.value })} />
      </div>
      <div data-part="agreed">
        <label className={form.check}>
          <input type="checkbox" checked={who.agreed} aria-invalid={errors.agreed ? true : undefined} aria-describedby={errors.agreed ? "who-agreed" : undefined} onChange={(e) => onChange({ ...who, agreed: e.target.checked })} />
          <span>I agree to the collection of my name and mobile number to answer this. (required)</span>
        </label>
        {errors.agreed && (
          <p id="who-agreed" className={styles.error} role="alert">
            {errors.agreed}
          </p>
        )}
        <details className={styles.sub}>
          <summary>What we collect</summary>
          <p>Your name, your mobile number and what you write, to confirm your number and answer you. We keep them for 3 years after the inquiry is closed. If you don&apos;t agree, you can still call us.</p>
        </details>
      </div>
    </>
  );
}
