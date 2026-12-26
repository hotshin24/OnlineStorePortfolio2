import { useId, type ReactNode } from "react";
import { Link } from "react-router";
import { Loading } from "./Loading";
import page from "./Page.module.css";
import styles from "./Panel.module.css";

export type PanelQuery = { data?: unknown; error: unknown; refetch: () => unknown; dataUpdatedAt?: number };

/** 읽은 시각 "14:20:31" (이 화면이 받은 때) */
const at = (ms: number) => new Date(ms).toTimeString().slice(0, 8);
/** 다시 읽기에 실패해 앞서 읽은 값을 보이고 있을 때. 값은 지우지 않고 언제 것인지 적는다 */
export const StaleNote = ({ q }: { q: PanelQuery }) => (q.error && q.data !== undefined ? <p className={styles.stale} role="status">새로 읽지 못했습니다. {q.dataUpdatedAt ? `${at(q.dataUpdatedAt)}에 조회한 값입니다.` : "앞서 조회한 값입니다."}</p> : null);

/** 대시보드의 흰 카드 (새 공용, AI Control Center). q를 주면 읽는 중과 실패를 카드 안에서 보인다: 한 칸의 실패가 다른 칸을 가리지 않는다 */
export function Panel({ title, sub, to, link, q, className, children }: { title: string; sub?: ReactNode; to?: string; link?: string; q?: PanelQuery; className?: string; children: ReactNode }) {
  const id = useId();
  return (
    <section className={`${styles.card} ${className ?? ""}`} aria-labelledby={id}>
      <header><h2 id={id}>{title}</h2>{sub && <small>{sub}</small>}{to && <Link to={to}>{link} ›</Link>}</header>
      {q && q.data === undefined ? (q.error ? <PanelFailed retry={q.refetch} /> : <Loading />) : <>{q && <StaleNote q={q} />}{children}</>}
    </section>
  );
}
export const PanelFailed = ({ retry }: { retry: () => unknown }) => <div className={styles.empty} role="alert"><p>데이터를 불러오지 못했습니다. 0건을 뜻하지 않습니다.</p><button type="button" className={page.toolSmall} onClick={() => void retry()}>다시 시도</button></div>;
/** 기록이 없을 때. 예시 값을 그리지 않는다 */
export const PanelEmpty = ({ children, action }: { children: ReactNode; action?: ReactNode }) => <div className={styles.empty}><p>{children}</p>{action}</div>;
export const PanelNote = ({ children }: { children: ReactNode }) => <p className={styles.note}>{children}</p>;
