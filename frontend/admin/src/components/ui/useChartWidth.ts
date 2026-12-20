import { useLayoutEffect, useRef, useState } from "react";

// 그래프 너비 (공용, 관리자 30 IM-946): SVG를 실제 칸 너비로 그려 글자 크기가 화면 폭에 따라 커지거나 작아지지 않게.
export function useChartWidth(fallback = 720) {
  const ref = useRef<HTMLDivElement>(null);
  const [width, setWidth] = useState(fallback);
  useLayoutEffect(() => {
    const el = ref.current;
    if (!el) return;
    const set = () => setWidth(Math.max(240, Math.round(el.clientWidth)));
    set();
    const ro = new ResizeObserver(set);
    ro.observe(el);
    return () => ro.disconnect();
  }, []);
  return { ref, width };
}
