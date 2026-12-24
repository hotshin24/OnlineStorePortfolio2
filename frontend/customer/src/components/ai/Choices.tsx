import { replacedBy, type ChoiceOption, type ChoiceSet, type Condition } from "@/lib/productSearch";
import styles from "./FindAnswer.module.css";

/** 서버가 준 선택 단추 (새 공용: 상품 찾기, 뒤에 스타일리스트·음성도). 누르는 것이 조건을 바꾸는 동의라, 무엇이 바뀌는지 함께 적는다 */
export function Choices({ set, now, off, onChoose }: { set: ChoiceSet; now: Condition[]; off: boolean; onChoose: (o: ChoiceOption) => void }) {
  return (
    <fieldset className={styles.choices}>
      <legend>{set.question}</legend>
      {set.options.map((o) => {
        const change = replacedBy(o, now);
        return (
          <button key={o.optionNo} type="button" className={styles.choice} disabled={off} onClick={() => onChoose(o)}>
            <span>
              {o.label}
              {change && <small> ({change})</small>}
            </span>
            {o.count !== null && <span className={styles.choiceCount}>{o.count === 1 ? "1 item" : `${o.count.toLocaleString("en-US")} items`}</span>}
          </button>
        );
      })}
    </fieldset>
  );
}
