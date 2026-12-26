// 말로 에이전트를 부르는 법과 에이전트별 목소리 (HACDS 확장안). AI를 쓰지 않고 화면이 정해 둔 말만 알아듣는다.
// 부른 것은 보내기 전에 화면에 보이고 사람이 뗀다. 실제로 그 에이전트만 부르는 일은 서버가 한다(요청의 parts, 7번의 뒤)
import { VOICE_NAMES } from "./readAloud";

/** 정해 둔 부르는 이름. 소리가 비슷한 말을 짐작으로 더하지 않는다: 실제로 잘못 들은 것이 확인되면 더한다 */
const NAMES: [string, string[]][] = [
  ["PRICE_REVIEW", ["가격 심사", "가격 결재", "가격"]],
  ["SALES_ANALYST", ["매출 분석", "판매 분석", "매출"]],
  ["OPERATIONS_ASSISTANT", ["재고 운영", "재고", "운영", "출고"]],
  ["DAILY_CHECK_EXPLAINER", ["시스템 검증", "매일 검증", "검증"]],
];
const spaced = (s: string) => s.replace(/ /g, "\\s*");
/** 문장 맨 앞의 이름 + 부르는 말. "재고 에이전트,", "재고 담당에게", "가격 심사한테", "매출 분석 에이전트가 확인해 줘" */
const CALLS = NAMES.map(([cd, l]) => [cd, new RegExp(`^(?:${l.map(spaced).join("|")})(?:\\s*(?:에이전트|도우미)(?:님)?(?:\\s*(?:에게|한테|께|이|가|은|는|야))?(?=[\\s,.!?]|$)|\\s*담당자?(?:님)?(?:(?:에게|한테|께|이|가|은|는)(?=[\\s,])|(?=[,.!?]|$))|\\s*(?:에게|한테|께)(?=[\\s,]))[\\s,]*`)] as const);

/** 부른 에이전트. "재고가 이렇게 적은데"처럼 이름이 낱말로 쓰인 문장은 부른 것이 아니다. 둘을 함께 부르거나 분명하지 않으면 null */
export function calledAgent(text: string): string | null {
  const t = text.trim().replace(/·/g, " ");
  const hit = CALLS.find(([, re]) => re.test(t));
  if (!hit) return null;
  const rest = t.replace(hit[1], "");
  if (/^(?:하고|이?랑|와|과|및|그리고)\s/.test(rest) || CALLS.some(([cd, re]) => cd !== hit[0] && re.test(rest))) return null;
  return hit[0];
}

/**
 * 목소리. 기본은 진행자 하나(유나)이고, 에이전트의 목소리는 그 에이전트 하나에게만 물은 답을 읽을 때 쓴다.
 * 한 번의 읽기에서 목소리가 번갈아 나와 서로 이야기하는 것처럼 들리지 않게, 읽기 하나에 목소리 하나다.
 */
export type Voice = { names: string[]; tone?: { pitch: number; rate: number } };
export const HOST_VOICE: Voice = { names: VOICE_NAMES };
/** 맥에 들어 있는 한국어 목소리의 이름과, 그 목소리가 없을 때 진행자의 목소리를 바꿀 높낮이 */
export const AGENT_VOICE: Record<string, [string, number]> = {
  PRICE_REVIEW: ["Reed", 0.8], SALES_ANALYST: ["Flo", 1.3], OPERATIONS_ASSISTANT: ["Eddy", 0.9], DAILY_CHECK_EXPLAINER: ["Sandy", 1.15],
};
/** answered: 이번에 답한 에이전트. 하나일 때만 그 목소리이고, 둘 이상이거나 없으면 진행자 */
export function voiceOf(answered: string[], has: string[]): Voice {
  const v = answered.length === 1 ? AGENT_VOICE[answered[0]] : undefined;
  if (!v) return HOST_VOICE;
  return has.some((n) => n.includes(v[0])) ? { names: [v[0]] } : { names: VOICE_NAMES, tone: { pitch: v[1], rate: 1 } };
}
