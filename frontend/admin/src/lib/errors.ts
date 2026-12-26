import { isApiError } from "./api";

// 처리 실패 문구 (관리자 02): 행 버전 충돌은 다시 불러왔다는 안내, 나머지는 서버 설명(detail)
export function errorText(e: unknown): string {
  if (!isApiError(e)) return "서버에 연결할 수 없습니다. 잠시 뒤 다시 시도하세요.";
  if (e.status === 403) return "이 작업을 할 권한이 없습니다. 계정·권한 관리자에게 권한을 요청하세요.";
  if (e.code === "ROW_VERSION_CONFLICT") return "다른 사람이 먼저 바꿨습니다. 최신 내용을 다시 불러왔으니 확인 뒤 다시 하세요.";
  if (e.code === "REFUND_AMOUNT_CHANGED") return "환불 금액이 그 사이 바뀌어 저장하지 않았습니다. 처음부터 다시 확인하세요.";
  return e.detail ?? "처리하지 못했습니다.";
}

/** 처음 본 값으로만 보내는 창의 오류 문구: 같은 창에서 다시 눌러도 받지 않으므로 서버가 준 안내(닫고 확인)를 그대로 보인다 */
export function seenErrorText(e: unknown): string {
  return isApiError(e) && e.code === "ROW_VERSION_CONFLICT" ? `${e.detail ?? "이미 처리됐을 수 있습니다."} 이 창을 닫고 확인한 뒤 다시 여세요.` : errorText(e);
}
