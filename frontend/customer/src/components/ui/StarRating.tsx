import styles from "./StarRating.module.css";

// 새 공용 (21번, 6번 검토): 별점 보이기. 색만으로 읽히지 않게 빈 별은 테두리, 숫자는 쓰는 쪽이 글로 함께 적는다. 화면 읽기 프로그램에는 숨긴다.
const PATH = "M12 2.6l2.9 5.9 6.5.9-4.7 4.6 1.1 6.5L12 17.4l-5.8 3.1 1.1-6.5L2.6 9.4l6.5-.9z";

/** fill: 0(빈 별)~1(가득). 4.6이면 마지막 별이 0.6 */
export function Star({ fill }: { fill: number }) {
  return (
    <svg viewBox="0 0 24 24" className={styles.star} aria-hidden focusable="false">
      <path d={PATH} className={styles.outline} />
      {fill > 0 && <path d={PATH} className={styles.fill} style={fill < 1 ? { clipPath: `inset(0 ${100 - fill * 100}% 0 0)` } : undefined} />}
    </svg>
  );
}

export function StarRating({ value, size = "small" }: { value: number; size?: "small" | "large" }) {
  return (
    <span className={`${styles.stars} ${size === "large" ? styles.large : ""}`} aria-hidden>
      {[0, 1, 2, 3, 4].map((i) => (
        <Star key={i} fill={Math.min(1, Math.max(0, value - i))} />
      ))}
    </span>
  );
}
