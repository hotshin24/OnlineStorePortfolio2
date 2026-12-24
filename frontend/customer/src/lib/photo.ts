// 사진 검색(#12): 보내기 전에 브라우저에서 확인하고 줄인다. 화면은 아직 없다(태그 트리 확인 대기).
// 새로 그린 JPEG만 내보내므로 원본의 위치·촬영 정보가 빠진다. 서버도 다시 확인하고 다시 그린다: 이 파일은 안전 장치가 아니라 전송량과 개인정보를 줄이는 앞단이다.
// 사진을 저장소, 주소, 로그에 넣지 않는다.

export const PHOTO_TYPES = ["image/jpeg", "image/png", "image/webp"];
export const PHOTO_MAX_BYTES = 10 * 1024 * 1024;   // [제안]
/** 줄인 뒤의 최대 크기. 쓰는 곳마다 다르면 plan·shrinkPhoto에 넘긴다 (예: 크게 보는 상품평 사진) */
export type MaxSize = { w: number; h: number };
export const SEARCH_PHOTO: MaxSize = { w: 768, h: 1024 };
const MAX_PIXELS = 50_000_000, MIN_SIDE = 64;

export type PhotoProblem = "type" | "size" | "broken" | "small";
/** 원본에서 고른 부분. 0~1 비율 */
export type Crop = { x: number; y: number; w: number; h: number };
export const WHOLE: Crop = { x: 0, y: 0, w: 1, h: 1 };

export function fileProblem(f: { type: string; size: number }): PhotoProblem | null {
  if (!PHOTO_TYPES.includes(f.type)) return "type";
  return f.size < 1 || f.size > PHOTO_MAX_BYTES ? "size" : null;
}

const clamp = (v: number, lo: number, hi: number) => (Number.isFinite(v) ? Math.min(hi, Math.max(lo, v)) : lo);

/** 원본 크기와 고른 부분 → 잘라 낼 자리와 그릴 크기. 키우지는 않는다. 너무 작으면 null */
export function plan(width: number, height: number, c: Crop, max: MaxSize = SEARCH_PHOTO) {
  const x = Math.round(clamp(c.x, 0, 1) * width), y = Math.round(clamp(c.y, 0, 1) * height);
  const sw = Math.min(width - x, Math.round(clamp(c.w, 0, 1) * width)), sh = Math.min(height - y, Math.round(clamp(c.h, 0, 1) * height));
  if (sw < MIN_SIDE || sh < MIN_SIDE) return null;
  const k = Math.min(1, max.w / sw, max.h / sh);
  return { x, y, sw, sh, w: Math.max(1, Math.round(sw * k)), h: Math.max(1, Math.round(sh * k)) };
}

export async function shrinkPhoto(file: Blob, crop: Crop = WHOLE, max: MaxSize = SEARCH_PHOTO): Promise<{ blob: Blob } | { problem: PhotoProblem }> {
  const bad = fileProblem(file);
  if (bad) return { problem: bad };
  let bmp: ImageBitmap;
  try {
    bmp = await createImageBitmap(file, { imageOrientation: "from-image" });   // 휴대폰 사진의 돌림을 그대로 반영
  } catch {
    return { problem: "broken" };
  }
  try {
    if (bmp.width * bmp.height > MAX_PIXELS) return { problem: "size" };
    const p = plan(bmp.width, bmp.height, crop, max);
    if (!p) return { problem: "small" };
    const canvas = Object.assign(document.createElement("canvas"), { width: p.w, height: p.h });
    const g = canvas.getContext("2d");
    if (!g) return { problem: "broken" };
    g.fillStyle = "#fff";   // 투명한 PNG가 검게 되지 않게
    g.fillRect(0, 0, p.w, p.h);
    g.drawImage(bmp, p.x, p.y, p.sw, p.sh, 0, 0, p.w, p.h);
    const blob = await new Promise<Blob | null>((ok) => canvas.toBlob(ok, "image/jpeg", 0.85));
    return blob ? { blob } : { problem: "broken" };
  } finally {
    bmp.close();
  }
}
