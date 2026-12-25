import { CHANNELS, timeText, type DisplayHead } from "./display";
import { toServerTime } from "./prices";

// 매거진·룩북·코디 (22번, PM-404 B, IM-1415~1418 A). 서버는 18번 ContentService (docs/db/2-4차구현/18번_콘텐츠/01_API계약.md).
// 저장은 언제나 임시저장이고, 모자란 칸(missing)과 사진 사용 기한의 상태는 서버가 준다.
type Maybe<T> = T | null | undefined;
export type TagProduct = {
  styleId: number; styleColorId: number; wornSkuId: Maybe<number>; x: Maybe<number>; y: Maybe<number>;
  styleNo: string; styleName: string; colorName: string; wornSizeName?: Maybe<string>; visible: boolean; soldOut: Maybe<boolean>; salePriceAmt: Maybe<number>; thumbnailUrl: Maybe<string>;
};
export type Block =
  | { key: string; kind: "TEXT"; heading: Maybe<string>; body: Maybe<string> }
  | { key: string; kind: "PHOTO"; image: Maybe<string>; alt: Maybe<string>; caption: Maybe<string>; products: TagProduct[] }
  | { key: string; kind: "PRODUCTS"; heading: Maybe<string>; products: TagProduct[] };
export type Content = DisplayHead & {
  contentId: number; contentNo: string; type: string; campaignId: Maybe<number>; title: string; summary: Maybe<string>; thumbnail: Maybe<string>; thumbnailAlt: Maybe<string>; channels: Maybe<string[]>;
  usageUntil: Maybe<string>; usageCondition: Maybe<string>; usageState: string; sponsored: boolean; sponsorText: Maybe<string>; blocks: Block[]; missing: string[];
};
export type ContentRow = {
  contentId: number; contentNo: string; type: string; title: string; thumbnailUrl: Maybe<string>; status: string; visible: boolean; startAt: Maybe<string>; endAt: Maybe<string>; productCnt: number; usageState: string; usageUntil: Maybe<string>; writtenByName: Maybe<string>; updatedAt: string;
};

