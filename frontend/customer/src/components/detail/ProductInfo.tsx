"use client";

import Image from "next/image";
import Link from "next/link";
import { mediaSrc } from "@/config/site";
import { mediaAlt } from "@/lib/mediaAlt";
import { CARE_LABEL, MEASURE_PARTS, NOTICE_GROUP, NOTICE_KEYS } from "@/lib/detailLabels";
import { formatPrice } from "@/lib/format";
import type { DetailColor, ProductDetailData } from "@/lib/product";
import styles from "./ProductInfo.module.css";
import { measurementOf } from "@/lib/measurement";

// 상세 정보 아코디언 (시안 accComponent, 구현 IM-412 A): 네이티브 details/summary, Description만 처음 펼침.
// 값이 없는 칸은 그리지 않는다. 고시는 표시 내용 이력의 진행 중 고시 버전 그대로 (IM-413 A, 화면 ⑭).

type Json = Record<string, unknown>;

function asObject(v: unknown): Json | null {
  if (v == null) return null;
  if (typeof v === "string") {
    try {
      return JSON.parse(v) as Json;
    } catch {
      return null;
    }
  }
  return typeof v === "object" ? (v as Json) : null;
}

function asList(v: unknown): string[] {
  if (Array.isArray(v)) return v.map(String);
  if (typeof v === "string") {
    try {
      const p = JSON.parse(v);
      return Array.isArray(p) ? p.map(String) : [];
    } catch {
      return [];
    }
  }
  return [];
}

export function ProductInfo({ product, color }: { product: ProductDetailData; color: DetailColor | undefined }) {
  const notice = asObject(product.itemNotice);
  const noticeRows = notice
    ? [
        ...NOTICE_KEYS.filter(([k]) => notice[k] != null).map(([k, label]) => [label, String(notice[k])] as const),
        ...Object.keys(notice)
          .filter((k) => !NOTICE_KEYS.some(([n]) => n === k))
          .map((k) => [k, String(notice[k])] as const),
      ].map(([label, value]) => [label, label === "Product type" ? (NOTICE_GROUP[value] ?? value) : value] as const)
    : [];
  const material = asObject(product.itemNoticeJson)?.["소재"] ?? notice?.["소재"];
  const madeIn = notice?.["제조국"];
  const care = asList(product.careSymbolJson);
  const measure = asObject(measurementOf(product, color)) as Record<string, Record<string, number>> | null;
  const sizes = measure ? Object.keys(measure) : [];
  const order = (color?.skus ?? []).map((k) => k.sizeCd);
  sizes.sort((a, b) => order.indexOf(a) - order.indexOf(b));
  const parts = MEASURE_PARTS.filter(([p]) => sizes.some((s) => measure?.[s]?.[p] != null));
  const detailImages = (product.media ?? []).filter((m) => m.mediaTypeCd === "DETAIL" && m.styleColorId == null);
  const fee = product.deliveryFee;

  return (
    <div className={styles.info}>
      {(product.summaryDesc || product.designerNoteCn || product.stylingTipCn || detailImages.length > 0) && (
        <details open className={styles.section}>
          <summary>Description</summary>
          <div className={styles.body}>
            {product.summaryDesc && <p>{product.summaryDesc}</p>}
            {product.designerNoteCn && <p>{product.designerNoteCn}</p>}
            {product.stylingTipCn && (
              <p>
                <b>Styling tip</b> {product.stylingTipCn}
              </p>
            )}
            {detailImages.map((m) => (
              <div key={m.styleMediaId} className={styles.detailImage}>
                <Image src={mediaSrc(m.mediaUrl)!} alt={mediaAlt(m, product.styleNm ?? "", color?.colorDisplayNm)} fill sizes="(min-width: 1024px) 50vw, 100vw" unoptimized />
              </div>
            ))}
          </div>
        </details>
      )}

      <details className={styles.section}>
        <summary>Details</summary>
        <div className={styles.body}>
          <dl className={styles.list}>
            <dt>Colour</dt>
            <dd>{color?.colorDisplayNm}</dd>
            {color?.fittingModelHeightCmVal != null && (
              <>
                <dt>Model wears</dt>
                <dd>
                  Size {color.fittingSizeCd} | {color.fittingModelHeightCmVal}cm tall
                  {color.fittingModelWeightKgVal != null ? ` | ${color.fittingModelWeightKgVal}kg` : ""}
                </dd>
              </>
            )}
            {material != null && (
              <>
                <dt>Composition</dt>
                <dd>{String(material)}</dd>
              </>
            )}
            {madeIn != null && (
              <>
                <dt>Made in</dt>
                <dd>{String(madeIn)}</dd>
              </>
            )}
            <dt>Style number</dt>
            <dd>{product.styleNo}</dd>
          </dl>
          {care.length > 0 && (
            <>
              <h3 className={styles.sub}>Care</h3>
              <ul className={styles.care}>
                {care.map((c) => (
                  <li key={c}>{CARE_LABEL[c] ?? c}</li>
                ))}
              </ul>
            </>
          )}
        </div>
      </details>

      {sizes.length > 0 && parts.length > 0 && (
        <details className={styles.section} id="size-fit">
          <summary>Size &amp; Fit</summary>
          <div className={styles.body}>
            <div className={styles.tableWrap}>
              <table className={styles.table}>
                <caption>Garment measurements (cm){color?.sizeMeasurementJson != null && ` · ${color.colorDisplayNm}`}</caption>
                <thead>
                  <tr>
                    <th scope="col">Size</th>
                    {parts.map(([p, label]) => (
                      <th scope="col" key={p}>
                        {label}
                      </th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {sizes.map((s) => (
                    <tr key={s}>
                      <th scope="row">{s}</th>
                      {parts.map(([p]) => (
                        <td key={p}>{measure?.[s]?.[p] ?? "–"}</td>
                      ))}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <p className={styles.small}>Measured flat. Allow 1–2cm difference depending on how the garment is measured.</p>
          </div>
        </details>
      )}

      {noticeRows.length > 0 && (
        <details className={styles.section}>
          <summary>Product Information</summary>
          <div className={styles.body}>
            <dl className={styles.list}>
              {noticeRows.map(([label, value]) => (
                <div key={label} className={styles.row}>
                  <dt>{label}</dt>
                  <dd>{value}</dd>
                </div>
              ))}
            </dl>
          </div>
        </details>
      )}

      <details className={styles.section}>
        <summary>Shipping &amp; Returns</summary>
        <div className={styles.body}>
          {fee && (
            <ul className={styles.plain}>
              <li>
                {fee.freeShippingThresholdAmt != null
                  ? `Free standard shipping on orders over ${formatPrice(fee.freeShippingThresholdAmt)}. Otherwise ${formatPrice(fee.baseDeliveryFeeAmt)}.`
                  : `Standard shipping ${formatPrice(fee.baseDeliveryFeeAmt)}.`}
              </li>
              {fee.separateCharge && <li>This item ships separately and is charged its own shipping fee.</li>}
              <li>Change-of-mind returns: {formatPrice(fee.returnDeliveryFeeAmt)} return shipping fee, within 7 days of delivery.</li>
            </ul>
          )}
          <Link href="/shipping-returns" className={styles.link}>
            Shipping &amp; Returns
          </Link>
        </div>
      </details>
    </div>
  );
}
