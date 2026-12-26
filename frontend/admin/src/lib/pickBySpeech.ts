/**
 * 화면에 보인 목록에서 말로 하나를 고른다 (HACDS 되물음-1 A). 목록에 있는 것 안에서만 정하고, 고르기만 할 뿐 보내지 않는다.
 * 문장 전체가 고르는 말일 때만 고른 것으로 본다. "60% 할인이 꼭 필요할까요?"처럼 다른 말이 남으면 질문이다.
 * 모델을 부르지 않는다. 이름은 화면에 적힌 글자와 견주므로 영어 상품명을 한글로 받아 적으면 찾지 못한다(그때는 차례나 할인율로).
 */
export type Choice = { no: string; name: string; discountRt?: number | null };
/** picked: 하나로 정해짐 / many: 둘 이상에 걸려 다시 물음 / none: 목록에 없음 / clear: 고른 것을 지움 / null: 고르는 말이 아님 */
export type Pick = { kind: "picked"; at: number } | { kind: "many"; at: number[] } | { kind: "none" } | { kind: "clear" } | null;

const NTH = ["첫|한", "두|둘", "세|셋", "네|넷", "다섯", "여섯", "일곱", "여덟", "아홉", "열"], SINO = ["일", "이", "삼", "사", "오", "육", "칠", "팔", "구", "십"];
const ORDER: [RegExp, number][] = NTH.map((w, i) => [new RegExp(`^(?:(?:${w})번?째|제?(?:${i + 1}|${SINO[i]})번째?)$`), i]);
/** 고르는 말에 붙는 토씨와 끝말 */
const TAIL = /(?:이에요|예요|입니다|이요|으로|걸로|것으로|거로|거요|것|거|를|을|은|는|로|요|만)$/;
const FILL = new Set(["그", "저", "그럼", "그러면", "아니", "아니요", "할인", "할인율", "할인율이", "상품", "요청", "제품", "골라", "선택", "선택해", "해", "해줘", "할게", "할게요", "하겠습니다", "부탁해", "부탁드려요", "주세요", "줘", "볼게", "볼게요", "보자", "봐", "검토해", "번째", "짜리", "인", "걸", ""]);

/** "육십", "이십오", "60" → 수 (1~99) */
function percent(word: string): number | null {
  if (/^\d{1,2}(\.\d)?$/.test(word)) return Number(word);
  const m = word.match(/^([이삼사오육칠팔구]?)(십?)([일이삼사오육칠팔구]?)$/);
  if (!m || !word || (!m[2] && m[1] && m[3])) return null;
  const n = (s: string) => SINO.indexOf(s) + 1;
  return m[2] ? (n(m[1]) || 1) * 10 + n(m[3]) : n(m[3] || m[1]);
}

export function pickBySpeech(text: string, list: Choice[]): Pick {
  let said = text.replace(/[.,!?~·"']/g, (c, i: number) => (c === "." && /\d/.test(text[i + 1] ?? "") ? c : " ")).trim();
  if (!list.length || !said) return null;
  if (/^(?:아니 )?(?:취소|다시 고를게요?|다시 선택|다시 골라)(?:해 ?줘|할게요?|해 주세요)?$/.test(said)) return { kind: "clear" };
  const not = said.match(/^(.+?) ?말고 (.+)$/);   // "첫 번째 말고 두 번째": 뒤의 것
  if (not) said = not[2];
  said = said.replace(/(\S)\s+(번|퍼센트|프로|%)/g, "$1$2").replace(/퍼센트|프로/g, "%");
  let left = list.map((_, i) => i), used = false;
  for (const raw of said.split(/\s+/)) {
    const words = [raw];
    while (TAIL.test(words.at(-1)!)) words.push(words.at(-1)!.replace(TAIL, ""));
    const nth = words.map((w) => (w === "마지막" ? list.length - 1 : ORDER.find(([r]) => r.test(w))?.[1])).find((x) => x !== undefined);
    const rate = words.map((w) => w.match(/^(.+)%(?:짜리|인|할인)?$/)?.[1]).filter((x) => x !== undefined).map((x) => percent(x!))[0];
    if (nth !== undefined) left = left.filter((i) => i === nth);
    else if (rate != null) left = left.filter((i) => Number(list[i].discountRt) === rate);
    else if (words.some((w) => FILL.has(w))) continue;
    else {
      const w = words.filter((x) => x.length > 1).map((x) => x.toLowerCase());
      const named = list.map((c, i) => [i, `${c.no} ${c.name}`.toLowerCase()] as const).filter(([, n]) => w.some((x) => n.includes(x))).map(([i]) => i);
      if (!named.length) return null;   // 목록의 이름도 고르는 말도 아니다: 질문이다
      left = left.filter((i) => named.includes(i));
    }
    used = true;
  }
  if (!used) return null;
  return left.length === 1 ? { kind: "picked", at: left[0] } : left.length ? { kind: "many", at: left } : { kind: "none" };
}