export type TagForm = Omit<TagProduct, "x" | "y" | "wornSkuId"> & { x: string; y: string; wornSkuId: string };
export type BlockForm = { key: string; kind: Block["kind"]; heading: string; body: string; image: string; alt: string; caption: string; products: TagForm[] };
export type ContentForm = {
  type: string; campaignId: string; title: string; summary: string; thumbnail: string; thumbnailAlt: string; startAt: string; endAt: string; channels: string[]; usageUntil: string; usageCondition: string; sponsored: boolean; sponsorText: string; blocks: BlockForm[];
};
export const newBlock = (kind: Block["kind"]): BlockForm => ({ key: crypto.randomUUID(), kind, heading: "", body: "", image: "", alt: "", caption: "", products: [] });
export const emptyContent = (): ContentForm => ({ type: "MAGAZINE", campaignId: "", title: "", summary: "", thumbnail: "", thumbnailAlt: "", startAt: "", endAt: "", channels: CHANNELS, usageUntil: "", usageCondition: "", sponsored: false, sponsorText: "", blocks: [] });
const tagForm = (p: TagProduct): TagForm => ({ ...p, x: p.x == null ? "" : String(p.x), y: p.y == null ? "" : String(p.y), wornSkuId: p.wornSkuId ? String(p.wornSkuId) : "" });
export const formOfContent = (d: Content): ContentForm => ({
  type: d.type, campaignId: d.campaignId ? String(d.campaignId) : "", title: d.title, summary: d.summary ?? "", thumbnail: d.thumbnail ?? "", thumbnailAlt: d.thumbnailAlt ?? "", startAt: timeText(d.startAt), endAt: timeText(d.endAt), channels: d.channels ?? CHANNELS,
  usageUntil: d.usageUntil ?? "", usageCondition: d.usageCondition ?? "", sponsored: d.sponsored, sponsorText: d.sponsorText ?? "",
  blocks: d.blocks.map((b) => ({ ...newBlock(b.kind), key: b.key, ...(b.kind === "TEXT" ? { heading: b.heading ?? "", body: b.body ?? "" } : b.kind === "PHOTO" ? { image: b.image ?? "", alt: b.alt ?? "", caption: b.caption ?? "", products: b.products.map(tagForm) } : { heading: b.heading ?? "", products: b.products.map(tagForm) }) })),
});
const orNull = (v: string) => v.trim() || null;
const tagInput = (p: TagForm, photo: boolean) => ({ styleId: p.styleId, styleColorId: p.styleColorId, wornSkuId: photo && p.wornSkuId ? Number(p.wornSkuId) : null, x: photo && p.x.trim() ? Number(p.x) : null, y: photo && p.y.trim() ? Number(p.y) : null });
/** 덩이는 종류에 맞는 칸만 보낸다. 코디는 사진 덩이 하나만이라 다른 덩이가 남아 있어도 보내지 않는다 */
export const inputOfContent = (f: ContentForm, rowVersion: number | null) => ({
  rowVersion, type: f.type, campaignId: f.campaignId ? Number(f.campaignId) : null, title: f.title.trim(), summary: orNull(f.summary), thumbnail: orNull(f.thumbnail), thumbnailAlt: orNull(f.thumbnailAlt), startAt: f.startAt ? toServerTime(f.startAt) : null, endAt: f.endAt ? toServerTime(f.endAt) : null,
  channels: CHANNELS.every((c) => f.channels.includes(c)) ? null : CHANNELS.filter((c) => f.channels.includes(c)), usageUntil: orNull(f.usageUntil), usageCondition: orNull(f.usageCondition), sponsored: f.sponsored, sponsorText: f.sponsored ? orNull(f.sponsorText) : null,
  blocks: blocksOf(f).map((b) => b.kind === "TEXT" ? { key: b.key, kind: b.kind, heading: orNull(b.heading), body: orNull(b.body) }
    : b.kind === "PHOTO" ? { key: b.key, kind: b.kind, image: orNull(b.image), alt: orNull(b.alt), caption: orNull(b.caption), products: b.products.map((p) => tagInput(p, true)) }
    : { key: b.key, kind: b.kind, heading: orNull(b.heading), products: b.products.map((p) => tagInput(p, false)) }),
});
export const blocksOf = (f: ContentForm) => (f.type === "LOOK" ? f.blocks.filter((b) => b.kind === "PHOTO").slice(0, 1) : f.blocks);
const PERCENT = /^(100(\.0{1,2})?|\d{1,2}(\.\d{1,2})?)$/;
/** 임시저장을 막는 것만: 제목이나 협찬 문구가 없거나, 쓴 값의 모양이 틀림. 빈 칸은 막지 않는다 */
export function wrongOfContent(f: ContentForm): string[] {
  const out: string[] = [];
  if (!f.title.trim()) out.push("제목");
  if (f.sponsored && !f.sponsorText.trim()) out.push("협찬·광고 표시 문구");
  if (f.channels.length === 0) out.push("보일 채널");
  blocksOf(f).forEach((b, n) => {
    if (b.kind === "PHOTO" && b.products.some((p) => (p.x.trim() === "") !== (p.y.trim() === "") || [p.x, p.y].some((v) => v.trim() !== "" && !PERCENT.test(v.trim())))) out.push(`덩이 ${n + 1}의 상품 자리(왼쪽과 위 모두 0~100)`);
  });
  return out;
}
/** 미리 보기에 쓸 자리 값. 쓰는 중이라 틀렸으면 점을 그리지 않는다 */
export const spot = (p: { x: Maybe<number> | string; y: Maybe<number> | string }) => {
  const [x, y] = [String(p.x ?? "").trim(), String(p.y ?? "").trim()];
  return PERCENT.test(x) && PERCENT.test(y) ? { left: `${x}%`, top: `${y}%` } : null;
};
