"use client";

import Link from "next/link";
import { useShell } from "@/components/layout/ShellProvider";
import { PhotoPicker } from "@/components/ui/PhotoPicker";
import form from "@/components/ui/Form.module.css";
import account from "@/components/account/Account.module.css";
import { inquiryErrorText, type InquiryError } from "@/lib/inquiries";
import { PHOTO_ACCEPT, type usePhotos } from "./usePhotos";
import styles from "./Inquiry.module.css";

// 문의 쓰기와 이어 묻기가 함께 쓰는 조각

/** 글 칸: 이름, 오류, 남은 글자 수 */
export function TextArea({ id, label, max, value, onChange, error }: { id: string; label: string; max: number; value: string; onChange: (v: string) => void; error?: string }) {
  return (
    <div>
      <label className={styles.label} htmlFor={id}>
        {label}
      </label>
      <textarea id={id} className={account.textarea} maxLength={max} value={value} onChange={(e) => onChange(e.target.value)} aria-invalid={error ? true : undefined} aria-describedby={error ? `${id}-err` : undefined} />
      {error && (
        <p id={`${id}-err`} className={styles.error} role="alert">
          {error}
        </p>
      )}
      <p className={styles.sub} role={max - value.length <= 50 ? "status" : undefined}>
        {value.length.toLocaleString("en-US")} / {max.toLocaleString("en-US")}
      </p>
    </div>
  );
}

export function Photos({ pics, max }: { pics: ReturnType<typeof usePhotos>; max: number }) {
  return (
    <PhotoPicker
      legend={`Photos (optional, up to ${max})`}
      max={max}
      accept={PHOTO_ACCEPT}
      busy={pics.picking}
      error={pics.error}
      photos={pics.photos}
      onAdd={pics.add}
      onRemove={pics.remove}
      hint={<p>Please don&apos;t upload your resident registration number, ID documents or bankbook photos.</p>}
    />
  );
}

/** 보내기 실패. 쓴 글과 사진은 화면에 남아 있다. 링크는 새 창: 쓴 글을 잃지 않게 */
export function SendError({ e }: { e: InquiryError }) {
  const { openAuth } = useShell();
  const link = (href: string, text: string) => (
    <Link href={href} target="_blank">
      {text}
    </Link>
  );
  return (
    <p className={form.alert} role="alert">
      {inquiryErrorText(e)}{" "}
      {e.status === 0 && <>You can send it again. If nothing has changed within 10 minutes, we keep only one. You can also check {link("/account/inquiries", "My Inquiries")}.</>}
      {e.status === 401 && (
        <button type="button" className={form.textLink} onClick={() => openAuth("login")}>
          Sign in
        </button>
      )}
      {(e.code === "INQUIRY_RESTRICTED" || e.code === "MEMBER_WITHDRAWAL_PENDING") && link("/customer-service", "Contact Us")}
    </p>
  );
}
