import { useQueryClient } from "@tanstack/react-query";

// 관리자 07 상품 처리 뒤 상세·목록을 다시 읽음 (성공·실패 모두, 행 버전 충돌이면 최신을 보여 준다)
export function useStyleRefresh() {
  const qc = useQueryClient();
  return () => {
    void qc.invalidateQueries({ queryKey: ["style"] });
    void qc.invalidateQueries({ queryKey: ["styles"] });
  };
}
