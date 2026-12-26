import type { ApiError } from "./api";
import { reasonHeaders, type AccessReason } from "./accessReason";

/** 열람 사유가 필요한 그림 한 장 (22번: 상품평에서 만들고 고객센터와 함께 씀). <img>로는 머리글을 보낼 수 없어 읽어서 글자 주소로 바꾼다 */
export async function fetchPrivateImage(url: string, reason: AccessReason): Promise<string> {
  const res = await fetch(url, { credentials: "same-origin", headers: reasonHeaders(reason) });
  if (!res.ok) {
    const body = (await res.json().catch(() => ({}))) as { code?: string; detail?: string } & Record<string, unknown>;
    throw { status: res.status, code: body.code, detail: body.detail, body } satisfies ApiError;
  }
  const blob = await res.blob();
  return new Promise((ok, no) => {
    const r = new FileReader();
    r.onload = () => ok(String(r.result));
    r.onerror = () => no(r.error);
    r.readAsDataURL(blob);
  });
}
