import sk from "../ui/Skeleton.module.css";
import styles from "./CardSkeleton.module.css";

// 상품 카드 뼈대 (고객 12, IM-751 A): 정사각형 사진 + 이름·가격 두 줄. 목록 격자와 메인 줄 뼈대가 같이 쓴다.
export function CardSkeleton() {
  return (
    <div className={styles.card}>
      <span className={`${sk.block} ${styles.image}`} />
      <span className={`${sk.line} ${sk.half}`} />
      <span className={`${sk.line} ${sk.short}`} />
    </div>
  );
}
