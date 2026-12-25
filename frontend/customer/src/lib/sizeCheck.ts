import { channelFromUserAgent } from "./channel";
import { MEASURE_PARTS } from "./detailLabels";
import type { ProductDetailData } from "./product";

// 고객의 치수를 우리 서버의 실측과 견준다 (치수-한계 B). AI를 부르지 않고, 로그인도 필요 없다.
// 치수를 저장소, 주소, 콘솔, 오류 글에 넣지 않는다. AI 쪽 코드(lib/ai.ts, FitNotes)는 이 파일을 부르지 않는다.
export type MeasuredOn = "GARMENT" | "BODY";
export type SizeAsk = "BODY_NOT_COMPARABLE" | "LOOKS_LIKE_BODY" | "LOOKS_LIKE_GARMENT";
export type SizeRow = { size: string; piece: number | null; garmentCm: number; roomCm: number | null; differenceCm: number | null; inStock: boolean };
export type SizeResult = { part: string; measuredOn: MeasuredOn; ask: SizeAsk | null; rows: SizeRow[] };
export type SizeInput = { measuredOn: MeasuredOn; part: string; value: string; unit: "CM" | "INCH"; confirmed?: true };

/** 몸으로는 이 부위만 견줄 수 있다 (서버와 같음) */
const BODY_PARTS = ["CHEST_WIDTH", "WAIST_WIDTH", "HIP_WIDTH", "THIGH_WIDTH", "FOOT_LENGTH"];
export const partLabel = (part: string) => MEASURE_PARTS.find(([p]) => p === part)?.[1] ?? part;
export const partsFor = (all: string[], on: MeasuredOn) => (on === "BODY" ? all.filter((p) => BODY_PARTS.includes(p)) : all);

type Row = Record<string, unknown>;
const row = (v: unknown): v is Row => typeof v === "object" && v !== null && !Array.isArray(v);
const num = (v: unknown) => (typeof v === "number" && Number.isFinite(v) ? v : null);

/** 상품 실측표에 있는 부위, 화면의 차례로. 세트는 구성품마다 표가 하나씩이다 */
function parts(raw: unknown): string[] {
  let v = raw;
  try {
    if (typeof raw === "string") v = JSON.parse(raw);
  } catch {
    return [];
  }
  const found = new Set<string>();
  const read = (sizes: unknown) => row(sizes) && Object.values(sizes).forEach((s) => row(s) && Object.entries(s).forEach(([p, cm]) => (row(cm) ? undefined : num(cm) !== null && found.add(p))));
  if (row(v)) {
    read(v);
    Object.values(v).forEach(read);
  }
  return MEASURE_PARTS.map(([p]) => p).filter((p) => found.has(p));
}

const headers = () => ({ "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) });

export async function measuredParts(styleNo: string): Promise<{ name: string; parts: string[] }> {
  const r = await fetch(`/api/products/${encodeURIComponent(styleNo)}`, { headers: headers() });
  if (!r.ok) throw { status: r.status };
  const d = (await r.json()) as ProductDetailData;
  return { name: d.styleNm ?? styleNo, parts: parts(d.sizeMeasurementJson) };
}

export async function checkSize(styleNo: string, input: SizeInput): Promise<SizeResult> {
  const r = await fetch(`/api/products/${encodeURIComponent(styleNo)}/size-check`, { method: "POST", cache: "no-store", credentials: "omit", headers: { ...headers(), "Content-Type": "application/json" }, body: JSON.stringify(input) });
  if (!r.ok) throw { status: r.status };
  const v: unknown = await r.json();
  if (!row(v) || typeof v.part !== "string" || !Array.isArray(v.rows)) throw { status: 502 };
  const rows = (v.rows as unknown[]).map((x) => (row(x) && typeof x.size === "string" && num(x.garmentCm) !== null ? { size: x.size, piece: num(x.piece), garmentCm: num(x.garmentCm)!, roomCm: num(x.roomCm), differenceCm: num(x.differenceCm), inStock: x.inStock === true } : null));
  if (rows.includes(null)) throw { status: 502 };   // 한 줄이라도 못 읽으면 일부만 보이지 않는다
  return { part: v.part, measuredOn: v.measuredOn === "BODY" ? "BODY" : "GARMENT", ask: (v.ask as SizeAsk | null | undefined) ?? null, rows: rows as SizeRow[] };
}
