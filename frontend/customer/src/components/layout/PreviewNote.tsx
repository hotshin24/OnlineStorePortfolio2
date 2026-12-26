import { PREVIEW_ENABLED } from "@/config/preview";
import styles from "./PreviewNote.module.css";

export function PreviewNote() {
  if (!PREVIEW_ENABLED) return null;
  return <aside className={styles.note} aria-label="Preview environment notice">Integrated preview · Test model · Test database</aside>;
}
