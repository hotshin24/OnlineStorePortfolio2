import { useState } from "react";
import { Link } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { Loading } from "../../components/ui/Loading";
import { label, RELATION_STATUS, RELATION_TYPE } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { dateTime } from "../../lib/format";
import { fetchStyle, fetchStyles, mediaSrc } from "../../lib/products";
import { fetchRelations, movedOrder, useRelationAction, type Relation, type RelationInput, type RelationList } from "../../lib/relations";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Products.module.css";

type Open = { k: "form"; row?: Relation } | { k: "remove"; row: Relation } | null;

/** 상품 상세의 "어울리는 상품" 구역 (22번, 태그 트리 15의 2장). 담당자가 고른 것만 저장한다 */
export function RelationPanel({ styleId, styleNo, canWrite }: { styleId: number; styleNo: string; canWrite: boolean }) {
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const [color, setColor] = useState<number | null>(null);
  const { data, error } = useQuery({ queryKey: ["relations", styleId], queryFn: () => fetchRelations(styleId) });
  const act = useRelationAction(styleId, setNotice);
  const items = data?.items ?? [];
  const shown = color === null ? items : items.filter((r) => r.baseColorId === null || r.baseColorId === color);
  const move = (r: Relation, by: -1 | 1) => { const order = movedOrder(items, shown, r.relationId, by); if (order) act.mutate({ method: "PUT", tail: "/order", body: { items: order }, done: "차례를 바꿨습니다." }); };
  const tool = (r: Relation, key: string, text: string, run: () => void, off = false) =>
    canWrite && r.actions.includes(key) && <button key={text} type="button" className={styles.toolSmall} disabled={act.isPending || off} aria-label={`${r.styleName} ${r.colorName ?? "모든 컬러"} ${text}`} onClick={run}>{text}</button>;
  return (
    <section className={styles.block} aria-labelledby="sec-relations">
      <h2 id="sec-relations">어울리는 상품</h2>
      <p className={form.small}>고른 상품 가운데 지금 살 수 있는 것이 하나라도 있으면 그것만 보입니다. 하나도 없으면 사이트가 비슷한 상품을 골라 보입니다. 품절, 판매 중지, 단종된 상품은 고객에게 보이지 않습니다.</p>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {(act.error || error) && <p className={form.alert} role="alert">{errorText(act.error ?? error)}</p>}
      {!data && !error && <Loading />}
      {data && (
        <>
          <div className={styles.tools}>
            <div className={styles.rowTools} role="group" aria-label="기준 컬러">
              {[{ colorId: null, colorName: "모두" }, ...data.colors].map((c) => <button key={c.colorId ?? 0} type="button" className={`${styles.toolSmall} ${own.pick}`} aria-pressed={color === c.colorId} onClick={() => setColor(c.colorId)}>{c.colorName}</button>)}
            </div>
            {canWrite && <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "form" })}>어울리는 상품 넣기</button>}
          </div>
          <div className={table.wrap} tabIndex={0} role="region" aria-label="어울리는 상품 표">
            <table className={table.table} aria-label="어울리는 상품">
              <thead><tr><th>상품</th><th>관계</th><th>기준 컬러</th><th>고객에게 보일 문구</th><th>보이는 기간</th><th>지금 고객에게</th><th>고른 사람</th>{canWrite && <th>처리</th>}</tr></thead>
              <tbody>
                {shown.length === 0 && <tr><td colSpan={canWrite ? 8 : 7} className={table.empty}>고른 상품이 없습니다.</td></tr>}
                {shown.map((r) => {
                  const n = shown.filter((x) => !x.fromOther).indexOf(r), end = shown.filter((x) => !x.fromOther).length - 1;
                  return (
                    <tr key={`${r.relationId}-${r.fromOther}`}>
                      <td><span className={own.related}>{r.imageUrl && <img src={mediaSrc(r.imageUrl)} alt="" />}<span><Link to={`/products/styles/${r.styleId}`}>{r.styleName}</Link><span className={styles.muted}> {r.styleNo} · {r.colorName ?? "모든 컬러"}</span></span></span></td>
                      <td className={table.nowrap}>{label(RELATION_TYPE, r.type)}{r.fromOther && <div className={styles.muted}>상대 상품에서 고름</div>}</td>
                      <td className={table.nowrap}>{r.baseColorName ?? "모든 컬러"}</td>
                      <td>{r.title ?? "-"}</td>
                      <td>{r.startAt || r.endAt ? `${r.startAt ? dateTime(r.startAt) : "처음부터"} ~ ${r.endAt ? dateTime(r.endAt) : "계속"}` : "언제나"}</td>
                      <td><span className={r.status === "VISIBLE" ? table.badge : table.badgeStrong}>{label(RELATION_STATUS, r.status)}</span></td>
                      <td>{r.pickedByName ?? "-"}</td>
                      {canWrite && (
                        <td><div className={styles.rowTools}>
                          {tool(r, "MOVE", "위로", () => move(r, -1), n <= 0)}{tool(r, "MOVE", "아래로", () => move(r, 1), n === end)}
                          {tool(r, "EDIT", "고치기", () => setOpen({ k: "form", row: r }))}
                          {tool(r, "HIDE", "숨기기", () => act.mutate({ method: "PUT", tail: `/${r.relationId}/on`, body: { rowVersion: r.rowVersion, on: false }, done: "숨겼습니다." }))}
                          {tool(r, "SHOW", "다시 보이기", () => act.mutate({ method: "PUT", tail: `/${r.relationId}/on`, body: { rowVersion: r.rowVersion, on: true }, done: "다시 보이게 했습니다." }))}
                          {tool(r, "DELETE", "빼기", () => setOpen({ k: "remove", row: r }))}
                        </div></td>
                      )}
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </>
      )}
      {data && open?.k === "form" && <RelationDialog styleId={styleId} styleNo={styleNo} list={data} row={open.row} onClose={() => setOpen(null)} onDone={(t) => { setNotice(t); setOpen(null); }} />}
      {data && open?.k === "remove" && <RemoveDialog styleId={styleId} row={open.row} onClose={() => setOpen(null)} onDone={(t) => { setNotice(t); setOpen(null); }} />}
    </section>
  );
}

type DialogProps = { styleId: number; onClose: () => void; onDone: (text: string) => void };

function RemoveDialog({ styleId, row, onClose, onDone }: DialogProps & { row: Relation }) {
  const m = useRelationAction(styleId, onDone);
  return (
    <FormDialog id="relation-remove" title="어울리는 상품 빼기" okText="빼기" ok busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate({ method: "DELETE", tail: `/${row.relationId}?rowVersion=${row.rowVersion}`, done: "뺐습니다." })}>
      <p>{row.styleName} ({row.styleNo})을 어울리는 상품에서 뺍니다. 잠깐만 감추려면 [숨기기]를 쓰세요.</p>
    </FormDialog>
  );
}

