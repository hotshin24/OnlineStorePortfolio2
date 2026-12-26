import styles from "./PreviewNote.module.css";

export function PreviewNote() {
  if (!import.meta.env.VITE_PREVIEW_NOTE?.trim()) return null;
  return <aside className={styles.note} aria-label="검수 환경 안내">통합 검수판 · 테스트 모델 · 시험용 DB</aside>;
}
