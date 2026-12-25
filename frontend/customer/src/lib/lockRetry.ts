// 요청이 몰려 서버가 처리하지 못한 409 (IM-974 A): 아무것도 저장되지 않았으니 같은 것을 다시 눌러도 된다. 저장하는 모든 자리가 같은 문구를 쓴다 (STB-37)
export const LOCK_RETRY = "LOCK_CONFLICT_RETRY";
export const LOCK_RETRY_TEXT = "We're handling a lot of orders right now. Please try again in a moment.";

/** 그 밖의 오류 문구. 잠금 충돌이면 잠시 뒤 다시 하라고 알린다 */
export const orLockText = (code: string | undefined, text: string) => (code === LOCK_RETRY ? LOCK_RETRY_TEXT : text);
