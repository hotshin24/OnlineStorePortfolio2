import { useQuery } from "@tanstack/react-query";
import { fetchStyle, fetchStyleOptions, fetchStyles, mediaSrc } from "../../../lib/products";
import { can, useMe } from "../../../lib/session";

/** 종합 카드의 상품 이름, 사진, 세는 말 (회의실-2 A). 확인하지 못한 것은 null이고 화면은 품번으로 보인다 */
export type StyleCard = { name: string | null; img: string | null; unit: string };
/** 세는 말은 대분류로 정한다. 이름으로 짐작하지 않고, 모르면 "개" */
const UNIT: Record<string, string> = { OUTER: "장", TOP: "장", BOTTOM: "장", DRESS: "장", JUMPSUIT: "장", SHOES: "켤레", BAG: "개", ACC: "개" };
const NONE: StyleCard = { name: null, img: null, unit: "개" };

/** 이미 있는 상품 목록과 상세 조회만 쓴다. 목록은 앞부분과 이름으로도 찾으므로 품번이 정확히 같은 줄만, 상세에서도 품번을 다시 견준다 */
async function read(no: string, color: string | null): Promise<StyleCard> {
  const row = (await fetchStyles(new URLSearchParams({ keyword: no }))).items.find((x) => x.STYLE_NO === no);
  if (!row) return NONE;
  const [d, o] = await Promise.all([fetchStyle(String(row.STYLE_ID)).catch(() => null), fetchStyleOptions().catch(() => null)]);
  const key = String(o?.categories.find((c) => c.CATEGORY_ID === row.CATEGORY_ID)?.CATEGORY_PATH_KEY_VAL ?? "").split("/")[0];
  let img: string | null = null;
  if (d && d.style.STYLE_NO === no) {
    const l = d.media.filter((m) => (m.MEDIA_TYPE_CD === "THUMBNAIL" || m.MEDIA_TYPE_CD === "MAIN") && m.FILE_REVIEW_STATUS_CD === "PASSED" && !m.USAGE_STOPPED_AT);
    const id = color && d.colors.find((c) => c.COLOR_DISPLAY_NM === color)?.STYLE_COLOR_ID;
    // 재고를 말하는 컬러의 사진을 먼저. 그 컬러를 알면서 사진이 없으면 다른 컬러의 사진을 보이지 않는다
    const same = id ? l.filter((m) => m.STYLE_COLOR_ID === id) : l;
    img = mediaSrc((same.find((m) => m.MEDIA_TYPE_CD === "THUMBNAIL") ?? same[0])?.MEDIA_URL) || null;
  }
  return { name: typeof row.STYLE_NM === "string" && row.STYLE_NM.trim() ? row.STYLE_NM : null, img, unit: UNIT[key] ?? "개" };
}

/** 상품을 볼 권한이나 담당 브랜드가 아니면 품번만 보인다 */
export function useStyleCard(no: string | undefined, what: string | undefined): StyleCard {
  const { data: me } = useMe(), color = what?.split(" / ")[0] ?? null;
  const { data } = useQuery({ queryKey: ["meetingStyle", no, color], queryFn: () => read(no!, color), enabled: !!no && can(me, "PRD_STYLE"), staleTime: 60_000, retry: false });
  return data ?? NONE;
}
