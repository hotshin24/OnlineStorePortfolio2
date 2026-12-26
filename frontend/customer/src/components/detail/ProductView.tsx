"use client";

import Link from "next/link";
import { useEffect, useId, useMemo, useState, type ReactNode } from "react";
import { mediaSrc } from "@/config/site";
import { formatPrice } from "@/lib/format";
import { WITHDRAWAL_LABEL } from "@/lib/detailLabels";
import type {
  DetailColor,
  DetailMedia,
  ProductDetailData,
} from "@/lib/product";
import { addToBag, BAG_MAX_QTY } from "@/components/layout/bag";
import { useShell } from "@/components/layout/ShellProvider";
import { Gallery } from "./Gallery";
import { ProductInfo } from "./ProductInfo";
import { parseStory, ProductStory, storyMediaIds } from "./ProductStory";
import { AGENT, SIZE_ENABLED, useAgents } from "@/lib/ai";
import { setAiFocus, setChosen, useAiFocus } from "@/lib/voiceStore";
import { REVIEWS_ENABLED } from "@/config/reviews";
import { ALERTS_ENABLED, WISHLIST_ENABLED } from "@/config/wishlist";
import { alertable } from "@/lib/productAlerts";
import { AlertButton } from "@/components/alerts/AlertButton";
import { WishButton } from "@/components/wishlist/WishButton";
import { RatingLine } from "@/components/review/ProductReviews";
import form from "@/components/ui/Form.module.css";
import { PartOfSets, SetIncludes } from "./SetLinks";
import styles from "./ProductView.module.css";
import { measurementOf } from "@/lib/measurement";

function materialOf(product: ProductDetailData): string | null {
  const read = (v: unknown): Record<string, unknown> | null => {
    if (typeof v === "string") {
      try {
        return JSON.parse(v);
      } catch {
        return null;
      }
    }
    return v && typeof v === "object" ? (v as Record<string, unknown>) : null;
  };
  const m = read(product.itemNoticeJson)?.["소재"] ?? read(product.itemNotice)?.["소재"];
  return m == null ? null : String(m);
}

// 상품 상세 본문 (고객 04): 사진(IM-411 A) · 구매 칸 · 상세 정보 아코디언(IM-412 A).
// 컬러를 바꾸면 같은 쪽 안에서 사진·가격·사이즈가 바뀌고 주소의 ?color=만 바꾼다 (IM-414 A, 뒤로 가기 기록은 쌓지 않음).

const DAY = new Intl.DateTimeFormat("en-GB", {
  timeZone: "Asia/Seoul",
  day: "numeric",
  month: "short",
});
const DAY_TIME = new Intl.DateTimeFormat("en-GB", {
  timeZone: "Asia/Seoul",
  day: "numeric",
  month: "short",
  hour: "2-digit",
  minute: "2-digit",
  hour12: false,
});

/** 고른 컬러의 사진 + 컬러 공통 사진. 카드용 썸네일·컬러칩은 빼고 착용 → 상세 → 제품 컷 순 (①) */
function galleryFor(
  media: DetailMedia[],
  color: DetailColor | undefined,
  skip: Set<number>,
): DetailMedia[] {
  const rank: Record<string, number> = { WEARING: 0, DETAIL: 1, MAIN: 2 };
  return media
    .filter((m) => m.mediaTypeCd !== "THUMBNAIL" && m.mediaTypeCd !== "SWATCH")
    // 이야기 구간(디테일 포인트·원단)이 쓰는 사진은 갤러리에 두지 않음 (구현 IM-439 B)
    .filter((m) => !skip.has(m.styleMediaId!))
    .filter(
      (m) => m.styleColorId == null || m.styleColorId === color?.styleColorId,
    )
    .sort(
      (a, b) =>
        (a.styleColorId == null ? 1 : 0) - (b.styleColorId == null ? 1 : 0) ||
        (rank[a.mediaTypeCd ?? ""] ?? 3) - (rank[b.mediaTypeCd ?? ""] ?? 3) ||
        (a.sortSn ?? 0) - (b.sortSn ?? 0),
    );
}

