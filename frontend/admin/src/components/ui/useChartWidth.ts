import { useCallback, useState } from "react";

// 그래프가 빈 상태에서 생기거나 카드 폭이 바뀌어도 실제 칸 너비로 그린다.
export function useChartWidth(fallback = 720) {
  const [width, setWidth] = useState(fallback);
  const ref = useCallback((el: HTMLDivElement | null) => {
    if (!el) return;
    const set = () => setWidth(Math.max(1, Math.round(el.clientWidth)));
    set();
    const ro = new ResizeObserver(set);
    ro.observe(el);
    return () => ro.disconnect();
  }, []);
  return { ref, width };
}
