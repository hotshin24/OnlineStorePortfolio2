"use client";

import { savedErrorText, setWish, wished, type WishFrom } from "@/lib/wishlist";
import type { ReviewError } from "@/lib/reviews";
import { useSession } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import form from "@/components/ui/Form.module.css";
import styles from "./Wishlist.module.css";

// 북마크 단추 (W1, IM-1560 A). 지금 고른 컬러의 찜이다. 채움은 색이 아니라 모양으로도 다르다.
// saved: 찜 목록의 카드처럼 이미 찜한 것이 분명한 자리. 표시를 아직 읽지 못했어도 누르면 지운다
type Props = { id?: string; styleColorId: number; name: string; from: WishFrom; label?: boolean; saved?: boolean; className?: string; onMessage?: (m: string) => void; onChange?: (on: boolean) => void };

export function WishButton({ id, styleColorId, name, from, label = false, saved = false, className = "", onMessage, onChange }: Props) {
  const session = useSession();
  const { openAuth } = useShell();
  const on = wished.use().has(styleColorId) || saved;

  async function toggle() {
    if (session.status === "signedOut") return openAuth("login"); // 로그인한 뒤 다시 누른다 (저절로 찜하지 않음)
    if (session.status !== "signedIn") return;
    onMessage?.("");
    try {
      if (!(await setWish(styleColorId, !on, from))) return;
      onMessage?.(on ? "Removed from your wishlist." : "Saved to your wishlist.");
      onChange?.(!on);
    } catch (e) {
      onMessage?.(savedErrorText(e as ReviewError));
    }
  }

  return (
    <button id={id} type="button" className={`${styles.wish} ${className}`} aria-pressed={on} aria-label={label ? undefined : `Save ${name} to wishlist`} onClick={toggle}>
      <svg viewBox="0 0 24 24" width="23" height="23" aria-hidden="true" fill={on ? "currentColor" : "none"} stroke="currentColor" strokeWidth="1.5">
        <path d="M6 3.75h12v16.5l-6-4.5-6 4.5z" />
      </svg>
      {/* 글이 보이는 자리는 보이는 글이 곧 이름이다: 음성으로 조작하는 고객이 보이는 대로 말해 누른다 */}
      {label && (
        <span>
          {on ? "Saved to wishlist" : "Save to wishlist"}
          <span className={form.srOnly}>, {name}</span>
        </span>
      )}
    </button>
  );
}
