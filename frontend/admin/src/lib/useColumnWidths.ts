import { useState } from "react";

// 표 열 너비 (관리자 02 뒤, ui/ColumnResizer와 함께). 마지막 열은 너비를 두지 않아 남는 폭을 채운다. 너비는 이 브라우저(localStorage)에 표마다 저장.
const MIN = 60;

export function useColumnWidths(tableKey: string, defaults: number[]) {
  const storageKey = `adminColumnWidths:${tableKey}`;
  const [widths, setWidths] = useState<number[]>(() => {
    try {
      const v = JSON.parse(localStorage.getItem(storageKey) ?? "null") as unknown;
      if (Array.isArray(v) && v.length === defaults.length && v.every((x) => typeof x === "number")) return v as number[];
    } catch {
      // 저장 값이 깨졌으면 처음 너비
    }
    return defaults;
  });
  const save = (next: number[]) => {
    setWidths(next);
    localStorage.setItem(storageKey, JSON.stringify(next));
  };
  return {
    widths,
    resize: (i: number, px: number) => save(widths.map((w, j) => (j === i ? Math.max(MIN, Math.round(px)) : w))),
    resetOne: (i: number) => save(widths.map((w, j) => (j === i ? defaults[i] : w))),
    resetAll: () => {
      setWidths(defaults);
      localStorage.removeItem(storageKey);
    },
    changed: widths.some((w, i) => w !== defaults[i]),
    /** 표 최소 폭: 열 합계 + 마지막(너비 없는) 열 최소 120px. 화면보다 넓으면 가로 스크롤 */
    minWidth: widths.reduce((a, b) => a + b, 0) + 120,
  };
}

