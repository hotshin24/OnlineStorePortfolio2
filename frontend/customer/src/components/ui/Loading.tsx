import styles from "./Loading.module.css";

// 공용 불러오는 중 표시 (고객 12, IM-752 A): 쪽마다 따로 쓰던 "Loading…" 글자를 하나로. role="status"라 화면 읽기 프로그램에도 알린다.
export function Loading({ label = "Loading…" }: { label?: string }) {
  return (
    <p className={styles.loading} role="status">
      {label}
    </p>
  );
}
