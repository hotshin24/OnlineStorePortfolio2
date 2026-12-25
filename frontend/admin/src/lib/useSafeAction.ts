import { useRef } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { isApiError } from "./api";

/**
 * 처리 창의 저장 공통 (22번: 회수에서 만들고 상품평과 함께 씀).
 * 성공하면 keys를 다시 읽고 onDone. 409면 창은 연 채 최신 값을 다시 읽음(쓴 글은 창에 남고, 자동으로 다시 보내지 않음).
 */
export function useSafeAction<V, R = unknown>(keys: string[], fn: (v: V) => Promise<R>, onDone: (r: R) => void) {
  const qc = useQueryClient();
  const reload = () => keys.forEach((k) => qc.invalidateQueries({ queryKey: [k] }));
  // isPending은 다음 그리기 때 바뀌어, 빠르게 두 번 누르면 요청이 두 번 나간다. 누른 그 순간 잠근다
  const locked = useRef(false);
  const m = useMutation({
    mutationFn: fn,
    onSettled: () => {
      locked.current = false;
    },
    onSuccess: (r) => {
      reload();
      onDone(r);
    },
    onError: (e) => {
      // 409는 남이 먼저 바꾼 것, 5xx와 끊긴 연결은 됐는지 모르는 것이라 모두 최신 값을 보인다
      if (!isApiError(e) || e.status === 409 || e.status >= 500) reload();
    },
  });
  const mutate = (v: V) => {
    if (locked.current) return;
    locked.current = true;
    m.mutate(v);
  };
  return { mutate, isPending: m.isPending, error: m.error };
}
