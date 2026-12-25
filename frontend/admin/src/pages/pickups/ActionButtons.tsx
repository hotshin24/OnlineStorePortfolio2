import type { Actions } from "../../lib/pickups";
import styles from "../../components/ui/Page.module.css";
import own from "./Pickups.module.css";

type Act = [name: string, text: string, run: () => void];

/** 서버가 준 처리만 단추로, 막힌 것은 꺼진 단추와 까닭 줄로. 한 처리에 단추가 둘이면(승인, 거절) 까닭은 한 줄로 모은다 */
export function ActionButtons({ id, actions, list, busy }: { id: string; actions: Actions | undefined; list: Act[]; busy?: boolean }) {
  const known = list.filter(([n]) => actions?.[n] !== undefined);
  if (known.length === 0) return null;
  const blocked = [...new Set(known.map(([n]) => n))].filter((n) => actions![n] !== null);
  return (
    <div className={own.acts}>
      <div className={styles.rowTools}>
        {known.map(([n, text, run]) => (
          <button key={text} type="button" className={styles.toolSmall} disabled={actions![n] !== null || busy} aria-describedby={actions![n] !== null ? `${id}-${n}` : undefined} onClick={run}>
            {text}
          </button>
        ))}
      </div>
      {blocked.length > 0 && (
        <ul className={own.why}>
          {blocked.map((n) => <li key={n} id={`${id}-${n}`}>{known.filter(([k]) => k === n).map(([, text]) => text).join(", ")}: {actions![n]}</li>)}
        </ul>
      )}
    </div>
  );
}
