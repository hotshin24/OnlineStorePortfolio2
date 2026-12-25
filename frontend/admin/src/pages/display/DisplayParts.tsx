import { useEffect, useState } from "react";
import { Link, useBlocker, useNavigate } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { DISPLAY_ITEM_KEY, DISPLAY_STATUS, label, PUBLISH_CHANGE_REASON, PUBLISH_END_REASON } from "../../config/codes";
import { actionOf } from "../../lib/actionView";
import { DISPLAY_PATH, deleteDisplay, displayCall, fetchVersions, useDisplayAction, type DisplayHead, type DisplayKind } from "../../lib/display";
import { errorText } from "../../lib/errors";
import { date, dateTime, num } from "../../lib/format";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import sec from "../../components/ui/FormSections.module.css";

// 기획전과 공지가 함께 쓰는 것 (22번, 태그 트리 10): 처리 단추와 창, 게시 이력, 상태 이력, 고객이 보는 것과 다를 때의 알림.
const itemNames = (keys: string[]) => keys.map((k) => label(DISPLAY_ITEM_KEY, k)).join(", ");
type Kind = "request-review" | "approve" | "reject" | "unschedule" | "emergency-hide" | "revoke" | "delete";
const BUTTONS: [string, Kind, string][] = [
  ["REQUEST_REVIEW", "request-review", "검수 요청"], ["APPROVE", "approve", "승인"], ["REJECT", "reject", "반려"], ["UNSCHEDULE", "unschedule", "예약 거두기"], ["EMERGENCY_HIDE", "emergency-hide", "긴급 숨김"], ["REVOKE", "revoke", "철회"], ["DELETE", "delete", "지우기"],
];

/** 고객이 보는 내용과 저장된 내용이 다를 때 (IM-1414 A: 달라진 항목을 보인다) */
export function DifferenceNotice({ d }: { d: DisplayHead }) {
  const diff = d.changedItems ?? [];
  if (!d.visible || (d.status === "PUBLISHED" && diff.length === 0)) return null;
  return <p className={form.alert}>고객은 앞에 승인한 내용을 보고 있습니다. 아래 내용은 승인해야 보입니다.{diff.length > 0 && ` 달라진 항목: ${itemNames(diff)}.`}</p>;
}

export function DisplayActions({ kind, id, name, code, d, onDone }: { kind: DisplayKind; id: string; name: string; code: string; d: DisplayHead; onDone: (text: string) => void }) {
  const [open, setOpen] = useState<Kind | null>(null);
  const edit = actionOf(d.actions, "EDIT");
  const shown = BUTTONS.map(([a, k, text]) => ({ k, text, ...actionOf(d.actions, a) })).filter((x) => x.shown);
  const props = { kind, id, name, code, d, onClose: () => setOpen(null), onDone: (t: string) => { setOpen(null); onDone(t); } };
  // 상태 때문에 꺼진 것은 단추만 끄고, 상태가 아닌 까닭(자기가 쓴 것, 30일 게시)은 글로도 적는다
  const notes = d.actions.filter((a) => !a.allowed && a.reason && !["NO_PERMISSION", "STATE"].includes(a.reason));
  return (
    <SectionCard title="처리" tools={<>
      {edit.shown && (edit.allowed ? <Link to={`${DISPLAY_PATH[kind]}/${id}/edit`} className={styles.toolSmall}>고치기</Link> : <button type="button" className={styles.toolSmall} disabled>고치기</button>)}
      {shown.map((x) => <button key={x.k} type="button" className={styles.toolSmall} disabled={!x.allowed} onClick={() => setOpen(x.k)}>{x.text}</button>)}
    </>}>
      {!edit.shown && shown.length === 0 && <p className={styles.muted}>처리할 권한이 없습니다.</p>}
      {notes.map((a) => <p key={a.action} className={form.small}>{BUTTONS.find(([n]) => n === a.action)?.[2]}: {a.message}</p>)}
      {d.status === "IN_REVIEW" && <p className={form.small}>검수를 기다리는 동안에는 고칠 수 없습니다. 반려한 뒤 고칩니다.</p>}
      {d.status === "SCHEDULED" && <p className={form.small}>예약한 것은 예약을 거둔 뒤 고칩니다. 다시 승인을 받아야 합니다.</p>}
      <InfoList rows={[
        ["상태", label(DISPLAY_STATUS, d.status)], ["고객에게", d.visible ? "보임" : "안 보임"], ["쓴 사람", `${d.writtenByName ?? "-"}${d.reviewRequestedAt ? ` · 검수 요청 ${dateTime(d.reviewRequestedAt)}` : ""}`],
        ["승인", d.approvedAt ? `${d.approvedByName ?? "-"} · ${dateTime(d.approvedAt)}` : "아직 없음"], ...(d.rejectionReason ? [["반려한 까닭", d.rejectionReason] as [string, string]] : []), ...(d.revocationReason ? [[d.status === "REVOKED" ? "철회한 까닭" : "숨긴 까닭", d.revocationReason] as [string, string]] : []),
      ]} />
      {open && <ActionDialog key={open} act={open} {...props} />}
    </SectionCard>
  );
}

