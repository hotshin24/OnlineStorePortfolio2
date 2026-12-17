import styles from "./ColorSwatch.module.css";

// 색 칩 (새 공용, 관리자 10 컬러·브랜드 대표 색): #HEX 네모 + 글자 대체. 값이 없으면 빗금 칸.
export function ColorSwatch({ hex, label }: { hex: unknown; label?: string }) {
  const ok = typeof hex === "string" && /^#[0-9A-Fa-f]{6}$/.test(hex);
  return <span className={`${styles.swatch} ${ok ? "" : styles.none}`} style={ok ? { background: hex } : undefined} role="img" aria-label={label ?? (ok ? hex : "색 없음")} />;
}
