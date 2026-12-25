/** 상품 검색 (IM-1575 조건부 B). 빌드할 때 NEXT_PUBLIC_SEARCH=on일 때만 단추와 쪽이 보인다 */
export const SEARCH_ENABLED = process.env.NEXT_PUBLIC_SEARCH === "on";
export const SEARCH_MAX_LENGTH = 50;
/** 적는 동안 미리 보이는 상품 수와, 글자를 멈춘 뒤 서버를 부르기까지 */
export const PREVIEW_COUNT = 5;
export const PREVIEW_WAIT_MS = 300;
export const SEARCH_WORDS_MAX = 10;
