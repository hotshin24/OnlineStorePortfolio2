import { ListingSkeleton } from "@/components/listing/ListingSkeleton";

// 고객 12: 목록으로 옮기는 동안의 뼈대 (IM-751 A). 쪽 안 Suspense와 같은 컴포넌트
export default function Loading() {
  return <ListingSkeleton />;
}