export function ProductView({
  product,
  initialColorCd,
  exhibition,
}: {
  product: ProductDetailData;
  initialColorCd: string | null;
  /** 상세에 보이기를 켠 기획전 중 맨 앞 하나 (3차, IM-1564 A) */
  exhibition?: { exhibitionNo: string; name: string };
}) {
  const { setBagOpen, openAi } = useShell();
  const agents = useAgents();
  const colors = useMemo(() => product.colors ?? [], [product.colors]);
  const [colorIdx, setColorIdx] = useState(() =>
    Math.max(
      0,
      colors.findIndex((c) => c.colorCd === initialColorCd),
    ),
  );
  const [skuId, setSkuId] = useState<number | null>(null);
  const [qty, setQty] = useState(1);
  const [message, setMessage] = useState<ReactNode>("");
  // 음성 도우미가 고른 컬러·사이즈 (#9): 고객이 누른 것과 똑같이 고르기만 하고 담지는 않는다. 살 수 없는 사이즈는 고르지 않는다
  const aiFocus = useAiFocus();
  const picked = aiFocus?.styleNo === product.styleNo ? aiFocus : null;
  const [pickSeen, setPickSeen] = useState(0);
  if (picked && picked.seq !== pickSeen) {
    setPickSeen(picked.seq);
    const at = colors.findIndex((c) => (picked.skuId ? c.skus?.some((k) => k.skuId === picked.skuId) : c.colorCd === picked.colorCd));
    if (at >= 0) {
      const buyable = colors[at].skus?.find((k) => k.skuId === picked.skuId && k.purchasable);
      setColorIdx(at);
      setSkuId(buyable?.skuId ?? null);
      setQty(1);
      setMessage("");
    }
  }
  useEffect(() => {
    setChosen(skuId ? { styleNo: product.styleNo!, skuId } : null);
    return () => void setChosen(null);
  }, [skuId, product.styleNo]);
  const sizeGroup = useId();
  const color = colors[colorIdx];
  const skus = color?.skus ?? [];
  const sku = skus.find((k) => k.skuId === skuId);
  const storySkip = useMemo(() => storyMediaIds(parseStory(product.story)), [product.story]);
  const media = useMemo(
    () => galleryFor(product.media ?? [], color, storySkip),
    [product.media, color, storySkip],
  );

  // 1회 한도: 스타일·SKU 중 작은 값, 없으면 장바구니 줄 최대 수량 (IM-415 A, 화면 ⑩)
  const limits = [product.perOrderLimitQty, sku?.perOrderLimitQty].filter(
    (v): v is number => v != null && v > 0,
  );
  const maxQty = Math.min(BAG_MAX_QTY, sku?.remainingQty ?? BAG_MAX_QTY, ...limits);
  if (qty > Math.max(1, maxQty)) setQty(Math.max(1, maxQty));
  const price =
    sku?.salePriceAmt ?? color?.salePriceAmt ?? product.currentSalePriceAmt;
  const discount = color?.discountRt ?? 0;
  const preorder = color?.preorderYn === "Y";
  const withdrawal =
    product.withdrawalRestrictionCd &&
    product.withdrawalRestrictionCd !== "NONE";

  // 알림 (3차, IM-1562 A): 품절 사이즈도 고를 수 있고, 그때 아래 단추가 알림 신청으로 바뀐다. 판매 전 컬러는 사이즈 없이 신청한다
  const canAlert = (k: { soldOut?: boolean; saleState?: string }) => ALERTS_ENABLED && !preorder && alertable(k);
  const launch = ALERTS_ENABLED && color?.saleState === "COMING_SOON";
  const restock = !!sku && canAlert(sku);
  const label = `${product.styleNm}, ${color?.colorDisplayNm}`;
  const closed = product.soldOut && !skus.some(canAlert);

  function chooseColor(i: number) {
    setAiFocus(null);
    setColorIdx(i);
    setSkuId(null);
    setQty(1);
    setMessage("");
    const cd = colors[i]?.colorCd;
    if (cd)
      window.history.replaceState(null, "", `?color=${encodeURIComponent(cd)}`);
  }

  function ready(): boolean {
    if (!sku?.purchasable || sku.skuId == null || maxQty < 1) {
      setMessage("Please select a size");
      document.getElementById(`${sizeGroup}-first`)?.focus();
      return false;
    }
    return true;
  }

  async function add() {
    if (!ready()) return;
    const problem = await addToBag(sku!.skuId!, qty, maxQty);
    setMessage(problem);
    if (problem) return;
    setBagOpen(true);
  }


  return (
    <>
      <div className={styles.top}>
        <Gallery
          key={color?.styleColorId ?? 0}
          media={media}
          name={product.styleNm ?? ""}
          colorName={color?.colorDisplayNm}
        />

        <section className={styles.buy} aria-label="Purchase options">
          <p className={styles.brand}>{product.brandNm}</p>
          <h1 id="product-title" className={styles.name}>
            {product.styleNm}
          </h1>
          {REVIEWS_ENABLED && <RatingLine styleNo={product.styleNo!} />}
          <p className={styles.styleNo}>{product.styleNo}</p>

          {/* 가격 (④): 줄 그은 값은 컬러 비교 기준가(이전 20일 최저가), 할인율은 그 대비 (PC-320 A) */}
          <div className={styles.price}>
            <p>
              {discount > 0 && color?.compareBasePriceAmt != null && (
                <s>
                  <span className={styles.srOnly}>Was </span>
                  {formatPrice(color.compareBasePriceAmt)}
                </s>
              )}
              <strong>{formatPrice(price)}</strong>
              {discount > 0 && <em>-{discount}%</em>}
            </p>
            {discount > 0 && color?.compareBaseFromAt && (
              <small>
                Compared with the lowest price in the 20 days before{" "}
                {DAY.format(new Date(/(?:Z|[+-]\d{2}:?\d{2})$/.test(color.compareBaseFromAt) ? color.compareBaseFromAt : `${color.compareBaseFromAt}+09:00`))}
              </small>
            )}
            {color?.priceApplyEndAt && (
              <small>
                Until {DAY_TIME.format(new Date(/(?:Z|[+-]\d{2}:?\d{2})$/.test(color.priceApplyEndAt) ? color.priceApplyEndAt : `${color.priceApplyEndAt}+09:00`))}
                {color.nextSalePriceAmt != null && (
                  <> · then {formatPrice(color.nextSalePriceAmt)}</>
                )}
              </small>
            )}
          </div>

          {/* 컬러 (⑥, IM-414 A) */}
          <fieldset className={styles.colors}>
            <legend>
              Colour: <span>{color?.colorDisplayNm}</span>
            </legend>
            <ul>
              {colors.map((c, i) => (
                <li key={c.styleColorId}>
                  <button
                    type="button"
                    className={styles.chip}
                    aria-pressed={i === colorIdx}
                    data-ai-focus={(picked?.colorCd && i === colorIdx) || undefined}
                    title={c.colorDisplayNm}
                    onClick={() => chooseColor(i)}
                    style={
                      c.swatchImageUrl
                        ? {
                            backgroundImage: `url(${mediaSrc(c.swatchImageUrl)})`,
                          }
                        : { background: c.swatchHexVal ?? undefined }
                    }
                  >
                    <span className={styles.srOnly}>
                      {c.colorDisplayNm}
                      {c.soldOut ? " (sold out)" : ""}
                    </span>
                  </button>
                </li>
              ))}
            </ul>
          </fieldset>

          {/* 사이즈 (⑦): 숨긴 SKU는 API가 주지 않음, 품절·판매 불가는 누를 수 없음 */}
          <div
            className={styles.sizes}
            role="group"
            aria-labelledby={`${sizeGroup}-label`}
          >
            <div className={styles.sizeHead}>
              <span id={`${sizeGroup}-label`}>Size</span>
              {measurementOf(product, color) != null && (
                <a
                  className={styles.guide}
                  href="#size-fit"
                  onClick={() => {
                    const d = document.getElementById("size-fit");
                    if (d instanceof HTMLDetailsElement) d.open = true;
                  }}
                >
                  Size guide
                </a>
              )}
            </div>
            <ul>
              {skus.map((k, i) => (
                <li key={k.skuId}>
                  <button
                    type="button"
                    id={i === 0 ? `${sizeGroup}-first` : undefined}
                    aria-pressed={k.skuId === skuId}
                    data-ai-focus={(picked?.skuId === k.skuId && k.skuId === skuId) || undefined}
                    disabled={preorder || (!k.purchasable && !canAlert(k))}
                    className={canAlert(k) ? styles.sizeSoldOut : undefined}
                    onClick={() => {
                      setAiFocus(null);
                      setSkuId(k.skuId ?? null);
                      setQty(1);
                      setMessage("");
                    }}
                  >
                    {k.sizeCd}
                    {k.soldOut && (
                      <span className={styles.srOnly}> (sold out)</span>
                    )}
                  </button>
                </li>
              ))}
            </ul>
            {sku?.remainingQty != null && (
              <p className={styles.left}>Only {sku.remainingQty} left</p>
            )}
            {sku && !sku.purchasable && (
              <p className={styles.left}>{restock ? "This size is sold out" : "This size is currently unavailable"}</p>
            )}
            {/* 고른 사이즈의 안내 (PC-148 A, 사이즈안내-1 A): 적힌 그대로. 한글이면 한국어로 읽게 */}
            <div aria-live="polite">
              {sku?.sizeNoticeCn && (
                <p className={styles.note} lang={/[가-힣]/.test(sku.sizeNoticeCn) ? "ko" : undefined}>{sku.sizeNoticeCn}</p>
              )}
            </div>
          </div>

          {preorder && (
            <p className={styles.note}>
              Pre-order item. Pre-orders open in a later release.
            </p>
          )}

          {/* 수량 (⑩) · 버튼 (IM-415 A) */}
          {!launch && !restock && <div className={styles.qty} role="group" aria-label="Quantity">
            <button
              type="button"
              onClick={() => setQty(qty - 1)}
              disabled={qty <= 1}
              aria-label="Decrease quantity"
            >
              −
            </button>
            <output aria-live="polite">{qty}</output>
            <button
              type="button"
              onClick={() => setQty(qty + 1)}
              disabled={qty >= maxQty}
              aria-label="Increase quantity"
            >
              +
            </button>
          </div>}
          {SIZE_ENABLED && (
            <button type="button" className={form.textLink} aria-haspopup="dialog" onClick={(e) => (e.currentTarget.focus(), openAi("size", product.styleNo!, product.styleNm))}>
              Find my size
            </button>
          )}
          {agents.includes(AGENT.style) && (
            <button type="button" className={form.textLink} aria-haspopup="dialog" onClick={(e) => (e.currentTarget.focus(), openAi("style", product.styleNo!, product.styleNm))}>
              Style this item
            </button>
          )}
          {/* 버튼 하나 (시안 chooseBox: 사이즈 전 btnSelectSize 회색 "Select size" → 고르면 btnAddToCart, IM-415 A [변경]) */}
          {launch ? (
            <AlertButton key={`c${color.styleColorId}`} target={{ type: "LAUNCH", styleColorId: color.styleColorId! }} name={label} source="PRODUCT_DETAIL" onMessage={setMessage} />
          ) : restock ? (
            <AlertButton key={`s${sku.skuId}`} target={{ type: "RESTOCK", skuId: sku.skuId! }} name={`${label}, ${sku.sizeCd}`} source="PRODUCT_DETAIL" onMessage={setMessage} />
          ) : <button
            type="button"
            className={sku?.purchasable ? styles.addButton : styles.selectButton}
            onClick={sku?.purchasable ? add : () => ready()}
            disabled={closed || preorder}
          >
            {preorder ? "Pre-orders unavailable" : closed ? "Sold out" : sku?.purchasable ? "Add to Bag" : "Select size"}
          </button>}
          {launch && <p className={styles.note}>Coming soon</p>}
          {WISHLIST_ENABLED && color?.styleColorId != null && (
            <WishButton label styleColorId={color.styleColorId} name={label} from={{ source: "PRODUCT_DETAIL", preferredSkuId: skuId }} onMessage={setMessage} />
          )}
          <p className={styles.message} aria-live="polite">
            {message}
          </p>
          {limits.length > 0 && (
            <p className={styles.note}>Maximum {maxQty} per order</p>
          )}
          {withdrawal && (
            <p className={styles.note}>
              {product.withdrawalRestrictionNoticeCn ??
                WITHDRAWAL_LABEL[product.withdrawalRestrictionCd!] ??
                "Returns may be restricted for this item."}
            </p>
          )}
          {(product.couponExcludedYn === "Y" ||
            product.pointUseExcludedYn === "Y") && (
            <p className={styles.note}>
              {[
                product.couponExcludedYn === "Y" && "Coupons cannot be used",
                product.pointUseExcludedYn === "Y" && "Points cannot be used",
              ]
                .filter(Boolean)
                .join(" · ")}{" "}
              for this item.
            </p>
          )}
          {exhibition && (
            <p className={styles.note}>
              Part of <Link href={`/exhibition/${exhibition.exhibitionNo}`}>{exhibition.name}</Link>
            </p>
          )}
          <SetIncludes components={product.setComponents ?? []} setSkuId={skuId ?? skus[0]?.skuId ?? null} />
          <PartOfSets sets={product.partOfSets ?? []} />
        </section>
      </div>

      <ProductInfo product={product} color={color} />
      {/* 상세 이야기 구간: 아코디언과 You may also like 사이 (구현 IM-440 C) */}
      <ProductStory product={product} color={color} colors={colors} material={materialOf(product)} />
    </>
  );
}
