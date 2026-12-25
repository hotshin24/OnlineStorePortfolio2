import { useState } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { BANNER_LAYOUT, DISPLAY_GENDER, DISPLAY_STATUS, HOME_TARGET, label } from "../../config/codes";
import { moved } from "../../lib/display";
import { fetchMenus } from "../../lib/displayMenus";
import { errorText } from "../../lib/errors";
import { findTargets, newItem, sectionName, type HomeItemForm, type HomeSectionForm } from "../../lib/homePages";
import { can, useMe } from "../../lib/session";
import { ImagePair } from "./ImagePair";
import { Channels } from "./SectionEditor";
import { StyleSearch } from "./StyleSearch";
import form from "../../components/ui/Form.module.css";
import sec from "../../components/ui/FormSections.module.css";
import styles from "../../components/ui/Page.module.css";
import own from "./Display.module.css";

const ITEM_MAX = 40;   // 서버의 상한
type Moves = { name: string; first: boolean; last: boolean; onMove: (by: -1 | 1) => void; onRemove: () => void };
function MoveButtons({ name, first, last, onMove, onRemove }: Moves) {
  return (
    <div className={own.moves}>
      <button type="button" className={styles.toolSmall} disabled={first} aria-label={`${name} 위로`} onClick={() => onMove(-1)}>위로</button>
      <button type="button" className={styles.toolSmall} disabled={last} aria-label={`${name} 아래로`} onClick={() => onMove(1)}>아래로</button>
      <button type="button" className={styles.toolSmall} aria-label={`${name} 빼기`} onClick={onRemove}>빼기</button>
    </div>
  );
}
function Period({ value, onChange }: { value: { startAt: string; endAt: string }; onChange: (x: { startAt?: string; endAt?: string }) => void }) {
  return (
    <>
      <label className={form.field}><span>보이기 시작 (비우면 판과 같음)</span><input type="datetime-local" className={form.control} value={value.startAt} onChange={(e) => onChange({ startAt: e.target.value })} /></label>
      <label className={form.field}><span>보이기 끝</span><input type="datetime-local" className={form.control} value={value.endAt} onChange={(e) => onChange({ endAt: e.target.value })} /></label>
    </>
  );
}

/** 메뉴 고르기. 고객 메뉴를 볼 권한이 없으면 고르지 못하고, 이미 고른 것은 그대로 둔다 */
function MenuSelect({ text, value, name, empty, onChange }: { text: string; value: string; name?: string; empty: string; onChange: (id: string, name: string) => void }) {
  const { data: me } = useMe();
  const allowed = can(me, "PRM_DISPLAY_CATEGORY");
  const { data } = useQuery({ queryKey: ["displayMenus"], queryFn: fetchMenus, enabled: allowed });
  const list = (data ?? []).filter((m) => m.used || String(m.menuId) === value).map((m): [string, string] => [String(m.menuId), `${m.path} · ${m.name}${m.used ? "" : " (중지)"}`]);
  if (value && !list.some(([c]) => c === value)) list.unshift([value, name || `메뉴 번호 ${value}`]);
  return <><SelectField label={text} value={value} onChange={(v) => onChange(v, list.find(([c]) => c === v)?.[1] ?? "")} list={list} empty={empty} disabled={!allowed} />{!allowed && <p className={form.small}>고객 메뉴를 볼 권한이 있어야 메뉴를 고릅니다.</p>}</>;
}

