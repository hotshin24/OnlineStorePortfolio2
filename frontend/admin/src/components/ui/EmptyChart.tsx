import styles from "./Chart.module.css";

/** 자료가 없는 그래프도 제목과 까닭을 남긴다. 실제 0 값은 빈 자료와 구분한다. */
export function EmptyChart({ title, message = "자료가 없습니다." }: { title: string; message?: string }) {
  return <figure className={styles.chart}><figcaption className={styles.caption}>{title}</figcaption><p className={styles.value}>{message}</p></figure>;
}