const local = (v: string | null) => (v ? v.slice(0, 16) : "");
type Target = { styleId: number; styleNo: string; styleName: string };

function RelationDialog({ styleId, styleNo, list, row, onClose, onDone }: DialogProps & { styleNo: string; list: RelationList; row?: Relation }) {
  const [base, setBase] = useState(row?.baseColorId == null ? "" : String(row.baseColorId));
  const [type, setType] = useState(row?.type ?? "");
  const [target, setTarget] = useState<Target | null>(row ?? null);
  const [color, setColor] = useState(row?.colorId == null ? "" : String(row.colorId));
  const [title, setTitle] = useState(row?.title ?? "");
  const [startAt, setStartAt] = useState(local(row?.startAt ?? null));
  const [endAt, setEndAt] = useState(local(row?.endAt ?? null));
  const [keyword, setKeyword] = useState("");
  const [searched, setSearched] = useState("");
  // 창을 연 때 본 값으로 고친다. 그사이 바뀌었으면 확인을 받은 뒤에만 덮어쓴다
  const [ver, setVer] = useState(row?.rowVersion ?? 0);
  const now = row && list.items.find((r) => r.relationId === row.relationId && !r.fromOther);
  const gone = !!row && !now, changed = !!now && now.rowVersion !== ver;
  const m = useRelationAction(styleId, onDone);
  const hits = useQuery({ queryKey: ["relationPicker", searched], queryFn: () => fetchStyles(new URLSearchParams({ keyword: searched, size: "10" })), enabled: searched !== "" });
  const picked = useQuery({ queryKey: ["style", String(target?.styleId)], queryFn: () => fetchStyle(String(target!.styleId)), enabled: !!target });
  const colors = (picked.data?.colors ?? []).map((c): [string, string] => [String(c.STYLE_COLOR_ID), String(c.COLOR_DISPLAY_NM)]);
  if (color && !colors.some(([c]) => c === color)) colors.unshift([color, row?.colorName ?? `컬러 ${color}`]);
  const search = () => { if (keyword.trim().length >= 2) setSearched(keyword.trim()); };
  const same = !!target && list.items.some((r) => r !== now && !r.fromOther && r.type === type && r.styleId === target.styleId && String(r.colorId ?? "") === color && String(r.baseColorId ?? "") === base);
  const wrong = same ? "이미 넣은 상품입니다." : startAt && endAt && startAt >= endAt ? "종료는 시작보다 늦어야 합니다." : "";
  const input = (): RelationInput => ({ baseColorId: base ? Number(base) : null, type, styleId: target!.styleId, colorId: color ? Number(color) : null, title: title.trim() || null, startAt: startAt ? `${startAt}:00` : null, endAt: endAt ? `${endAt}:00` : null });
  return (
    <FormDialog id="relation-form" title={row ? "어울리는 상품 고치기" : "어울리는 상품 넣기"} okText={row ? "저장" : "넣기"} wide ok={!!type && !!target && !wrong && !changed && !gone} busy={m.isPending} error={m.error} onClose={onClose}
      onSubmit={() => m.mutate(row ? { method: "PUT", tail: `/${row.relationId}`, body: { ...input(), rowVersion: ver }, done: "고쳤습니다." } : { method: "POST", body: input(), done: "넣었습니다." })}>
      {gone && <p className={form.alert} role="alert">그사이 다른 담당자가 이 상품을 뺐습니다. 창을 닫고 다시 넣어 주세요.</p>}
      {changed && (
        <div className={form.alert} role="alert">
          <p>그사이 다른 담당자가 고쳤습니다. 지금 저장된 값: {label(RELATION_TYPE, now.type)} · {now.styleName} {now.colorName ?? "모든 컬러"} · 문구 {now.title ?? "없음"} · {now.startAt ? dateTime(now.startAt) : "처음부터"} ~ {now.endAt ? dateTime(now.endAt) : "계속"}</p>
          <button type="button" className={styles.toolSmall} onClick={() => setVer(now.rowVersion)}>확인했고, 내가 쓴 값으로 저장하겠습니다</button>
        </div>
      )}
      <SelectField label="기준 컬러" value={base} onChange={setBase} list={list.colors.map((c): [string, string] => [String(c.colorId), c.colorName])} empty="모든 컬러" />
      <SelectField label="관계 (필수)" value={type} onChange={setType} list={RELATION_TYPE} empty="고르세요" />
      <label className={form.field}><span>상품 찾기 (품번이나 이름, 두 글자부터)</span><input className={form.control} value={keyword} autoComplete="off" onChange={(e) => setKeyword(e.target.value)} onKeyDown={(e) => { if (e.key === "Enter") { e.preventDefault(); search(); } }} /></label>
      <div><button type="button" className={styles.toolSmall} disabled={keyword.trim().length < 2 || hits.isFetching} onClick={search}>{hits.isFetching ? "찾는 중…" : "찾기"}</button></div>
      {hits.error && <p className={form.alert} role="alert">{errorText(hits.error)}</p>}
      {hits.data && (hits.data.items.length === 0 ? <p className={styles.muted}>찾은 상품이 없습니다. 담당 브랜드의 상품만 나옵니다.</p> : (
        <ul className={styles.lines} aria-label="찾은 상품">{hits.data.items.map((h) => {
          const self = Number(h.STYLE_ID) === styleId, t = { styleId: Number(h.STYLE_ID), styleNo: String(h.STYLE_NO), styleName: String(h.STYLE_NM) };
          return <li key={t.styleId}><button type="button" className={styles.toolSmall} disabled={self} aria-pressed={target?.styleId === t.styleId} onClick={() => { setTarget(t); setColor(""); }}>{t.styleName} {t.styleNo}{self && " (이 상품)"}</button></li>;
        })}</ul>
      ))}
      <p>고른 상품: <b>{target ? `${target.styleName} ${target.styleNo}` : "아직 없음"}</b></p>
      {target && <SelectField label="보일 컬러" value={color} onChange={setColor} list={colors} empty="모든 컬러" />}
      <label className={form.field}><span>고객에게 보일 문구 (예: 같은 원단의 바지)</span><input className={form.control} value={title} maxLength={50} autoComplete="off" onChange={(e) => setTitle(e.target.value)} /></label>
      <div className={styles.pair}>
        <label className={form.field}><span>시작 (비우면 바로)</span><input type="datetime-local" className={form.control} value={startAt} onChange={(e) => setStartAt(e.target.value)} /></label>
        <label className={form.field}><span>종료 (비우면 계속)</span><input type="datetime-local" className={form.control} value={endAt} onChange={(e) => setEndAt(e.target.value)} /></label>
      </div>
      {wrong && <p className={form.small} role="status">{wrong}</p>}
      <p className={form.small}>기준 상품은 {styleNo}입니다. 셋업 짝은 상대 상품에서도 거꾸로 보입니다.</p>
    </FormDialog>
  );
}
