import type { AiRun } from "./aiRun";

// AI가 제안하는 화면 동작 (#9 음성 쇼핑, 설계 초안 2장) [초안: 7번·3번과 확정 전. answer.actions의 모양]
// 허락한 일곱 가지만 있다. 주문, 결제, 동의, 주소 입력은 이 목록에 없고, 여기 없는 이름은 버린다.
// 서버가 먼저 검사하지만(이번 실행의 도구 결과에 있는 품번·SKU인지) 화면도 다시 검사한다.
export type AiAction =
  | { type: "HIGHLIGHT" | "OPEN_PRODUCT"; styleNo: string; colorCd?: string }
  | { type: "SELECT_COLOR"; styleNo: string; colorCd: string }
  | { type: "SELECT_SIZE"; styleNo: string; skuId: number }
  | { type: "ADD_TO_BAG"; skuId: number; qty: number }
  | { type: "OPEN_BAG" | "OPEN_CHECKOUT" };

const MAX_ACTIONS = 3;
const code = (v: unknown): v is string => typeof v === "string" && /^[A-Z0-9_-]{1,40}$/.test(v);
const int = (v: unknown, max: number): v is number => typeof v === "number" && Number.isInteger(v) && v >= 1 && v <= max;

function one(v: unknown): AiAction | null {
  if (typeof v !== "object" || v === null) return null;
  const a = v as Record<string, unknown>;
  switch (a.type) {
    case "HIGHLIGHT":
    case "OPEN_PRODUCT":
      return code(a.styleNo) && (a.colorCd === undefined || code(a.colorCd)) ? { type: a.type, styleNo: a.styleNo, colorCd: a.colorCd as string | undefined } : null;
    case "SELECT_COLOR":
      return code(a.styleNo) && code(a.colorCd) ? { type: a.type, styleNo: a.styleNo, colorCd: a.colorCd } : null;
    case "SELECT_SIZE":
      return code(a.styleNo) && int(a.skuId, Number.MAX_SAFE_INTEGER) ? { type: a.type, styleNo: a.styleNo, skuId: a.skuId } : null;
    case "ADD_TO_BAG":
      return int(a.skuId, Number.MAX_SAFE_INTEGER) && int(a.qty, 99) ? { type: a.type, skuId: a.skuId, qty: a.qty } : null;
    case "OPEN_BAG":
    case "OPEN_CHECKOUT":
      return { type: a.type };
    default:
      return null;
  }
}

/** 하나라도 모르는 동작이거나 담기가 둘 이상이면 답 전체의 동작을 쓰지 않는다: 일부만 하면 고객이 들은 말과 화면이 달라진다 */
export function readActions(raw: unknown): AiAction[] {
  if (!Array.isArray(raw) || raw.length > MAX_ACTIONS) return [];
  const out = raw.map(one);
  if (out.some((a) => a === null) || out.filter((a) => a!.type === "ADD_TO_BAG").length > 1) return [];
  return out as AiAction[];
}

/**
 * 동작을 실행해도 되는지 한 곳에서 정한다: 이 화면에서 방금 물은 질문의 답이고, 취소하지 않았고, 처음 한 번일 때만.
 * 새로고침해서 다시 읽은 답, 늦게 온 답, 다른 질문이 뒤에 있는 답은 글만 보이고 동작은 하지 않는다.
 */
export function createActionGate() {
  let armed: string | null = null;
  return {
    /** 질문을 보낼 때. 앞 질문의 답은 이때부터 동작하지 않는다 */
    arm: (turnKey: string) => void (armed = turnKey),
    /** 취소, "그만", 서랍 닫기, 로그아웃, 화면 이동 */
    disarm: () => void (armed = null),
    /** 끝난 답에서 동작을 꺼낸다. 한 번 꺼내면 같은 답에서 다시 나오지 않는다 */
    take(turnKey: string, run: AiRun | undefined): AiAction[] {
      if (armed !== turnKey || !run || !["SUCCEEDED", "PARTIALLY_SUCCEEDED", "FAILED", "CANCELED"].includes(run.status)) return [];
      armed = null;
      return run.status === "SUCCEEDED" ? readActions((run.answer as { actions?: unknown } | undefined)?.actions) : [];
    },
  };
}

type LiveSku = { purchasable?: boolean; perOrderLimitQty?: number };
/** 담기 직전에 상품 API로 다시 읽은 값으로 확인한다. 까닭이 있으면 담지 않고 고객에게 말한다 */
export function addProblem(sku: LiveSku | undefined, qty: number, inBag: number): "unavailable" | "limit" | null {
  if (!sku?.purchasable) return "unavailable";
  return inBag + qty > Math.min(99, sku.perOrderLimitQty || 99) ? "limit" : null;
}
