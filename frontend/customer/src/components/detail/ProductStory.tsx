import Image from "next/image";
import Link from "next/link";
import { mediaSrc } from "@/config/site";
import { mediaAlt } from "@/lib/mediaAlt";
import type { DetailColor, DetailMedia, ProductDetailData } from "@/lib/product";
import { productHref } from "@/lib/product";
import styles from "./ProductStory.module.css";

// 상세 이야기 구간 (참고 상세페이지의 KEY POINT ~ 주의사항, 구현 IM-439 B·IM-440 C):
// 아코디언과 You may also like 사이. 원천은 STORY_JSON (상품 PC-357 A) + 상품 값.
// 내용이 비어도 구간을 숨기지 않고, 사진이 아직 없으면 자리 표시를 둔다 (사용자 지시).

export type Story = {
  keyPoints?: { type: string; title: string; text: string }[];
  intro?: { title?: string; body?: string };
  styleInfo?: string[];
  fitGuide?: { options?: { key: string; label: string; note?: string; imageUrl?: string | null }[]; current?: string };
  detailPoints?: { mediaId: number; title?: string; text?: string }[];
  production?: { mediaId?: number | null; title?: string; body?: string };
  notices?: string[];
};

export function parseStory(v: unknown): Story {
  if (v == null) return {};
  if (typeof v === "string") {
    try {
      return JSON.parse(v) as Story;
    } catch {
      return {};
    }
  }
  return typeof v === "object" ? (v as Story) : {};
}

/** 이야기 구간이 쓰는 미디어 ID (갤러리에서 뺀다) */
export function storyMediaIds(story: Story): Set<number> {
  const ids = (story.detailPoints ?? []).map((p) => p.mediaId);
  if (story.production?.mediaId != null) ids.push(story.production.mediaId);
  return new Set(ids);
}

function Placeholder({ label }: { label: string }) {
  return (
    <div className={styles.placeholder} role="img" aria-label={`${label} (image coming soon)`}>
      <span>Image coming soon</span>
    </div>
  );
}

function FitIcon() {
  return (
    <svg viewBox="0 0 48 64" aria-hidden="true" className={styles.icon}>
      <path d="M17 4h14l4 6 8 4v46H5V14l8-4z M17 4l7 9 7-9 M24 13v47 M5 36h8 M35 36h8" fill="none" stroke="currentColor" strokeWidth="1.5" strokeLinejoin="round" />
    </svg>
  );
}

function FabricIcon() {
  return (
    <svg viewBox="0 0 64 64" aria-hidden="true" className={styles.icon}>
      <path d="M8 8h48v48H8z" fill="none" stroke="currentColor" strokeWidth="1.5" />
      <path d="M14 14h36v36H14z" fill="none" stroke="currentColor" strokeWidth="1.2" strokeDasharray="3 3" />
    </svg>
  );
}

