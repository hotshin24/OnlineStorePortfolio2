import styles from "./PreviewNote.module.css";

export function PreviewNote() {
  if (!process.env.NEXT_PUBLIC_PREVIEW_NOTE?.trim()) return null;
  return <aside className={styles.note} aria-label="Preview environment notice">Integrated preview · Test model · Test database</aside>;
}