/** 구역 하나 (22번, 태그 트리 17의 2장) */
export function HomeSectionEditor({ s, no, count, onChange, onMove, onRemove, onBusy }: { s: HomeSectionForm; no: number; count: number; onChange: (x: Partial<HomeSectionForm>) => void; onMove: (to: number) => void; onRemove: () => void; onBusy: (n: 1 | -1) => void }) {
  const name = sectionName(no, s.type);
  const banner = s.type === "BANNER", list = banner || s.type === "PRODUCT_LIST" || s.type === "EXHIBITION_LIST";
  const items = (fn: (o: HomeItemForm[]) => HomeItemForm[]) => onChange({ items: fn(s.items) });
  const full = s.items.length >= ITEM_MAX;
  return (
    <li className={own.tab} aria-label={name}>
      <div className={own.head}><h2>{name}</h2><MoveButtons name={name} first={no === 0} last={no === count - 1} onMove={(by) => onMove(no + by)} onRemove={onRemove} /></div>
      <div className={sec.row}>
        {banner && <SelectField label="배너의 모양" value={s.layout} onChange={(layout) => onChange({ layout })} list={BANNER_LAYOUT} />}
        <label className={`${form.field} ${sec.wide}`}><span>구역 제목 (고객에게 보임, 비우면 없음)</span><input className={form.control} value={s.title} maxLength={50} autoComplete="off" onChange={(e) => onChange({ title: e.target.value })} /></label>
        {s.type !== "TEXT" && <label className={form.field}><span>전체 보기 주소 (/로 시작)</span><input className={form.control} value={s.moreUrl} maxLength={500} autoComplete="off" onChange={(e) => onChange({ moreUrl: e.target.value })} /></label>}
      </div>
      <div className={styles.gapTop}><MemoField label={s.type === "TEXT" ? "글 (필수)" : "구역의 글"} value={s.text} onChange={(text) => onChange({ text })} maxLength={667} /></div>
      {s.type === "AUTO" && (
        <>
          <div className={sec.row}>
            <MenuSelect text="어느 메뉴에서" value={s.menuId} empty="모든 상품" onChange={(menuId) => onChange({ menuId })} />
            <SelectField label="성별" value={s.gender} onChange={(gender) => onChange({ gender })} list={DISPLAY_GENDER} empty="모두" />
            <label className={form.field}><span>몇 개까지 (1~40)</span><input className={`${form.control} ${own.short}`} inputMode="numeric" value={s.limit} maxLength={2} onChange={(e) => onChange({ limit: e.target.value })} /></label>
          </div>
          <p className={form.small}>새로 나온 순서로 저절로 채워집니다. 살 수 없게 된 상품은 저절로 빠집니다.</p>
        </>
      )}
      {list && (
        <>
          <ol className={own.blocks}>{s.items.map((i, k) => (
            <ItemEditor key={i.key} i={i} name={`${name} 칸 ${k + 1}`} type={s.type} first={k === 0} last={k === s.items.length - 1} onBusy={onBusy}
              onChange={(x) => items((o) => o.map((y) => (y.key === i.key ? { ...y, ...x } : y)))} onMove={(by) => items((o) => moved(o, k, k + by))} onRemove={() => items((o) => o.filter((y) => y.key !== i.key))} />
          ))}</ol>
          {s.items.length === 0 && <p className={styles.muted}>칸이 없습니다. 칸이 있어야 고객에게 보입니다.</p>}
          {full && <p className={form.small}>한 구역의 칸은 {ITEM_MAX}개까지입니다.</p>}
          {!full && banner && <button type="button" className={styles.toolSmall} aria-label={`${name}에 배너 칸 더하기`} onClick={() => items((o) => [...o, newItem("PRODUCT")])}>배너 칸 더하기</button>}
          {!full && s.type === "PRODUCT_LIST" && <StyleSearch kind="home-pages" label={`${name}에 넣을 상품`} anyColor taken={(h, c) => s.items.some((i) => i.styleId === h.styleId && i.styleColorId === (c?.styleColorId ?? null))}
            onPick={(h, c) => items((o) => [...o, { ...newItem("PRODUCT"), styleId: h.styleId, styleColorId: c?.styleColorId ?? null, name: [h.styleName, h.styleNo, c?.colorName].filter(Boolean).join(" · ") }])} />}
          {!full && s.type === "EXHIBITION_LIST" && <RefSearch type="EXHIBITION" text={`${name}에 넣을 기획전`} taken={(id) => s.items.some((i) => i.refId === id)} onPick={(refId, n) => items((o) => [...o, { ...newItem("EXHIBITION"), refId, name: n }])} />}
        </>
      )}
      <details>
        <summary>보이는 기간과 채널</summary>
        <div className={`${sec.row} ${styles.gapTop}`}><Period value={s} onChange={onChange} /><Channels name={`${name} 보일 채널`} value={s.channels} onChange={(channels) => onChange({ channels })} /></div>
      </details>
    </li>
  );
}

