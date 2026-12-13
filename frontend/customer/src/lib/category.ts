// 서버·클라이언트가 함께 쓰는 분류 타입과 경로 (서버 전용 캐시 조회는 catalog.ts)
import type { components } from "@/api/schema";

export type CategoryNode = components["schemas"]["CategoryNode"];

export function categoryHref(pathKey: string): string {
  return `/category/${pathKey}`;
}

/** 보이는 스타일이 없는 분류는 메뉴에서 뺀다 (IM-350 A) */
export function visibleTree(nodes: CategoryNode[]): CategoryNode[] {
  return nodes
    .filter((n) => (n.styleCnt ?? 0) > 0)
    .map((n) => ({ ...n, children: visibleTree(n.children ?? []) }));
}

/** 경로 키의 분류와 그 위 단계들 (대 → 중 → 소). 없는 경로면 빈 배열 (상품 목록 경로 표시, 고객 03) */
export function categoryTrail(nodes: CategoryNode[], pathKey: string): CategoryNode[] {
  for (const n of nodes) {
    if (n.pathKey === pathKey) return [n];
    if (n.pathKey && pathKey.startsWith(`${n.pathKey}/`)) {
      const rest = categoryTrail(n.children ?? [], pathKey);
      if (rest.length > 0) return [n, ...rest];
    }
  }
  return [];
}
