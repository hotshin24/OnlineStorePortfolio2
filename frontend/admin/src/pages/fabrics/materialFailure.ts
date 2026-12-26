import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";

export const materialFailure = (e: unknown) => isApiError(e) && e.status === 403 ? "이 작업의 권한 또는 담당 브랜드 범위가 없습니다." : isApiError(e) && e.status === 409 ? `${e.detail ?? "다른 관리자가 먼저 바꿨습니다."} 창을 닫고 최신 내용을 확인하세요.` : errorText(e);
