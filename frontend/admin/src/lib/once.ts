// 같은 저장 요청이 아직 끝나지 않았으면 새로 보내지 않고 그 결과를 함께 쓴다 (22번이 찾음, 12-25).
// 단추는 "처리 중"으로 바뀌는 다음 그리기 때에야 막혀서, 빠르게 두 번 누르면 그 사이의 두 번째 누름이 지나간다.
// 여기서 막는 것은 한 화면의 두 번 누르기뿐이다. 다른 탭과 다른 사람, 답을 못 받고 다시 보낸 요청은 서버의 요청 키와 행 버전이 막는다.
// 브라우저에서만 쓴다: 목록이 모듈에 하나라, Next 서버에서 부르면 여러 고객의 요청이 섞인다.
// 원본은 frontend/shared/once.ts이고 두 앱의 src/lib로 복사된다(scripts/sync-tokens.mjs). 복사본을 고치지 않는다.
const running = new Map<string, Promise<unknown>>();

/** who: 로그인한 사람이 바뀌면 다른 요청으로 본다 (고객 앱의 액세스 토큰) */
export function once<T>(path: string, init: RequestInit, send: () => Promise<T>, who = ""): Promise<T> {
  const method = (init.method ?? "GET").toUpperCase();
  const body = init.body ?? "";
  if (method === "GET" || typeof body !== "string") return send();   // 조회와 파일 올리기는 그대로
  const key = JSON.stringify([method, path, body, who]);
  const before = running.get(key);
  if (before) return before as Promise<T>;
  const now = send().finally(() => running.delete(key));
  running.set(key, now);
  return now;
}