function ActionDialog({ act, kind, id, name, code, d, onClose, onDone }: { act: Kind; kind: DisplayKind; id: string; name: string; code: string; d: DisplayHead; onClose: () => void; onDone: (text: string) => void }) {
  const navigate = useNavigate();
  // 창을 연 때의 판을 보낸다. 그사이 바뀌었으면 확인을 받은 뒤에만 다시 보낸다
  const [seen, setSeen] = useState(d.rowVersion);
  const [reason, setReason] = useState("");
  const [detail, setDetail] = useState("");
  const [typed, setTyped] = useState("");
  const [openedAt] = useState(() => Date.now());
  const started = new Date(d.startAt).getTime() <= openedAt;
  const stale = seen !== d.rowVersion;
  const needReason = act === "reject" || act === "emergency-hide" || act === "revoke";
  const again = act === "approve" && d.visible;   // 보이는 내용을 바꾸는 승인
  const text = BUTTONS.find(([, k]) => k === act)![2];
  const m = useDisplayAction<unknown>(() => {
    if (act === "delete") return deleteDisplay(kind, id, seen);
    if (act === "approve") return displayCall(kind, id, act, { publishReason: again ? reason : null, publishDetail: again ? detail.trim() || null : null, rowVersion: seen });
    return displayCall(kind, id, act, needReason ? { reason: reason.trim(), rowVersion: seen } : { rowVersion: seen });
  }, () => {
    if (act === "delete") return void navigate(DISPLAY_PATH[kind], { state: { notice: `${name}을(를) 지웠습니다.` } });
    onDone({ "request-review": "검수를 요청했습니다.", approve: "승인했습니다.", reject: "반려했습니다.", unschedule: "예약을 거뒀습니다. 고친 뒤 다시 검수를 요청하세요.", "emergency-hide": "고객 화면에서 숨겼습니다.", revoke: "철회했습니다." }[act]);
  });
  const ok = !stale && (!needReason || reason.trim() !== "") && (!again || (reason !== "" && (reason !== "ERROR_CORRECTION" || detail.trim() !== ""))) && (act !== "revoke" || typed.trim() === code);
  return (
    <FormDialog id={`display-${act}`} title={text} okText={act === "revoke" ? "되돌릴 수 없게 철회" : text} ok={ok} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>{name}</p>
      {stale && (
        <div className={form.alert} role="alert">
          <p>창을 연 사이 내용이나 상태가 바뀌었습니다({label(DISPLAY_STATUS, d.status)}). 창을 닫고 바뀐 내용을 확인하세요.</p>
          <button type="button" className={styles.toolSmall} onClick={() => setSeen(d.rowVersion)}>확인했습니다</button>
        </div>
      )}
      {act === "request-review" && <p className={form.small}>요청하면 고칠 수 없고, 다른 관리자가 승인해야 고객에게 보입니다.</p>}
      {act === "approve" && (
        <>
          <InfoList rows={[["시작", dateTime(d.startAt)], ["종료", d.endAt ? dateTime(d.endAt) : "정하지 않음"], ...(d.changedItems ? [["달라진 항목", d.changedItems.length > 0 ? itemNames(d.changedItems) : "없음"] as [string, string]] : [])]} />
          <p className={form.small}>{started ? "시작 시각이 지나 승인하면 바로 고객에게 보입니다." : "시작 시각이 되면 고객에게 보입니다."}</p>
          {again && <SelectField label="바꾼 까닭 (필수)" value={reason} onChange={setReason} list={PUBLISH_CHANGE_REASON.slice(0, 3)} empty="고르세요" />}
          {again && <MemoField label={reason === "ERROR_CORRECTION" ? "바로잡은 내용 (필수)" : "바꾼 내용"} value={detail} onChange={setDetail} maxLength={167} />}
        </>
      )}
      {act === "emergency-hide" && <p className={form.alert}>{kind === "home-pages" ? "바로 숨기고, 앞에 승인한 판이 대신 보입니다. 그런 판이 없으면 고객은 앱에 정해 둔 기본 화면을 봅니다." : "바로 고객 화면에서 사라집니다."} 다시 보이려면 다른 관리자의 승인이 필요합니다.</p>}
      {act === "revoke" && <p className={form.alert}>철회하면 되돌릴 수 없습니다. 다시 보이려면 새로 만들어야 합니다.</p>}
      {act === "delete" && <p className={form.small}>한 번도 공개하지 않은 것만 지울 수 있습니다.</p>}
      {needReason && <MemoField label="까닭 (필수)" value={reason} onChange={setReason} maxLength={167} />}
      {act === "revoke" && <label className={form.field}><span>확인을 위해 {code}을(를) 쓰세요</span><input className={form.control} value={typed} autoComplete="off" onChange={(e) => setTyped(e.target.value)} /></label>}
    </FormDialog>
  );
}

