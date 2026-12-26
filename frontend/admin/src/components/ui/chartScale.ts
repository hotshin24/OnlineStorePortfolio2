/** 보기 좋은 눈금 간격 (1·2·5 × 10^n) */
export function niceStep(span: number, n: number): number {
  const raw = span / n || 1;
  const p = 10 ** Math.floor(Math.log10(raw));
  const f = raw / p;
  return (f <= 1 ? 1 : f <= 2 ? 2 : f <= 5 ? 5 : 10) * p;
}
