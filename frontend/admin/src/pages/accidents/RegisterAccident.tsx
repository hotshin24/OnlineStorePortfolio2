import { useState } from "react";
import { useNavigate } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { ACCIDENT_DETECTION, ACCIDENT_TYPE, label, PICKUP_WAYBILL_STATUS, WAYBILL_STATUS } from "../../config/codes";
import { accidentItemName, accidentPath, at, CONTENT_MAX, fetchAccidentBox, registerAccident, useAccidentAction, type AccidentKind } from "../../lib/accidents";
import { errorText } from "../../lib/errors";
import { dateTime, num, won } from "../../lib/format";
import { AdminField, DateField, DateTimeField } from "./AccidentDialogs";
import { PastAccidents } from "./AccidentDetailPage";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

/** 출고·회수 상세의 박스 줄에 두는 단추. 보일지(쓰기 권한, 출발한 박스)는 그 화면이 정한다 */
export function RegisterAccidentButton({ kind, waybillId }: { kind: AccidentKind; waybillId: number }) {
  const [open, setOpen] = useState(false);
  return (
    <>
      <button type="button" className={styles.toolSmall} onClick={() => setOpen(true)}>사고 등록</button>
      {open && <RegisterDialog kind={kind} waybillId={waybillId} onClose={() => setOpen(false)} />}
    </>
  );
}

function RegisterDialog({ kind, waybillId, onClose }: { kind: AccidentKind; waybillId: number; onClose: () => void }) {
  const navigate = useNavigate();
  const { data, error } = useQuery({ queryKey: ["accidentBox", kind, waybillId], queryFn: () => fetchAccidentBox(kind, waybillId), gcTime: 0 });
  const [v, setV] = useState({ type: "", detection: "", detectedAt: "", content: "", admin: "", next: "", recovered: "" });
  const [checked, setChecked] = useState(false);
  const set = (k: keyof typeof v) => (x: string) => setV((o) => ({ ...o, [k]: x }));
  const paid = (data?.accidents ?? []).reduce((s, a) => s + (a.compensationReceivedAmt ?? 0), 0);
  const m = useAccidentAction(
    () => registerAccident(kind, {
      waybillId, type: v.type, detection: v.detection, detectedAt: at(v.detectedAt), description: v.content.trim() || null, responsibleAdminId: v.admin ? Number(v.admin) : null,
      nextFollowupAt: v.next ? at(v.next) : null, recoveredDt: v.type === "MISDELIVERY" && v.recovered ? v.recovered : null, pastChecked: checked,
    }),
    (r) => navigate(accidentPath(kind, r.accidentId)),
  );
  const ok = !!data && v.type !== "" && v.detection !== "" && v.detectedAt !== "" && (paid === 0 || checked);
  return (
    <FormDialog id="accident-register" title="배송 사고 등록" okText="등록" ok={ok} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)} wide>
      {error && !data && <p className={form.alert} role="alert">박스를 읽지 못했습니다. {errorText(error)}</p>}
      {!data && !error && <Loading />}
      {data && (
        <>
          <InfoList rows={[
            ["송장번호", data.box.trackingNo ?? "-"], ["박스 상태", label(kind === "shipment" ? WAYBILL_STATUS : PICKUP_WAYBILL_STATUS, data.box.statusCd)],
            ["도착", dateTime(data.box.deliveredAt)], ["신고 가액", won(data.box.declaredValueAmt)], ["상품", data.lines.map((l) => <div key={l.requestItemId}>{accidentItemName(l)} · {num(l.qty)}개</div>)],
          ]} />
          {data.accidents.length > 0 && <PastAccidents kind={kind} list={data.accidents} />}
          {paid > 0 && (
            <>
              <p className={form.alert} role="alert">이미 {won(paid)}을 배상받은 박스입니다. 지난 사고를 먼저 확인하세요.</p>
              <label className={form.check}><input type="checkbox" checked={checked} onChange={(e) => setChecked(e.target.checked)} />지난 사고를 확인했습니다</label>
            </>
          )}
          <SelectField label="유형 (필수)" value={v.type} onChange={set("type")} list={ACCIDENT_TYPE} empty="고르세요" />
          {v.type === "MISDELIVERY" && <DateField label="되찾아 받을 곳에 도착한 날 (모르면 비움)" value={v.recovered} onChange={set("recovered")} />}
          <SelectField label="발견 방법 (필수)" value={v.detection} onChange={set("detection")} list={kind === "shipment" ? ACCIDENT_DETECTION.filter(([c]) => c !== "RETURN_INSPECTION") : ACCIDENT_DETECTION} empty="고르세요" />
          <DateTimeField label="발견 일시 (필수)" value={v.detectedAt} onChange={set("detectedAt")} />
          <AdminField kind={kind} value={v.admin} onChange={set("admin")} />
          <DateTimeField label="다음 확인" value={v.next} onChange={set("next")} />
          <MemoField label="내용" value={v.content} onChange={set("content")} maxLength={CONTENT_MAX} />
          <p className={form.small}>고객의 이름과 연락처는 적지 마세요.</p>
        </>
      )}
    </FormDialog>
  );
}
