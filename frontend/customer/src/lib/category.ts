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
