import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { DISPLAY_SORT, SALES_CHANNEL } from "../../config/codes";
import { findStyles, lookupStyles, moved, type ItemForm, type SectionForm, type StyleHit } from "../../lib/display";
import { errorText } from "../../lib/errors";
import { num } from "../../lib/format";
import { ImagePair } from "./ImagePair";
import form from "../../components/ui/Form.module.css";
import sec from "../../components/ui/FormSections.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Display.module.css";

// 기획전 폼의 탭 하나 (22번, 태그 트리 10 2-3). 순서는 끌지 않고 단추와 번호 칸으로 바꾼다.
const ITEM_MAX = 300;   // 서버 상한
const idOf = (i: { styleId: number; styleColorId: number | null }) => `${i.styleId}:${i.styleColorId ?? ""}`;
export function Channels({ name, value, onChange }: { name: string; value: string[]; onChange: (v: string[]) => void }) {
  return (
    <div role="group" aria-label={name} className={sec.radios}>
      {SALES_CHANNEL.map(([c, n]) => <label key={c} className={form.check}><input type="checkbox" checked={value.includes(c)} onChange={(e) => onChange(e.target.checked ? [...value, c] : value.filter((x) => x !== c))} />{n}</label>)}
    </div>
  );
}

export function SectionEditor({ s, no, count, onChange, onMove, onRemove, onBusy }: { s: SectionForm; no: number; count: number; onChange: (v: Partial<SectionForm>) => void; onMove: (to: number) => void; onRemove: () => void; onBusy: (n: 1 | -1) => void }) {
  const tab = `탭 ${no}`;
  const item = (n: number, x: Partial<ItemForm>) => onChange({ items: s.items.map((i, k) => (k === n ? { ...i, ...x } : i)) });
  return (
    <section className={own.tab} aria-label={tab}>
      <div className={own.head}>
        <h3>{tab}</h3>
        <div className={own.moves}>
          <button type="button" className={styles.toolSmall} disabled={no === 1} aria-label={`${tab} 위로`} onClick={() => onMove(no - 2)}>위로</button>
          <button type="button" className={styles.toolSmall} disabled={no === count} aria-label={`${tab} 아래로`} onClick={() => onMove(no)}>아래로</button>
          <button type="button" className={styles.toolSmall} aria-label={`${tab} 지우기`} onClick={onRemove}>지우기</button>
        </div>
      </div>
      <div className={sec.row}>
        <label className={`${form.field} ${sec.wide}`}><span>탭 이름 (필수)</span><input className={form.control} value={s.name} maxLength={34} autoComplete="off" onChange={(e) => onChange({ name: e.target.value })} /></label>
        <SelectField label="처음 정렬" value={s.defaultSort} onChange={(v) => onChange({ defaultSort: v })} list={DISPLAY_SORT} />
        <label className={form.check}><input type="checkbox" checked={s.use} onChange={(e) => onChange({ use: e.target.checked })} />이 탭을 보임</label>
      </div>
      <div className={styles.gapTop}><MemoField label="탭 설명" value={s.description} onChange={(v) => onChange({ description: v })} maxLength={167} /></div>
      <div className={sec.row}>
        <label className={form.field}><span>탭 시작 (비우면 기획전과 같음)</span><input type="datetime-local" className={form.control} value={s.startAt} onChange={(e) => onChange({ startAt: e.target.value })} /></label>
        <label className={form.field}><span>탭 종료</span><input type="datetime-local" className={form.control} value={s.endAt} onChange={(e) => onChange({ endAt: e.target.value })} /></label>
        <Channels name={`${tab} 채널`} value={s.channels} onChange={(channels) => onChange({ channels })} />
      </div>
      <details className={styles.gapTop} open={s.pcImage || s.mobileImage ? true : undefined}>
        <summary>탭 이미지</summary>
        <ImagePair name={tab} value={s} onChange={onChange} onBusy={onBusy} />
        {s.pcImage && <label className={form.field}><span>이미지 설명 (필수, 보지 못하는 고객에게 읽어 줌)</span><input className={form.control} value={s.alt} maxLength={167} autoComplete="off" onChange={(e) => onChange({ alt: e.target.value })} /></label>}
      </details>
      <AddItems tab={tab} items={s.items} onAdd={(add) => onChange({ items: [...s.items, ...add] })} />
      {s.items.length === 0 ? <p className={styles.muted}>상품이 없습니다.</p> : (
        <div className={`${table.wrap} ${styles.gapTop}`} tabIndex={0} role="region" aria-label={`${tab}의 상품`}>
          <table className={table.table}>
            <thead><tr><th>순서</th><th>상품</th><th>고정 순서</th><th>고정 기간</th><th>그만 보일 때</th><th>메모</th><th>옮기기</th></tr></thead>
            <tbody>{s.items.map((i, n) => {
              const name = `${i.styleNo}${i.colorName ? ` ${i.colorName}` : ""}`;
              const go = (to: number) => onChange({ items: moved(s.items, n, to) });
              return (
                <tr key={idOf(i)}>
                  <td><OrderInput name={name} value={n + 1} max={s.items.length} onGo={(v) => go(v - 1)} /></td>
                  <td>{i.styleName}<div className={styles.muted}>{i.styleNo} · {i.colorName ?? "모든 컬러"}</div></td>
                  <td><input className={`${form.control} ${own.short}`} aria-label={`${name} 고정 순서`} value={i.pin} inputMode="numeric" maxLength={3} onChange={(e) => item(n, { pin: e.target.value })} /></td>
                  <td>{i.pin.trim() === "" ? <span className={styles.muted}>고정 순서를 정하면</span> : <><input type="datetime-local" className={form.control} aria-label={`${name} 고정 시작`} value={i.pinStartAt} onChange={(e) => item(n, { pinStartAt: e.target.value })} /><input type="datetime-local" className={form.control} aria-label={`${name} 고정 종료`} value={i.pinEndAt} onChange={(e) => item(n, { pinEndAt: e.target.value })} /></>}</td>
                  <td><input type="datetime-local" className={form.control} aria-label={`${name} 그만 보일 때`} value={i.endAt} onChange={(e) => item(n, { endAt: e.target.value })} /></td>
                  <td><input className={form.control} aria-label={`${name} 메모`} value={i.note} maxLength={167} autoComplete="off" onChange={(e) => item(n, { note: e.target.value })} /></td>
                  <td><div className={own.moves}>
                    <button type="button" className={styles.toolSmall} disabled={n === 0} aria-label={`${name} 위로`} onClick={() => go(n - 1)}>위로</button>
                    <button type="button" className={styles.toolSmall} disabled={n === s.items.length - 1} aria-label={`${name} 아래로`} onClick={() => go(n + 1)}>아래로</button>
                    <button type="button" className={styles.toolSmall} aria-label={`${name} 빼기`} onClick={() => onChange({ items: s.items.filter((_, k) => k !== n) })}>빼기</button>
                  </div></td>
                </tr>
              );
            })}</tbody>
          </table>
        </div>
      )}
    </section>
  );
}

