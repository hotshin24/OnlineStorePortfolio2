import { useQuery } from "@tanstack/react-query";
import { errorText } from "./errors";
import { fetchImportOptions } from "./importing";
import { fetchStyleOptions } from "./products";
import { can, useMe } from "./session";

// 생산 화면에서 고르는 값 (4차, 30번). 다른 메뉴의 목록을 빌려 읽으므로 그 메뉴를 볼 권한이 있어야 한다
/** 시즌, 브랜드, 컬러를 고를 값. 상품 조회 권한이 있어야 읽힌다 */
export function useMasters() {
  const { data: me } = useMe();
  const allowed = can(me, "PRD_STYLE");
  const q = useQuery({ queryKey: ["styleOptions"], queryFn: fetchStyleOptions, enabled: allowed, staleTime: 300_000 });
  return {
    note: !allowed ? "상품을 볼 권한이 없어 시즌과 브랜드를 고를 수 없습니다. 권한 담당에게 요청하세요." : null, error: q.error,
    seasons: (q.data?.seasons ?? []).map((s) => [String(s.SEASON_ID), `${s.SEASON_CD} ${s.SEASON_NM}`] as const),
    // 시즌 계획은 라인이 아니라 브랜드에 세운다
    brands: (q.data?.brands ?? []).filter((b) => b.PARENT_BRAND_ID == null).map((b) => [String(b.BRAND_ID), String(b.BRAND_NM)] as const),
    colors: (q.data?.colors ?? []).map((c) => [String(c.COLOR_ID), `${c.COLOR_CD} ${c.COLOR_NM}`] as const),
  };
}

/** 협력사와 검사 업체. 수입·원가 메뉴를 볼 수 있는 사람만 고를 수 있다 */
export function useVendorList(type: "PRODUCTION_SUPPLIER" | "INSPECTION_AGENCY") {
  const { data: me } = useMe();
  const allowed = can(me, "SCM_IMPORT_COST");
  const q = useQuery({ queryKey: ["importOptions", ""], queryFn: () => fetchImportOptions(), enabled: allowed, staleTime: 60_000 });
  return { list: (q.data?.vendors ?? []).filter((v) => v.vendorTypeCd === type).map((v) => [String(v.externalVendorId), v.vendorNm] as const), note: !allowed ? "수입·원가 메뉴를 볼 권한이 없어 업체를 고를 수 없습니다." : q.error ? errorText(q.error) : null };
}