/** 칸 하나. 배너는 여는 곳을 고르고 사진 두 장이 필요하다. 상품과 기획전은 고른 것 그대로다 */
function ItemEditor({ i, type, onChange, onBusy, ...moves }: { i: HomeItemForm; type: string; onChange: (x: Partial<HomeItemForm>) => void; onBusy: (n: 1 | -1) => void } & Moves) {
  const banner = type === "BANNER", product = type === "PRODUCT_LIST", { name } = moves;
  const [pick, setPick] = useState(false);
  const chosen = i.target === "URL" ? i.url.trim() !== "" : i.target === "PRODUCT" ? i.styleId !== null : i.refId !== null;
  return (
    <li className={own.tab} aria-label={name}>
      <div className={own.head}><h3>{name.slice(name.lastIndexOf("칸"))} <span className={styles.muted}>{i.name || i.url || "여는 곳을 정하지 않음"}</span></h3><MoveButtons {...moves} /></div>
      {banner && (
        <>
          <div className={sec.row}>
            <SelectField label="누르면 여는 곳" value={i.target} onChange={(target) => { setPick(true); onChange({ target, styleId: null, styleColorId: null, refId: null, url: "", name: "" }); }} list={HOME_TARGET} />
            {i.target === "MENU" && <MenuSelect text="여는 메뉴" value={i.refId ? String(i.refId) : ""} name={i.name} empty="고르세요" onChange={(v, n) => onChange({ refId: v ? Number(v) : null, name: n })} />}
            {i.target === "URL" && <label className={`${form.field} ${sec.wide}`}><span>주소 (/ 나 https:// 로 시작)</span><input className={form.control} value={i.url} maxLength={500} autoComplete="off" onChange={(e) => onChange({ url: e.target.value })} /></label>}
            {["PRODUCT", "EXHIBITION", "CONTENT"].includes(i.target) && chosen && !pick && <button type="button" className={styles.toolSmall} aria-label={`${name} 여는 곳 바꾸기`} onClick={() => setPick(true)}>다른 것으로</button>}
          </div>
          {(pick || !chosen) && i.target === "PRODUCT" && <StyleSearch kind="home-pages" label={`${name}이 열 상품`} anyColor taken={(h, c) => i.styleId === h.styleId && i.styleColorId === (c?.styleColorId ?? null)}
            onPick={(h, c) => { setPick(false); onChange({ styleId: h.styleId, styleColorId: c?.styleColorId ?? null, name: [h.styleName, h.styleNo, c?.colorName].filter(Boolean).join(" · ") }); }} />}
          {(pick || !chosen) && (i.target === "EXHIBITION" || i.target === "CONTENT") && <RefSearch key={i.target} type={i.target} text={`${name}이 열 ${label(HOME_TARGET, i.target)}`} taken={(id) => i.refId === id} onPick={(refId, n) => { setPick(false); onChange({ refId, name: n }); }} />}
          <ImagePair kind="home-pages" name={`${name} 사진`} value={i} onChange={onChange} onBusy={onBusy} />
          <label className={form.field}><span>사진 설명 (필수, 보지 못하는 고객에게 읽어 줌)</span><input className={form.control} value={i.alt} maxLength={167} autoComplete="off" onChange={(e) => onChange({ alt: e.target.value })} /></label>
        </>
      )}
      {!product && <label className={form.field}><span>제목 (비우면 {banner ? "여는 곳의 이름" : "기획전의 이름"})</span><input className={form.control} value={i.title} maxLength={100} autoComplete="off" onChange={(e) => onChange({ title: e.target.value })} /></label>}
      {banner && (
        <>
          <div className={styles.gapTop}><MemoField label="글" value={i.text} onChange={(text) => onChange({ text })} maxLength={667} /></div>
          <label className={form.field}><span>단추 글자 (예: Shop now)</span><input className={form.control} value={i.button} maxLength={50} autoComplete="off" onChange={(e) => onChange({ button: e.target.value })} /></label>
        </>
      )}
      <details><summary>이 칸만의 기간</summary><div className={`${sec.row} ${styles.gapTop}`}><Period value={i} onChange={onChange} /></div></details>
    </li>
  );
}

function RefSearch({ type, text, taken, onPick }: { type: "EXHIBITION" | "CONTENT"; text: string; taken: (id: number) => boolean; onPick: (id: number, name: string) => void }) {
  const [keyword, setKeyword] = useState("");
  const find = useMutation({ mutationFn: (k: string) => findTargets(type, k) });
  const search = () => { if (!find.isPending) find.mutate(keyword.trim()); };
  return (
    <>
      <div className={sec.row}>
        <label className={`${form.field} ${sec.wide}`}><span>{text} (이름이나 번호)</span><input className={form.control} value={keyword} autoComplete="off" onChange={(e) => setKeyword(e.target.value)} onKeyDown={(e) => { if (e.key === "Enter") { e.preventDefault(); search(); } }} /></label>
        <button type="button" className={styles.toolSmall} disabled={find.isPending} onClick={search}>{find.isPending ? "찾는 중…" : "찾기"}</button>
      </div>
      {find.error && <p className={form.alert} role="alert">{errorText(find.error)}</p>}
      {find.data && (find.data.length === 0 ? <p className={styles.muted}>찾은 것이 없습니다.</p> : (
        <ul className={styles.lines} aria-label="찾은 것">{find.data.map((t) => {
          const id = (t.exhibitionId ?? t.contentId)!, name = `${t.displayName ?? t.title} · ${t.exhibitionNo ?? t.contentNo}`;
          return <li key={id}><button type="button" className={styles.toolSmall} disabled={taken(id)} onClick={() => onPick(id, name)}>{name} ({label(DISPLAY_STATUS, t.status)})</button></li>;
        })}</ul>
      ))}
    </>
  );
}
