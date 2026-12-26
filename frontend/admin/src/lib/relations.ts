import { adminCall } from "./api";
import { useSafeAction } from "./useSafeAction";

// 어울리는 상품 (22번, PC-403 A·PC-406 A). 계약은 18번 (가지 s18-home). 담당자가 고른 것만 저장하고, 고객에게 보이는지(status)와 할 수 있는 처리(actions)는 서버 값만 쓴다.
export type Relation = {
  relationId: number; rowVersion: number; baseColorId: number | null; baseColorName: string | null; type: string; styleId: number; styleNo: string; styleName: string; colorId: number | null; colorName: string | null;
  imageUrl: string | null; title: string | null; sort: number; startAt: string | null; endAt: string | null; on: boolean; pickedByName: string | null; status: string; /** 상대 상품에서 고른 셋업 짝이 거꾸로 보이는 줄 */ fromOther: boolean; actions: string[];
};
export type RelationList = { items: Relation[]; colors: { colorId: number; colorName: string }[] };
export type RelationInput = { baseColorId: number | null; type: string; styleId: number; colorId: number | null; title: string | null; startAt: string | null; endAt: string | null };
export type RelationCall = { method: "POST" | "PUT" | "DELETE"; tail?: string; body?: unknown; done: string };

const url = (styleId: number) => `/api/admin/styles/${styleId}/relations`;
export const fetchRelations = (styleId: number): Promise<RelationList> => adminCall(url(styleId));
export const useRelationAction = (styleId: number, onDone: (text: string) => void) =>
  useSafeAction(["relations"], async (c: RelationCall) => { await adminCall(url(styleId) + (c.tail ?? ""), { method: c.method, ...(c.body === undefined ? {} : { body: JSON.stringify(c.body) }) }); return c.done; }, onDone);

/** 한 줄을 보이는 줄(shown) 안에서 위아래로 옮긴 전체 차례. 상대가 고른 줄은 보내지 않는다. 옮길 데가 없으면 null */
export function movedOrder(all: Relation[], shown: Relation[], id: number, by: -1 | 1): { relationId: number; rowVersion: number }[] | null {
  const own = all.filter((r) => !r.fromOther), view = shown.filter((r) => !r.fromOther), to = view[view.findIndex((r) => r.relationId === id) + by];
  if (!to) return null;
  const row = own.find((r) => r.relationId === id)!, rest = own.filter((r) => r !== row);
  rest.splice(rest.findIndex((r) => r.relationId === to.relationId) + (by === 1 ? 1 : 0), 0, row);
  return rest.map(({ relationId, rowVersion }) => ({ relationId, rowVersion }));
}
