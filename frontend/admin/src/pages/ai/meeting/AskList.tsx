import { TEXT } from "../../../config/meetingText";
import { shortDateTime } from "../../../lib/format";
import type { Meeting, WaitingRequest } from "../../../lib/meeting";
import { useStyleCard } from "./styleCard";
import styles from "./AskList.module.css";

/** 어느 요청을 볼지 되묻는 목록 (되물음-1 A). 고르기만 하고 보내지 않는다. 번호를 크게 두어 "두 번째"라고 말할 수 있게 한다 */
export function AskList({ ask, text, picked, hint, near, onPick }: { ask: NonNullable<Meeting["ask"]>; /** 서버의 답: 고른 요청이 그사이 결재됐다는 말도 여기에 있다 */ text?: string; picked: string | null; /** 말로 고르지 못한 까닭 */ hint: string; /** 말한 것에 걸린 줄들 */ near: string[]; onPick: (r: WaitingRequest) => void }) {
  return (
    <fieldset className={styles.ask}>
      <legend><span data-say>{text || TEXT.askTitle(ask.totalCnt)}</span></legend>
      <p className={styles.how}>{TEXT.askHow}{ask.totalCnt > ask.requests.length && ` 앞의 ${ask.requests.length}건만 보입니다.`}</p>
      <ul>{ask.requests.map((r, i) => <Row key={r.requestNo} r={r} n={i + 1} on={picked === r.requestNo} near={near.includes(r.requestNo)} onPick={() => onPick(r)} />)}</ul>
      <p className={styles.hint} role="status">{hint}</p>
    </fieldset>
  );
}

function Row({ r, n, on, near, onPick }: { r: WaitingRequest; n: number; on: boolean; near: boolean; onPick: () => void }) {
  const card = useStyleCard(r.styleNo, undefined), name = r.styleNm ?? card.name;
  return (
    <li><label className={styles.row} data-near={near || undefined}>
      <input type="radio" name="waiting-request" checked={on} onChange={onPick} />
      <b className={styles.no}>{n}</b>
      {card.img ? <img src={card.img} alt="" /> : <span className={styles.none} aria-hidden="true" />}
      <span className={styles.name}><strong>{name ?? r.styleNo}</strong><small>{name && `${r.styleNo} · `}{r.requestNo}{(r.styleCnt ?? 1) > 1 && ` · 상품 ${r.styleCnt}개`}{r.requestedAt && ` · ${shortDateTime(r.requestedAt)} 요청`}</small></span>
      {r.maxDiscountRt !== null && <span className={styles.rate}><strong>{r.maxDiscountRt}%</strong><small>최대 할인율</small></span>}
    </label></li>
  );
}
