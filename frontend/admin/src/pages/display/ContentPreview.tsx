import { useState } from "react";
import { spot, type BlockForm, type TagForm } from "../../lib/contents";
import { won } from "../../lib/format";
import { mediaSrc } from "../../lib/products";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import own from "./Display.module.css";

/**
 * 관리자 화면 안의 미리 보기 (IM-1417 A: 승인 전 내용을 여는 고객 사이트 주소를 만들지 않는다).
 * 사진을 자르지 않아 점이 폭과 상관없이 같은 곳을 가리키고, 점과 함께 상품 목록을 언제나 보인다.
 */
export function ContentPreview({ title, summary, sponsorText, blocks }: { title: string; summary: string; sponsorText: string; blocks: BlockForm[] }) {
  const [wide, setWide] = useState(false);
  return (
    <div>
      <div role="group" aria-label="미리 볼 폭" className={own.moves}>
        {([["휴대폰", false], ["PC", true]] as const).map(([n, w]) => <button key={n} type="button" className={styles.toolSmall} aria-pressed={wide === w} onClick={() => setWide(w)}>{n}</button>)}
      </div>
      <p className={form.small}>고객 화면과 글꼴이나 줄 바꿈이 조금 다를 수 있습니다.</p>
      <div className={own.scroll} role="region" aria-label="미리 보기" tabIndex={0}>
        <article className={wide ? own.framePc : own.frame}>
          <p className={own.previewTitle}>{title || "제목 없음"}</p>
          {sponsorText && <p className={own.text}>{sponsorText}</p>}
          {summary && <p className={own.text}>{summary}</p>}
          {blocks.length === 0 && <p className={styles.muted}>본문이 비어 있습니다.</p>}
          {blocks.map((b) => <BlockView key={b.key} b={b} />)}
        </article>
      </div>
    </div>
  );
}

function BlockView({ b }: { b: BlockForm }) {
  return (
    <div className={own.block}>
      {b.kind !== "PHOTO" && b.heading && <p className={own.previewHeading}>{b.heading}</p>}
      {b.kind === "TEXT" && <p className={own.text}>{b.body}</p>}
      {b.kind === "PHOTO" && (b.image ? <Photo b={b} /> : <p className={styles.muted}>사진이 없습니다.</p>)}
      {b.kind === "PHOTO" && b.caption && <p className={form.small}>{b.caption}</p>}
      {b.kind !== "TEXT" && b.products.length > 0 && (
        <ol className={own.cards}>{b.products.map((p, n) => (
          <li key={`${p.styleId}:${p.styleColorId}`}>
            {p.thumbnailUrl && <img className={own.thumb} src={mediaSrc(p.thumbnailUrl)} alt="" />}
            <span>{b.kind === "PHOTO" && spot(p) ? `${n + 1}. ` : ""}{p.styleName}<span className={styles.muted}> {p.colorName}{b.kind === "PHOTO" && p.wornSizeName ? ` · 모델 착용 ${p.wornSizeName}` : ""}</span><br />
              {!p.visible ? "판매하지 않아 고객에게 보이지 않음" : p.soldOut ? "Sold out" : p.salePriceAmt == null ? "" : won(p.salePriceAmt)}</span>
          </li>
        ))}</ol>
      )}
    </div>
  );
}

/** 사진과 점. 점의 번호는 아래 상품 목록의 번호와 같다 */
export function Photo({ b, active }: { b: { image: string; alt: string; products: TagForm[] }; active?: number }) {
  return (
    <span className={own.photo}>
      <img src={mediaSrc(b.image)} alt={b.alt || "설명을 쓰지 않은 사진"} />
      {b.products.map((p, n) => { const at = spot(p); return at && <span key={`${p.styleId}:${p.styleColorId}`} className={n === active ? own.dotOn : own.dot} style={at} aria-hidden="true">{n + 1}</span>; })}
    </span>
  );
}
