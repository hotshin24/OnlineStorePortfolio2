// 화면의 글을 소리로 읽는 법 (HACDS). 뜻과 값은 바꾸지 않고 읽는 법만 한글로 적는다: 숫자를 반올림하거나 줄이지 않고, 아는 모양이 아니면 그대로 둔다.
// 목소리마다 "10%p", "1,350,000원", "MW26FWSB103"을 다르게 읽거나 건너뛰어서 여기서 정한다.

/** 먼저 고를 한국어 목소리. 맥의 첫 목소리는 기계음이라 이름으로 고른다 */
export const VOICE_NAMES = ["Yuna", "유나"];

const DIGIT = ["영", "일", "이", "삼", "사", "오", "육", "칠", "팔", "구"];
const LETTER: Record<string, string> = { A: "에이", B: "비", C: "씨", D: "디", E: "이", F: "에프", G: "지", H: "에이치", I: "아이", J: "제이", K: "케이", L: "엘", M: "엠", N: "엔", O: "오", P: "피", Q: "큐", R: "알", S: "에스", T: "티", U: "유", V: "브이", W: "더블유", X: "엑스", Y: "와이", Z: "제트" };

/** 1350000 → 백삼십오만 */
export function sino(n: number): string {
  if (n === 0) return "영";
  let out = "";
  ["", "만", "억", "조"].forEach((big, i) => {
    const part = Math.floor(n / 10_000 ** i) % 10_000;
    if (!part) return;
    const four = ["", "십", "백", "천"].map((u, j) => { const d = Math.floor(part / 10 ** j) % 10; return d ? (d === 1 && j ? "" : DIGIT[d]) + u : ""; }).reverse().join("");
    out = (i === 1 && part === 1 && n < 20_000 ? "" : four) + big + (out && " ") + out;
  });
  return out;
}
const ONE = ["", "한", "두", "세", "네", "다섯", "여섯", "일곱", "여덟", "아홉"], TEN = ["", "열", "스물", "서른", "마흔", "쉰", "예순", "일흔", "여든", "아흔"];
/** 물건을 세는 말: 3장 → 세 장. 100부터는 한자어로 */
const native = (n: number) => (n < 1 || n > 99 ? sino(n) : n === 20 ? "스무" : TEN[Math.floor(n / 10)] + ONE[n % 10]);
/**
 * 저절로 읽을 때 뺄 말. 화면에는 그대로 있고, 회차마다 같거나 카드에 크게 보이는 것뿐이다.
 * 갈린 상품이 둘 이상이면 한 상품의 결론만 들리지 않게 그 수를 읽는다 (HX-48).
 * 실패나 부족을 알리는 말(교차 분석은 마치지 못했습니다, 자료를 읽지 못했습니다)은 여기에 넣지 않는다
 */
const SAID_ON_SCREEN = [/^[가-힣· ,]+의 답을 모았습니다\.$/, /^판단이 갈린 상품이 1개 있습니다\.$/, /^이번 답에는 상품끼리 견준 결과가 없습니다\.$/, /^최종 판단과 승인은 사람이 합니다\.$/, /^차이는 [\d,]+원입니다\.$/, /^승인할지는 관리자가 정합니다\.$/, /^판단에 필요한 사실을 다시 확인했습니다\.$/];

/**
 * 답이 오면 저절로 읽을 문장. 글을 바꾸거나 만들지 않고 화면의 문장에서 고르기만 한다. 한 덩어리의 말이 모두 빼도 되는 말일 때만 빼므로, 다른 말이 하나라도 섞이면 그 덩어리를 다 읽는다.
 * 처리해 달라는 말에 "승인은 하지 않았습니다."로 시작하는 답은 그 말과 다음 문장(누가 정하는지)만 읽는다. 모두 빠지면 다 읽는다. "전체 듣기"는 이 함수를 거치지 않는다
 */
export function toRead(lines: string[]): string[] {
  if (/^(승인|반려|결재|철회)[은는] 하지 않았습니다\.?$/.test(lines[0] ?? "")) return lines.slice(0, 2);
  const short = lines.filter((l) => !l.split(/(?<=\.)\s+/).every((x) => SAID_ON_SCREEN.some((r) => r.test(x))));
  return short.length ? short : lines;
}

const num = (s: string) => Number(s.replace(/,/g, ""));
const number = (s: string) => { const [whole, part] = s.split("."); return sino(num(whole)) + (part ? ` 점 ${[...part].map((d) => DIGIT[+d]).join("")}` : ""); };
const spell = (s: string) => s.replace(/[A-Z]+|\d+/g, (x) => (/\d/.test(x) ? [...x].map((d) => (d === "0" ? "공" : DIGIT[+d])) : [...x].map((c) => LETTER[c])).join("") + " ").replace(/-/g, "").replace(/\s+/g, " ").trim();
const day = (m: string, d: string) => `${+m === 6 ? "유" : +m === 10 ? "시" : sino(+m)}월 ${sino(+d)}일`;
const N = "(\\d{1,3}(?:,\\d{3})+|\\d+)";

export function howToRead(text: string): string {
  return text
    .replace(/\b(\d{4})-(\d{2})-(\d{2})\b/g, (_, y: string, m: string, d: string) => `${sino(+y)}년 ${day(m, d)}`)
    .replace(/(\d{1,2})월 (\d{1,2})일/g, (_, m: string, d: string) => day(m, d))
    .replace(/\b(?=[A-Z-]*\d)(?=[\d-]*[A-Z])[A-Z\d]+(?:-[A-Z\d]+)*(?![a-z\d])/g, spell)   // 품번, 요청 번호
    .replace(/\s*~\s*((?:\S+년 )?(?:\S+월 )?\S*일)(?=[\s,.)]|$)/g, "부터 $1까지")
    .replace(/\s*~\s*(?=\S)/g, "부터 ")
    .replace(/[-−](?=\d)/g, "마이너스 ")
    .replace(/(\d[\d,]*(?:\.\d+)?)\s*%p/g, (_, n: string) => `${number(n)} 퍼센트포인트`)
    .replace(/(\d[\d,]*(?:\.\d+)?)\s*%/g, (_, n: string) => `${number(n)} 퍼센트`)
    .replace(new RegExp(`${N}(개월|개|가지|장|켤레|건|명|벌|시(?!간)|시간)`, "g"), (_, n: string, u: string) => (u === "개월" ? `${sino(num(n))} 개월` : num(n) === 0 ? `영 ${u}` : `${native(num(n))} ${u}`))
    .replace(new RegExp(`${N}([만억])`, "g"), (_, n: string, u: string) => sino(num(n)) + u)
    .replace(new RegExp(`${N}(원|위|일|분|초|년|주)`, "g"), (_, n: string, u: string) => sino(num(n)) + (u === "원" ? " 원" : u))
    .replace(/\d[\d,]*\.\d+/g, number)
    .replace(/\d{1,3}(?:,\d{3})+/g, (n) => sino(num(n)))
    .replace(/(\S)·(?=\S)/g, "$1 ")   // "재고·운영 에이전트"는 하나다. 띄운 가운뎃점만 끊어 읽는다
    .replace(/\s*·\s*/g, ", ")
    .replace(/\s\/\s/g, " ")
    .replace(/\s*\(([^()]*)\)/g, ", $1")
    .replace(/\s+/g, " ").trim();
}
