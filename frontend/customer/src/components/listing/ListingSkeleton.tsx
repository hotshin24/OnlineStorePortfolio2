import form from "../ui/Form.module.css";
import sk from "../ui/Skeleton.module.css";
import { CardSkeleton } from "../product/CardSkeleton";
import grid from "./ProductGrid.module.css";
import styles from "./ListingSkeleton.module.css";

// 상품 목록 뼈대 (고객 12, IM-751 A): 경로 표시 → 제목 → 탭·정렬 줄 → 카드 격자 8칸. loading.tsx와 쪽의 Suspense가 같이 쓴다.
export function ListingSkeleton() {
  return (
    <div className={`container ${styles.page}`} aria-busy="true">
      <span className={form.srOnly} role="status">
        Loading products…
      </span>
      <div aria-hidden="true">
        <span className={`${sk.line} ${styles.crumb}`} />
        <span className={`${sk.block} ${styles.title}`} />
        <span className={`${sk.line} ${styles.bar}`} />
        <ul className={grid.grid}>
          {Array.from({ length: 8 }, (_, i) => (
            <li key={i}>
              <CardSkeleton />
            </li>
          ))}
        </ul>
      </div>
    </div>
  );
}
