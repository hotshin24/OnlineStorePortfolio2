import { useEffect, useState } from "react";

/** 쓴 내용이 있는데 다른 쪽으로 가려 하면 붙잡고 그 주소를 돌려준다 (사이트 안의 링크, 탭 닫기). 브라우저의 뒤로 단추는 막지 못한다 */
export function useLeaveGuard(active: boolean): [string | null, (to: string | null) => void] {
  const [to, setTo] = useState<string | null>(null);
  useEffect(() => {
    if (!active) return;
    const unload = (e: BeforeUnloadEvent) => e.preventDefault();
    const click = (e: MouseEvent) => {
      const a = (e.target as Element).closest?.("a[href]") as HTMLAnchorElement | null;
      if (!a || a.target === "_blank" || a.origin !== location.origin || e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || a.getAttribute("href")!.startsWith("#")) return;
      e.preventDefault();
      e.stopPropagation();
      setTo(a.pathname + a.search + a.hash);
    };
    window.addEventListener("beforeunload", unload);
    document.addEventListener("click", click, true);
    return () => {
      window.removeEventListener("beforeunload", unload);
      document.removeEventListener("click", click, true);
    };
  }, [active]);
  return [to, setTo];
}
