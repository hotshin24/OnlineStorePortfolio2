import form from "../ui/Form.module.css";
import sk from "../ui/Skeleton.module.css";
import view from "./ProductView.module.css";
import styles from "./DetailSkeleton.module.css";

// 상품 상세 뼈대 (고객 12, IM-751 A): 경로 표시 → 사진 칸(700:880) + 구매 칸(이름·가격·사이즈·버튼). 배치는 ProductView .top 그대로.
export function DetailSkeleton() {
  return (
    <div className={`container ${styles.page}`} aria-busy="true">
      <span className={form.srOnly} role="status">
        Loading product…
      </span>
      <div aria-hidden="true">
        <span className={`${sk.line} ${styles.crumb}`} />
        <div className={view.top}>
          <span className={`${sk.block} ${styles.image}`} />
          <div className={styles.buy}>
            <span className={`${sk.line} ${sk.short}`} />
            <span className={`${sk.block} ${styles.name}`} />
            <span className={`${sk.line} ${sk.short}`} />
            <span className={`${sk.block} ${styles.sizes}`} />
            <span className={`${sk.block} ${styles.button}`} />
          </div>
        </div>
      </div>
    </div>
  );
}
