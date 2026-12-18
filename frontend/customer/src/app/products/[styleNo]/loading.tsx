import { DetailSkeleton } from "@/components/detail/DetailSkeleton";

// 고객 12: 상세로 옮기는 동안의 뼈대 (IM-751 A). 쪽 안 Suspense와 같은 컴포넌트
export default function Loading() {
  return <DetailSkeleton />;
}