export function ProductStory({
  product,
  color,
  colors,
  material,
}: {
  product: ProductDetailData;
  color: DetailColor | undefined;
  colors: DetailColor[];
  material: string | null;
}) {
  const story = parseStory(product.story);
  const media = product.media ?? [];
  const byId = new Map(media.map((m) => [m.styleMediaId, m] as const));
  const used = storyMediaIds(story);
  const options = story.fitGuide?.options ?? [];
  const current = options.find((o) => o.key === story.fitGuide?.current);
  // 모델·상품 사진: 고른 컬러의 착용 → 상세 → 제품 컷 사진 모두, 한 줄에 한 장 (참고 상세페이지처럼 길게, 이야기 구간이 쓰는 사진 제외)
  const rank: Record<string, number> = { WEARING: 0, DETAIL: 1, MAIN: 2 };
  const modelShots: DetailMedia[] = media
    .filter((m) => m.styleColorId === color?.styleColorId && m.mediaTypeCd! in rank && !used.has(m.styleMediaId!))
    .sort((a, b) => rank[a.mediaTypeCd!] - rank[b.mediaTypeCd!] || (a.sortSn ?? 0) - (b.sortSn ?? 0));
  const model = [
    color?.fittingModelHeightCmVal ? `${color.fittingModelHeightCmVal}cm` : null,
    color?.fittingSizeCd ? `Size ${color.fittingSizeCd}` : null,
  ].filter(Boolean);
  const production = story.production?.mediaId != null ? byId.get(story.production.mediaId) : undefined;
  const points = story.detailPoints ?? [];

  return (
    <div className={styles.story}>
      {/* ① KEY POINT */}
      <section className={styles.keyPoint} aria-labelledby="story-key-point">
        <div className={styles.inner}>
          <p className={styles.eyebrow}>At a glance</p>
          <h2 id="story-key-point" className={styles.title}>
            Key Point
          </h2>
          <ul className={styles.points}>
            {(story.keyPoints?.length ? story.keyPoints : [{ type: "FIT", title: "FIT", text: "—" }, { type: "FABRIC", title: "FABRIC", text: "—" }]).map((k) => (
              <li key={k.type}>
                {k.type === "FABRIC" ? <FabricIcon /> : <FitIcon />}
                <strong>{k.title}</strong>
                <p>{k.text}</p>
              </li>
            ))}
          </ul>
        </div>
      </section>

      <div className={styles.inner}>
        {/* ② 상품 이름·스펙·컬러칩 */}
        {/* 구역 이름은 상품명과 따로: 상품명으로 이름 붙인 다른 구역과 겹치지 않게 (웹접근성) */}
        <section className={styles.spec} aria-label="Product summary">
          <h2 id="story-spec" className={styles.name}>
            {product.styleNm}
          </h2>
          <dl>
            <dt>Colour</dt>
            <dd>{colors.map((c) => c.colorDisplayNm).join(", ") || "—"}</dd>
            <dt>Fabric</dt>
            <dd>{material ?? "—"}</dd>
            <dt>Fit</dt>
            <dd>{current?.label ?? "—"}</dd>
          </dl>
          <ul className={styles.swatches} aria-label="Available colours">
            {colors.map((c) => (
              <li
                key={c.styleColorId}
                title={c.colorDisplayNm}
                aria-current={c.styleColorId === color?.styleColorId ? "true" : undefined}
                style={c.swatchImageUrl ? { backgroundImage: `url(${mediaSrc(c.swatchImageUrl)})` } : { background: c.swatchHexVal ?? undefined }}
              >
                <span className={styles.srOnly}>{c.colorDisplayNm}</span>
              </li>
            ))}
          </ul>
        </section>

        {/* ③ 소개 */}
        <section className={styles.intro} aria-labelledby="story-intro">
          <h3 id="story-intro">{story.intro?.title ?? product.styleNm}</h3>
          <p>{story.intro?.body ?? product.summaryDesc ?? ""}</p>
        </section>

        {/* ④ 모델 착용 사진 */}
        <section className={styles.model} aria-label="Model shots">
          {(modelShots.length ? modelShots : [null, null]).map((m, i) => (
            <figure key={m?.styleMediaId ?? `ph${i}`}>
              <div className={styles.frame}>
                {m ? <Image src={mediaSrc(m.mediaUrl)!} alt={mediaAlt(m, product.styleNm ?? "", color?.colorDisplayNm)} fill sizes="(min-width: 1024px) 760px, 100vw" unoptimized /> : <Placeholder label="Model shot" />}
              </div>
              {m?.mediaTypeCd === "WEARING" && model.length > 0 && (
                <figcaption>
                  <b>Model</b> {model.join(" · ")}
                </figcaption>
              )}
            </figure>
          ))}
        </section>

        {/* ⑤ STYLE INFO */}
        <section className={styles.block} aria-labelledby="story-style-info">
          <h2 id="story-style-info" className={styles.subTitle}>
            Style Info
          </h2>
          <dl className={styles.styleInfo}>
            {(product.storyStyles ?? []).map((s) => (
              <div key={s.styleNo}>
                <dt>{s.categoryNm}</dt>
                <dd>
                  {s.styleNo === product.styleNo ? (
                    <span>{s.styleNm}</span>
                  ) : (
                    <Link href={productHref(s.styleNo!, s.colorCd)}>{s.styleNm}</Link>
                  )}{" "}
                  [{s.colorDisplayNm}]
                </dd>
              </div>
            ))}
          </dl>
        </section>

        {/* ⑥ FIT GUIDE */}
        <section className={styles.block} aria-labelledby="story-fit-guide">
          <h2 id="story-fit-guide" className={styles.subTitle}>
            Fit Guide
          </h2>
          <p className={styles.lead}>Choose the fit that suits your body and style.</p>
          <ol className={styles.fits}>
            {options.map((o) => (
              <li key={o.key} aria-current={o.key === current?.key ? "true" : undefined}>
                <div className={styles.frame}>
                  {o.imageUrl ? <Image src={mediaSrc(o.imageUrl)!} alt={`${o.label} fit`} fill sizes="240px" unoptimized /> : <Placeholder label={`${o.label} fit`} />}
                  {o.key === current?.key && <span className={styles.check} aria-hidden="true" />}
                </div>
                <strong>{o.label}</strong>
                <span>{o.note}</span>
              </li>
            ))}
          </ol>
        </section>

        {/* ⑦ DETAIL POINT */}
        <section className={styles.block} aria-labelledby="story-details">
          <h2 id="story-details" className={styles.subTitle}>
            Details
          </h2>
          <div className={styles.detailPoints}>
            {points.map((p, i) => {
              const m = byId.get(p.mediaId);
              return (
                <figure key={p.mediaId}>
                  <div className={styles.frameSquare}>
                    {m ? <Image src={mediaSrc(m.mediaUrl)!} alt={p.title || mediaAlt(m, product.styleNm ?? "", color?.colorDisplayNm)} fill sizes="(min-width: 768px) 250px, 100vw" unoptimized /> : <Placeholder label={p.title ?? "Detail"} />}
                  </div>
                  <figcaption>
                    <b>Point {String(i + 1).padStart(2, "0")}</b>
                    <strong>{p.title}</strong>
                    <span>{p.text}</span>
                  </figcaption>
                </figure>
              );
            })}
          </div>
        </section>

        {/* ⑧ ABOUT PRODUCTION */}
        <section className={styles.block} aria-labelledby="story-production">
          <h2 id="story-production" className={styles.subTitle}>
            About Production
          </h2>
          <div className={styles.production}>
            <div className={styles.frameWide}>
              {production ? <Image src={mediaSrc(production.mediaUrl)!} alt={story.production?.title || mediaAlt(production, product.styleNm ?? "", color?.colorDisplayNm)} fill sizes="(min-width: 1024px) 760px, 100vw" unoptimized /> : <Placeholder label="Fabric close-up" />}
            </div>
            <div className={styles.productionText}>
              <h3>{story.production?.title ?? "—"}</h3>
              <p>{story.production?.body}</p>
            </div>
          </div>
        </section>

        {/* ⑨ 주의사항 */}
        <aside className={styles.notice} aria-labelledby="story-notice">
          <h2 id="story-notice">Notice</h2>
          <ul>
            {(story.notices ?? []).map((n) => (
              <li key={n}>{n}</li>
            ))}
          </ul>
        </aside>
      </div>
    </div>
  );
}