/** 게시 이력과 상태 이력. 게시 이력은 펼칠 때 읽는다 */
export function DisplayHistory({ kind, id, d }: { kind: DisplayKind; id: string; d: DisplayHead }) {
  const [open, setOpen] = useState(false);
  const { data, error } = useQuery({ queryKey: ["displayVersions", kind, id], queryFn: () => fetchVersions(kind, id), enabled: open });
  return (
    <div className={sec.stack}>
      {kind !== "home-pages" && <details className={styles.card} onToggle={(e) => setOpen(e.currentTarget.open)}>
        <summary>고객에게 보인 내용의 이력</summary>
        {error ? <p className={form.alert} role="alert">{errorText(error)}</p> : !data ? open && <Loading /> : data.length === 0 ? <p className={styles.muted}>아직 공개한 적이 없습니다.</p> : (
          <div className={`${table.wrap} ${styles.gapTop}`} tabIndex={0} role="region" aria-label="게시 이력">
            <table className={table.table}>
              <thead><tr><th>판</th><th>보인 때</th><th>바꾼 까닭</th><th>바뀐 항목</th><th>쓴 사람 / 승인</th><th>끝난 까닭</th><th>보관</th></tr></thead>
              <tbody>{data.map((v) => (
                <tr key={v.version}>
                  <td>{v.version}</td>
                  <td className={table.nowrap}>{dateTime(v.startAt)}<div className={styles.muted}>~ {v.endAt ? dateTime(v.endAt) : "지금 보임"}</div></td>
                  <td>{label(PUBLISH_CHANGE_REASON, v.changeReason)}{v.changeDetail && <div className={styles.muted}>{v.changeDetail}</div>}</td>
                  <td>{v.changedItems && v.changedItems.length > 0 ? itemNames(v.changedItems) : "-"}</td>
                  <td className={table.nowrap}>{v.writtenByName ?? "-"} / {v.approvedByName ?? "-"}</td>
                  <td className={table.nowrap}>{v.endReason ? label(PUBLISH_END_REASON, v.endReason) : "-"}</td>
                  <td className={table.nowrap}>{v.retainUntilAt ? `${date(v.retainUntilAt)}까지` : "-"}</td>
                </tr>
              ))}</tbody>
            </table>
          </div>
        )}
      </details>}
      <details className={styles.card}>
        <summary>상태 이력 {num(d.history.length)}건</summary>
        <div className={`${table.wrap} ${styles.gapTop}`} tabIndex={0} role="region" aria-label="상태 이력">
          <table className={table.table}>
            <thead><tr><th>때</th><th>상태</th><th>누가</th></tr></thead>
            <tbody>{d.history.map((h, i) => <tr key={i}><td className={table.nowrap}>{dateTime(h.at)}</td><td>{h.beforeStatus ? `${label(DISPLAY_STATUS, h.beforeStatus)} → ` : ""}{label(DISPLAY_STATUS, h.afterStatus)}</td><td>{h.byName ?? "자동"}</td></tr>)}</tbody>
          </table>
        </div>
      </details>
    </div>
  );
}

/** 쓰던 것을 두고 떠날 때 한 번 묻는다. 저장한 뒤의 이동(state.saved)은 묻지 않는다 */
export function LeaveGuard({ dirty }: { dirty: boolean }) {
  const blocker = useBlocker(({ currentLocation, nextLocation }) => dirty && currentLocation.pathname !== nextLocation.pathname && !(nextLocation.state as { saved?: boolean } | null)?.saved);
  useEffect(() => {
    if (!dirty) return;
    const ask = (e: BeforeUnloadEvent) => e.preventDefault();
    window.addEventListener("beforeunload", ask);
    return () => window.removeEventListener("beforeunload", ask);
  }, [dirty]);
  if (blocker.state !== "blocked") return null;
  return (
    <FormDialog id="display-leave" title="저장하지 않고 나갈까요" okText="저장하지 않고 나가기" ok busy={false} error={null} onClose={() => blocker.reset()} onSubmit={() => blocker.proceed()}>
      <p className={styles.lead}>저장하지 않은 내용은 사라집니다. 취소하고 임시저장할 수 있습니다.</p>
    </FormDialog>
  );
}

/** 고치는 폼에서 남이 먼저 저장했을 때 */
export function MovedNotice({ to, onConfirm }: { to: string; onConfirm: () => void }) {
  return (
    <div className={form.alert} role="alert">
      <p>다른 관리자가 먼저 고쳤습니다. 내가 쓴 값은 그대로 있습니다. 저장하면 앞사람이 고친 내용이 사라질 수 있으니 <Link to={to} target="_blank">지금 저장된 내용</Link>을 먼저 확인하세요.</p>
      <button type="button" className={styles.toolSmall} onClick={onConfirm}>확인했고, 내가 쓴 값으로 저장하겠습니다</button>
    </div>
  );
}
