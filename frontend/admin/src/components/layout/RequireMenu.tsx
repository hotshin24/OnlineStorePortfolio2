import type { ReactNode } from "react";
import { can, useMe } from "../../lib/session";
import { Forbidden } from "../../pages/MenuPage";

// 메뉴 권한 확인 (관리자 02): 그 메뉴(여러 개면 그중 하나) READ가 없으면 권한 없음 쪽 (주소를 직접 열었을 때, IM-540 A·IM-541 A)
export function RequireMenu({ menu, children }: { menu: string | string[]; children: ReactNode }) {
  const { data: me } = useMe();
  return [menu].flat().some((m) => can(me, m)) ? <>{children}</> : <Forbidden />;
}
