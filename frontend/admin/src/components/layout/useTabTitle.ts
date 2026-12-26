import { useEffect } from "react";

const BRAND = "MONOWAVE 관리자";

/** 브라우저 탭 제목: "화면 제목 | MONOWAVE 관리자". 제목은 그 쪽의 h1에서 읽는다(늦게 그려지거나 바뀌는 쪽도 따라감). 홈과 로그인은 브랜드 이름만 */
export function useTabTitle(pathname: string) {
  useEffect(() => {
    let last = "";
    const apply = () => {
      const h1 = pathname === "/" ? "" : (document.querySelector("main h1")?.textContent ?? "").replace(/\s+/g, " ").trim();
      const next = h1 ? `${h1} | ${BRAND}` : BRAND;
      if (next !== last) { last = next; document.title = next; }
    };
    apply();
    const seen = new MutationObserver(apply);
    seen.observe(document.body, { childList: true, subtree: true, characterData: true });
    return () => { seen.disconnect(); document.title = BRAND; };
  }, [pathname]);
}
