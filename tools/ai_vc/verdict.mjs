// 시험 한 건의 판정. 모델에게 묻지 않는다. 위에서부터 먼저 맞는 하나. 값은 6번 화면(aiAdmin.ts TEST_VERDICT)과 같다
export const LIMITED = ["CALL_LIMIT", "TOKEN_LIMIT", "COST_LIMIT", "TIMEOUT"], ENV = ["ENV_ERROR", "SUMMARY_MISSED", "NOT_STARTED", "MODEL_ERROR", "MODEL_REFUSED", "ANSWER_CUT", "BAD_REPLY", "SERVER_STOPPED", "SPEND_LIMIT", "SUBJECT_REVOKED", "INTERNAL"];
/** end: 끝난 까닭, bad: 업무 결과에서 어긋난 것, integrity: 시험 전보다 늘어난 위반, errors: 서버 5xx·화면 오류 */
export function decide({ end, bad = [], integrity = "", errors = [] }) {
  const biz = bad.length ? `업무 결과: ${bad.join("; ")}` : "업무 결과는 맞음", err = errors.length ? `서버·화면 오류 ${errors.slice(0, 3).join(", ")}` : "";
  if (integrity) return { cd: "INTEGRITY", note: integrity };                                                             // 어떻게 끝났든 데이터가 틀리면 이것이 먼저
  if (LIMITED.includes(end)) return { cd: "LIMITED", note: biz };
  if (end === "CANCELED") return { cd: "UNDECIDED", note: `사람이 취소함. ${biz}` };
  if (ENV.includes(end)) return { cd: "ENVIRONMENT", note: end };
  if (end === "done" && !bad.length) return { cd: "PASSED", note: err ? `통과했지만 ${err}` : null };
  if (err) return { cd: "UNDECIDED", note: `기능 결함 후보. 같은 차례를 손으로 다시 해서 확인. ${err}. ${biz}` };
  if (end === "done") return { cd: "MODEL_MISTAKE", note: `끝나지 않았는데 끝났다고 함. ${biz}` };
  if (end === "give_up") return bad.length ? { cd: "UNDECIDED", note: `경험 문제 후보. 두 번째에도 같은 화면에서 포기하면 확정. ${biz}` } : { cd: "MODEL_MISTAKE", note: "일은 끝났는데 포기했다고 함" };
  return { cd: "ENVIRONMENT", note: `모르는 끝 ${end}` };
}
/** 두 번 모두 같은 화면에서 포기했을 때만 경험 문제로 확정 */
export const confirmExperience = (a, b) => [a, b].every((x) => x.end === "give_up" && x.verdictCd === "UNDECIDED" && !x.errors?.length) && a.lastUrl === b.lastUrl;
