import { MEASUREMENT_BLOCKED, NAME_BLOCKED } from "./ai";
import type { AiError, AiRun } from "./aiRun";
import type { VoiceError } from "./voice";

// 음성 막대 안의 말 (#9, AI-261 B): 고객이 한국어로 말하므로 막대 안의 안내만 한국어다. 상품 이름과 쇼핑몰 화면은 영어 그대로
export const MIC_ERRORS: Record<VoiceError, string> = {
  denied: "마이크가 막혀 있어요. 브라우저 설정에서 허용하거나 아래에 글로 적어 주세요.",
  "no-mic": "마이크를 찾지 못했어요. 아래에 글로 적어 주세요.",
  "no-speech": "말소리가 들리지 않았어요. 다시 말하거나 아래에 글로 적어 주세요.",
  "not-understood": "말소리는 들렸지만 알아듣지 못했어요. 다시 말하거나 아래에 글로 적어 주세요.",
  failed: "음성 인식이 멈췄어요. 아래에 글로 적어 주세요.",
};

export function sendErrorKo(e: AiError): string {
  if (e.code === NAME_BLOCKED) return "이름은 빼고 적어 주세요. AI에 보내지 않았어요.";
  if (e.code === MEASUREMENT_BLOCKED) return "몸 치수가 들어 있는 것 같아 AI에 보내지 않았어요. 사이즈는 상품의 Find my size에서 견줘 보세요.";
  if (e.status === 401) return "로그인이 끝났어요. 다시 로그인해 주세요.";
  if (e.code === "AI_STATE_CHANGED") return "앞의 결과가 바뀌었어요. 다시 말해 주세요.";
  if (e.status === 403 || e.status === 404) return "이 답은 볼 수 없어요.";
  if (e.status === 409) return "요청이 오래되었어요. 다시 말해 주세요.";
  if (e.status === 429) return "지금 이용이 많거나 오늘 쓸 수 있는 횟수를 모두 썼어요. 잠시 뒤에 다시 해 주세요.";
  if (e.status === 503) return "지금은 도우미를 쓸 수 없어요. 화면에서 직접 고를 수 있어요.";
  if (e.status === 400) return "이 말은 보낼 수 없어요. 다르게 말해 주세요.";
  return "연결이 끊겼어요. 다시 시도해 주세요.";
}

const FAILURE: Record<string, string> = {
  QUEUE_TIMEOUT: "지금 이용이 많아요. 잠시 뒤에 다시 해 주세요.",
  TIMEOUT: "너무 오래 걸려 멈췄어요. 다시 해 주세요.",
  MODEL_REFUSED: "도와드릴 수 없는 요청이에요.",
  MODEL_ERROR: "지금은 도우미를 쓸 수 없어요.",
  SPEND_LIMIT: "지금은 도우미를 쓸 수 없어요.",
  SUBJECT_REVOKED: "다시 로그인해 주세요.",
};
export const failureKo = (code?: string) => FAILURE[code ?? ""] ?? (code && /LIMIT|ANSWER_CUT/.test(code) ? "한 번에 하나씩 말해 주세요." : "답을 준비하지 못했어요. 다시 해 주세요.");

export function progressKo(run: AiRun | undefined, canceling?: boolean): string {
  if (canceling) return "멈추는 중이에요…";
  if (!run) return "보내는 중이에요…";
  if (run.status === "ACCEPTED") return "차례를 기다리고 있어요…";
  return run.progress?.toolCallCnt ? "상품을 확인하고 있어요…" : "생각하고 있어요…";
}
