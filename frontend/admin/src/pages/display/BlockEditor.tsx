import { useState, type MouseEvent } from "react";
import { useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { CONTENT_BLOCK, label } from "../../config/codes";
import { newBlock, type BlockForm, type TagForm } from "../../lib/contents";
import { lookupStyles, moved, type StyleHit } from "../../lib/display";
import { Photo } from "./ContentPreview";
import { ImageField } from "./ImagePair";
import { StyleSearch, type PickedColor } from "./StyleSearch";
import form from "../../components/ui/Form.module.css";
import sec from "../../components/ui/FormSections.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Display.module.css";

// 매거진의 본문 (22번, IM-1416 A): 글, 사진, 상품 묶음을 차례로 쌓는다. 코디는 사진 덩이 하나만.
const BLOCK_MAX = 60, TAG_MAX = 30;   // 서버의 상한 (18번 콘텐츠 API계약 2장)

export function BlockEditor({ look, blocks, onChange, onBusy }: { look: boolean; blocks: BlockForm[]; onChange: (f: (b: BlockForm[]) => BlockForm[]) => void; onBusy: (n: 1 | -1) => void }) {
  const add = (kind: BlockForm["kind"]) => onChange((all) => [...all, newBlock(kind)]);
  const count = blocks.length;
  return (
    <>
      {count === 0 && <p className={styles.muted}>본문이 비어 있습니다.</p>}
      <ol className={own.blocks}>{blocks.map((b, n) => {
        const name = `덩이 ${n + 1} ${label(CONTENT_BLOCK, b.kind)}`;
        const put = (x: Partial<BlockForm>) => onChange((all) => all.map((o) => (o.key === b.key ? { ...o, ...x } : o)));
        const move = (to: number) => onChange((all) => moved(all, all.findIndex((o) => o.key === b.key), to));
        return (
          <li key={b.key} className={own.tab} aria-label={name}>
            <div className={own.head}>
              <h2>{n + 1}. {label(CONTENT_BLOCK, b.kind)}</h2>
              <div className={own.moves}>
                {!look && <button type="button" className={styles.toolSmall} disabled={n === 0} aria-label={`${name} 위로`} onClick={() => move(n - 1)}>위로</button>}
                {!look && <button type="button" className={styles.toolSmall} disabled={n === count - 1} aria-label={`${name} 아래로`} onClick={() => move(n + 1)}>아래로</button>}
                <button type="button" className={styles.toolSmall} aria-label={`${name} 빼기`} onClick={() => onChange((all) => all.filter((o) => o.key !== b.key))}>빼기</button>
              </div>
            </div>
            {b.kind !== "PHOTO" && <label className={form.field}><span>작은 제목</span><input className={form.control} value={b.heading} maxLength={100} autoComplete="off" onChange={(e) => put({ heading: e.target.value })} /></label>}
            {b.kind === "TEXT" && <label className={`${form.field} ${own.body} ${styles.gapTop}`}><span>글 (쓴 글자 그대로 보임)</span><textarea className={form.control} rows={8} maxLength={5000} value={b.body} onChange={(e) => put({ body: e.target.value })} /></label>}
            {b.kind === "PHOTO" && (
              <>
                {!b.image && <ImageField kind="display-contents" label={`${name} 올리기`} path="" onPath={(image) => put({ image })} onBusy={onBusy} />}
                <div className={sec.row}>
                  <label className={`${form.field} ${sec.wide}`}><span>사진 설명 (보지 못하는 고객에게 읽어 줌)</span><input className={form.control} value={b.alt} maxLength={167} autoComplete="off" onChange={(e) => put({ alt: e.target.value })} /></label>
                  <label className={`${form.field} ${sec.wide}`}><span>사진 아래 글</span><input className={form.control} value={b.caption} maxLength={300} autoComplete="off" onChange={(e) => put({ caption: e.target.value })} /></label>
                </div>
              </>
            )}
            {b.kind !== "TEXT" && <Products name={name} b={b} put={put} />}
          </li>
        );
      })}</ol>
      <div className={styles.tools}>
        {(look ? (count === 0 ? ["PHOTO"] as const : []) : ["TEXT", "PHOTO", "PRODUCTS"] as const).map((k) => <button key={k} type="button" className={styles.toolSmall} disabled={count >= BLOCK_MAX} onClick={() => add(k)}>{label(CONTENT_BLOCK, k)} 더하기</button>)}
      </div>
    </>
  );
}

function Products({ name, b, put }: { name: string; b: BlockForm; put: (x: Partial<BlockForm>) => void }) {
  const photo = b.kind === "PHOTO";
  const [active, setActive] = useState(0);
  const set = (n: number, x: Partial<TagForm>) => put({ products: b.products.map((p, i) => (i === n ? { ...p, ...x } : p)) });
  // 이미 저장한 상품의 고를 사이즈는 품번으로 한 번에 읽는다
  const nos = [...new Set(b.products.map((p) => p.styleNo))].sort();
  const { data } = useQuery({ queryKey: ["contentSizes", ...nos], queryFn: () => lookupStyles("display-contents", nos), enabled: photo && nos.length > 0, staleTime: 60_000 });
  const sizes = (p: TagForm) => data?.items.find((h) => h.styleId === p.styleId)?.colors.find((c) => c.styleColorId === p.styleColorId)?.sizes ?? [];
  const add = (h: StyleHit, c?: PickedColor) => {
    if (!c) return;
    setActive(b.products.length);
    put({ products: [...b.products, { styleId: h.styleId, styleColorId: c.styleColorId, wornSkuId: "", x: "", y: "", styleNo: h.styleNo, styleName: h.styleName, colorName: c.colorName, visible: true, soldOut: null, salePriceAmt: null, thumbnailUrl: h.thumbnailUrl }] });
  };
  const place = (e: MouseEvent<HTMLButtonElement>) => {
    if (e.detail === 0 || !b.products[active]) return;   // 키보드로 누른 것은 자리가 없다. 숫자 칸으로 쓴다
    const r = e.currentTarget.getBoundingClientRect(), pct = (v: number, all: number) => String(Math.round(Math.min(1, Math.max(0, v / all)) * 10000) / 100);
    set(active, { x: pct(e.clientX - r.left, r.width), y: pct(e.clientY - r.top, r.height) });
  };
  const now = b.products[active];
  return (
    <div className={styles.gapTop}>
      {photo && b.image && (
        <>
          <div className={own.place}>
            <Photo b={b} active={active} />
            <button type="button" aria-label={now ? `${name}: 눌러서 ${active + 1}번 상품의 자리를 정함` : `${name}: 먼저 상품을 넣으세요`} onClick={place} />
          </div>
          <p className={form.small}>{now ? `사진을 누르면 ${active + 1}번(${now.styleName} ${now.colorName})의 점을 놓습니다. 숫자로도 고칠 수 있습니다.` : "상품을 넣은 뒤 사진을 눌러 자리를 정합니다."}</p>
          <button type="button" className={styles.toolSmall} onClick={() => put({ image: "", products: b.products.map((p) => ({ ...p, x: "", y: "" })) })}>사진 바꾸기 (점의 자리도 지움)</button>
        </>
      )}
      {b.products.length < TAG_MAX ? <div className={styles.gapTop}><StyleSearch kind="display-contents" label={photo ? "사진 속 상품" : "넣을 상품"} taken={(_, c) => b.products.some((p) => p.styleColorId === c?.styleColorId)} onPick={add} /></div> : <p className={form.small}>한 덩이에 {TAG_MAX}개까지 넣을 수 있습니다.</p>}
      {b.products.length > 0 && (
        <div className={`${table.wrap} ${styles.gapTop}`} tabIndex={0} role="region" aria-label={`${name}의 상품`}>
          <table className={table.table}>
            <thead><tr><th>번호</th><th>상품</th>{photo && <><th>모델이 입은 사이즈</th><th>왼쪽 %</th><th>위 %</th><th>자리</th></>}<th>옮기기</th></tr></thead>
            <tbody>{b.products.map((p, n) => {
              const who = `${p.styleNo} ${p.colorName}`, list = sizes(p).map((s): [string, string] => [String(s.skuId), s.sizeName]);
              if (p.wornSkuId && !list.some(([c]) => c === p.wornSkuId)) list.unshift([p.wornSkuId, p.wornSizeName ?? "지금 값"]);
              const go = (to: number) => { put({ products: moved(b.products, n, to) }); setActive(to); };
              return (
                <tr key={`${p.styleId}:${p.styleColorId}`}>
                  <td>{n + 1}</td>
                  <td>{p.styleName}<div className={styles.muted}>{p.styleNo} · {p.colorName}</div>{(!p.visible || p.soldOut) && <span className={table.badge}>{p.visible ? "품절" : "고객에게 안 보임"}</span>}</td>
                  {photo && (
                    <>
                      <td><SelectField label={`${who} 착용 사이즈`} value={p.wornSkuId} onChange={(v) => set(n, { wornSkuId: v, wornSizeName: list.find(([c]) => c === v)?.[1] ?? null })} list={list} empty="적지 않음" /></td>
                      <td><input className={`${form.control} ${own.short}`} aria-label={`${who} 왼쪽 %`} value={p.x} inputMode="decimal" maxLength={6} onChange={(e) => set(n, { x: e.target.value })} /></td>
                      <td><input className={`${form.control} ${own.short}`} aria-label={`${who} 위 %`} value={p.y} inputMode="decimal" maxLength={6} onChange={(e) => set(n, { y: e.target.value })} /></td>
                      <td><button type="button" className={styles.toolSmall} aria-pressed={n === active} aria-label={`${who} ${n === active ? "찍는 중" : "찍기"}`} onClick={() => setActive(n)}>{n === active ? "찍는 중" : "찍기"}</button></td>
                    </>
                  )}
                  <td><div className={own.moves}>
                    <button type="button" className={styles.toolSmall} disabled={n === 0} aria-label={`${who} 위로`} onClick={() => go(n - 1)}>위로</button>
                    <button type="button" className={styles.toolSmall} disabled={n === b.products.length - 1} aria-label={`${who} 아래로`} onClick={() => go(n + 1)}>아래로</button>
                    <button type="button" className={styles.toolSmall} aria-label={`${who} 빼기`} onClick={() => { put({ products: b.products.filter((_, i) => i !== n) }); setActive(0); }}>빼기</button>
                  </div></td>
                </tr>
              );
            })}</tbody>
          </table>
        </div>
      )}
    </div>
  );
}
