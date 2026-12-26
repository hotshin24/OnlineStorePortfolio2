import form from "@/components/ui/Form.module.css";

/** 서버가 확인한 미적용 조건만 표시한다. 원문 질문이나 모델의 추측을 보태지 않는다. */
export function readNotApplied(value: unknown): string[] {
  return Array.isArray(value) ? value.filter((item): item is string => typeof item === "string" && item.trim().length > 0) : [];
}

export function NotApplied({ items }: { items: string[] }) {
  if (!items.length) return null;
  return <p className={form.notice} role="note">We couldn&apos;t filter by: {items.join(", ")}. Please check these yourself.</p>;
}
