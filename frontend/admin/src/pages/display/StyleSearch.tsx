import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { findStyles, type StyleHit, type StyleSource } from "../../lib/display";
import { errorText } from "../../lib/errors";
import form from "../../components/ui/Form.module.css";
import sec from "../../components/ui/FormSections.module.css";
import styles from "../../components/ui/Page.module.css";
import own from "./Display.module.css";

export type PickedColor = StyleHit["colors"][number];

/** 품번이나 이름으로 찾아 컬러를 골라 넣는다. 기획전의 탭과 매거진의 덩이가 함께 쓴다 */
export function StyleSearch({ kind, label, anyColor, onlyStyle, taken, onPick }: { kind: StyleSource; label: string; anyColor?: boolean; onlyStyle?: boolean; taken: (h: StyleHit, c?: PickedColor) => boolean; onPick: (h: StyleHit, c?: PickedColor) => void }) {
  const [keyword, setKeyword] = useState("");
  const find = useMutation({ mutationFn: (k: string) => findStyles(kind, k) });
  const search = () => { if (keyword.trim().length >= 2 && !find.isPending) find.mutate(keyword.trim()); };
  return (
    <>
      <div className={sec.row}>
        <label className={`${form.field} ${sec.wide}`}><span>{label} (품번이나 이름, 두 글자부터)</span><input className={form.control} value={keyword} autoComplete="off" onChange={(e) => setKeyword(e.target.value)} onKeyDown={(e) => { if (e.key === "Enter") { e.preventDefault(); search(); } }} /></label>
        <button type="button" className={styles.toolSmall} disabled={keyword.trim().length < 2 || find.isPending} onClick={search}>{find.isPending ? "찾는 중…" : "상품 찾기"}</button>
      </div>
      {find.error && <p className={form.alert} role="alert">{errorText(find.error)}</p>}
      {find.data && (find.data.length === 0 ? <p className={styles.muted}>찾은 상품이 없습니다.</p> : (
        <ul className={own.hits} aria-label="찾은 상품">{find.data.map((h) => (
          <li key={h.styleId}>
            <span>{h.styleName} <span className={styles.muted}>{h.styleNo}</span></span>
            <span className={own.colors}>
              {[...(anyColor ? [undefined] : []), ...(onlyStyle ? [] : h.colors)].map((c) => {
                const text = c?.colorName ?? (onlyStyle ? "고르기" : "모든 컬러");
                return <button key={c?.styleColorId ?? 0} type="button" className={styles.toolSmall} disabled={taken(h, c)} aria-label={`${h.styleNo} ${text} 넣기`} onClick={() => onPick(h, c)}>{text}</button>;
              })}
            </span>
          </li>
        ))}</ul>
      ))}
    </>
  );
}
