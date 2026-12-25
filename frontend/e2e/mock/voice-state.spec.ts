import { expect, test } from "@playwright/test";
import { voiceState, type VoiceState } from "../../admin/src/lib/meetingVoice";

// 회의의 상태 하나 (HACDS). 화면을 열지 않는다
test("상태는 언제나 하나이고, 답을 기다리는 동안에는 듣기도 읽기도 아니다", () => {
  const phases = ["idle", "checking", "listening", "confirm", "reading", "failed"] as const;
  for (const s of ["ready", "download", "unsupported", null] as const) for (const p of phases) {
    expect(voiceState(s, p, true, false)).toBe("sending");
    expect(voiceState(s, p, true, true)).toBe("waiting");
  }
  for (const p of phases) expect(voiceState("ready", p, false, true)).toBe(p as VoiceState);
  // 듣지 못하는 브라우저도 결과를 읽거나, 실패를 알릴 수 있다
  expect(voiceState("unsupported", "reading", false, true)).toBe("reading");
  expect(voiceState("unsupported", "idle", false, true)).toBe("unsupported");
  expect(voiceState("download", "idle", false, true)).toBe("download");
  // 아직 묻지 않은 브라우저는 대기다. 말하기를 처음 누를 때 확인한다
  expect(voiceState(null, "idle", false, true)).toBe("idle");
  expect(voiceState(null, "checking", false, true)).toBe("checking");
});
