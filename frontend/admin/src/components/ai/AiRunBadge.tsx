import { AI_FAILURE, AI_RUN_STATUS } from "../../lib/aiAdmin";
import { label } from "../../config/codes";
import table from "../ui/Table.module.css";

/** 실행 상태와 실패 사유, 테스트 모델 표시. 테스트 모델 결과가 실제 성공으로 읽히지 않게 늘 함께 보인다 */
export function AiRunBadge({ status, failure, fake }: { status: string; failure?: { code?: string } | null; fake: boolean }) {
  return (
    <>
      <span className={status === "FAILED" ? table.badgeStrong : table.badge}>{label(AI_RUN_STATUS, status)}</span>
      {failure?.code && <span>{label(AI_FAILURE, failure.code)} </span>}
      {fake && <span className={table.badge}>테스트 모델 (외부 AI 아님)</span>}
    </>
  );
}