/** 번호를 쓰고 칸을 떠나거나 Enter를 누르면 그 자리로 옮긴다 */
function OrderInput({ name, value, max, onGo }: { name: string; value: number; max: number; onGo: (v: number) => void }) {
  const [draft, setDraft] = useState<string | null>(null);
  const done = () => {
    const v = Number(draft);
    if (draft !== null && Number.isInteger(v) && v >= 1 && v !== value) onGo(Math.min(v, max));
    setDraft(null);
  };
  return <input className={`${form.control} ${own.short}`} aria-label={`${name} 순서`} value={draft ?? String(value)} inputMode="numeric" maxLength={3} onChange={(e) => setDraft(e.target.value)} onBlur={done} onKeyDown={(e) => { if (e.key === "Enter") { e.preventDefault(); done(); } }} />;
}

function AddItems({ tab, items, onAdd }: { tab: string; items: ItemForm[]; onAdd: (v: ItemForm[]) => void }) {
  const [keyword, setKeyword] = useState("");
  const [many, setMany] = useState("");
  const [note, setNote] = useState("");
  const have = new Set(items.map(idOf));
  const make = (h: StyleHit, c?: { styleColorId: number; colorName: string }): ItemForm => ({ styleId: h.styleId, styleColorId: c?.styleColorId ?? null, styleNo: h.styleNo, styleName: h.styleName, colorName: c?.colorName ?? null, pin: "", pinStartAt: "", pinEndAt: "", endAt: "", note: "" });
  const add = (list: ItemForm[], missing: string[] = []) => {
    const fresh = list.filter((i) => !have.has(idOf(i)));
    const over = items.length + fresh.length > ITEM_MAX;
    if (!over && fresh.length > 0) onAdd(fresh);
    setNote([
      over ? `한 탭에는 ${ITEM_MAX}개까지 넣을 수 있어 넣지 않았습니다.` : `${num(fresh.length)}개를 넣었습니다.`,
      list.length > fresh.length ? `이미 있는 ${num(list.length - fresh.length)}개는 뺐습니다.` : "", missing.length > 0 ? `찾지 못한 품번: ${missing.join(", ")}` : "",
    ].filter(Boolean).join(" "));
    return !over;
  };
  const find = useMutation({ mutationFn: (k: string) => findStyles(k) });
  const lookup = useMutation({ mutationFn: (nos: string[]) => lookupStyles(nos), onSuccess: (r) => { if (add(r.items.map((h) => make(h)), r.missing)) setMany(r.missing.join("\n")); } });
  const nos = [...new Set(many.split(/[\s,]+/).map((x) => x.trim().toUpperCase()).filter(Boolean))];
  const search = () => { if (keyword.trim().length >= 2 && !find.isPending) find.mutate(keyword.trim()); };
  return (
    <div className={styles.gapTop}>
      <div className={sec.row}>
        <label className={`${form.field} ${sec.wide}`}><span>{tab}에 넣을 상품 (품번이나 이름, 두 글자부터)</span><input className={form.control} value={keyword} autoComplete="off" onChange={(e) => setKeyword(e.target.value)} onKeyDown={(e) => { if (e.key === "Enter") { e.preventDefault(); search(); } }} /></label>
        <button type="button" className={styles.toolSmall} disabled={keyword.trim().length < 2 || find.isPending} onClick={search}>{find.isPending ? "찾는 중…" : "상품 찾기"}</button>
      </div>
      {find.error && <p className={form.alert} role="alert">{errorText(find.error)}</p>}
      {find.data && (find.data.length === 0 ? <p className={styles.muted}>찾은 상품이 없습니다.</p> : (
        <ul className={own.hits} aria-label="찾은 상품">{find.data.map((h) => (
          <li key={h.styleId}>
            <span>{h.styleName} <span className={styles.muted}>{h.styleNo}</span></span>
            <span className={own.colors}>
              {[undefined, ...h.colors].map((c) => {
                const x = make(h, c), text = c?.colorName ?? "모든 컬러";
                return <button key={text + (c?.styleColorId ?? "")} type="button" className={styles.toolSmall} disabled={have.has(idOf(x))} aria-label={`${h.styleNo} ${text} 넣기`} onClick={() => add([x])}>{text}</button>;
              })}
            </span>
          </li>
        ))}</ul>
      ))}
      <details className={styles.gapTop}>
        <summary>품번 여러 개를 한 번에 넣기</summary>
        <label className={form.field}><span>{tab}에 넣을 품번 (한 줄에 하나, 모든 컬러로 들어감)</span><textarea className={form.control} rows={5} value={many} onChange={(e) => setMany(e.target.value)} /></label>
        {nos.length > ITEM_MAX && <p className={form.alert}>한 번에 {ITEM_MAX}개까지 넣을 수 있습니다. 지금 {num(nos.length)}개입니다.</p>}
        {lookup.error && <p className={form.alert} role="alert">{errorText(lookup.error)}</p>}
        <button type="button" className={styles.toolSmall} disabled={nos.length === 0 || nos.length > ITEM_MAX || lookup.isPending} onClick={() => lookup.mutate(nos)}>{lookup.isPending ? "찾는 중…" : "모두 넣기"}</button>
      </details>
      <p className={form.small} role="status">{note}</p>
    </div>
  );
}
