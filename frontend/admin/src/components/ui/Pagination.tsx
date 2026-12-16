import styles from "./Pagination.module.css";

// 쪽 번호 (새 공용, 관리자 02): 이전·번호(앞뒤 2개씩)·다음, 쪽 크기 고르기.
export function Pagination({ page, size, total, sizes = [50, 100], onPage, onSize }: {
  page: number;
  size: number;
  total: number;
  sizes?: number[];
  onPage: (p: number) => void;
  onSize: (s: number) => void;
}) {
  const last = Math.max(1, Math.ceil(total / size));
  const from = Math.max(1, page - 2);
  const to = Math.min(last, page + 2);
  const nums: number[] = [];
  for (let i = from; i <= to; i++) nums.push(i);
  return (
    <nav className={styles.nav} aria-label="쪽 번호">
      <button type="button" className={styles.step} disabled={page <= 1} onClick={() => onPage(page - 1)}>
        이전
      </button>
      {from > 1 && <span className={styles.gap}>…</span>}
      {nums.map((n) => (
        <button key={n} type="button" className={styles.num} aria-current={n === page ? "page" : undefined} onClick={() => onPage(n)}>
          {n}
        </button>
      ))}
      {to < last && <span className={styles.gap}>…</span>}
      <button type="button" className={styles.step} disabled={page >= last} onClick={() => onPage(page + 1)}>
        다음
      </button>
      <label className={styles.size}>
        <span>쪽 크기</span>
        <select className={styles.sizeSelect} value={size} onChange={(e) => onSize(Number(e.target.value))}>
          {sizes.map((s) => (
            <option key={s} value={s}>
              {s}건
            </option>
          ))}
        </select>
      </label>
    </nav>
  );
}
