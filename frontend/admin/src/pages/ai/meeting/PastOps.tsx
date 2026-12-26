import { useQuery } from "@tanstack/react-query";
import { useState } from "react";
import { Link } from "react-router";
import { faceOf, TEXT } from "../../../config/meetingText";
import { canOps, clock, fetchOpsRun, ms } from "../../../lib/opsCenter";
import { useMe } from "../../../lib/session";
import form from "../../../components/ui/Form.module.css";
import { OpsLanes } from "./OpsLanes";
import { Icon } from "./Stage";

/** 끝난 앞 회차의 실행 내역 (관제-1 A). 회차마다 자기 시작부터 잰 자기 시간축이라 다른 회차의 막대와 섞이지 않는다. 펼친 때만 읽는다 */
export function PastOps({ runNo, no, labels }: { runNo: string; no: number; labels: Map<string, string> }) {
  const { data: me } = useMe(), [open, setOpen] = useState(false);
  const q = useQuery({ queryKey: ["ops", "run", runNo], queryFn: () => fetchOpsRun(runNo), enabled: open && canOps(me) });
  if (!canOps(me)) return null;
  const v = q.data?.value;
  return (
    <details onToggle={(e) => setOpen(e.currentTarget.open)}>
      <summary>{TEXT.round(no)} 실행 내역</summary>
      {!v ? <p className={form.small} role="status">{q.error || q.data ? "실행 기록을 읽지 못했습니다. 기록이 없다는 뜻이 아닙니다." : "실행 기록을 읽고 있습니다."}</p> : (
        <section aria-label={`${TEXT.round(no)} 실행 내역`}>
          <p className={form.small}>{TEXT.round(no)} · {clock(v.run.startedAt ?? v.run.acceptedAt)} 시작 · 전체 {ms(v.run.durationMs)} · 모델 {v.total.modelCallCnt}번 · DB 조회 {v.total.toolCallCnt}번{v.run.fake && ` · ${TEXT.fakeOps}`} <Link className={form.textLink} to={`/ops-center/ai/${encodeURIComponent(runNo)}`}>{TEXT.opsOpen}</Link></p>
          <OpsLanes tree={v} readAt={q.data!.readAt ?? v.run.acceptedAt} labels={labels} icon={(cd) => <Icon name={faceOf(cd, "").icon} />} />
        </section>
      )}
    </details>
  );
}
