import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { adminCall, isApiError } from "../../lib/api";
import { dateTime } from "../../lib/format";
import { errorText } from "../../lib/errors";
import { Dialog } from "../../components/ui/Dialog";
import { Pagination } from "../../components/ui/Pagination";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

type Usage = { id: number; rowVersion: number; status: string; channel: string; placement: string; imageUrl: string | null; actions: string[]; [key: string]: unknown };
type Page = { items: Usage[]; totalCnt: number };
const base = "/api/admin/media-usages";
const fail = (e: unknown) => isApiError(e) && e.status === 403 ? "권한 또는 담당 브랜드 범위가 없습니다." : isApiError(e) && e.status === 409 ? "다른 작업으로 기록이 바뀌었습니다. 최신 상세를 확인하고 다시 시도하세요." : errorText(e);
const labels: Record<string, string> = { id: "기록 번호", source: "사진 원천", mediaId: "사진 번호", styleId: "상품 번호", styleNo: "상품 코드", styleName: "상품명", purpose: "용도", channel: "게시처", placement: "게시 자리", campaignId: "캠페인 번호", campaignName: "캠페인", rightsScope: "계약 이용 범위", rightsStartAt: "계약 시작", rightsEndAt: "계약 끝", usableUntil: "사용 가능 기한", status: "상태", plannedStartAt: "게시 예정", plannedEndAt: "내림 예정", postedAt: "게시 시각", takedownRequestedAt: "내림 요청 시각", takedownReason: "내림 사유", takenDownAt: "내림 시각", takenDownConfirmedBy: "내림 확인자", takenDownEvidence: "내림 확인 근거", postId: "게시물 번호", postUrl: "게시물 주소", landingUrl: "연결 주소", caption: "게시 문구", registeredBy: "등록자", rowVersion: "기록 버전", expired: "기한 경과" };
const statuses: Record<string, string> = { PLANNED: "게시 예정", POSTED: "게시 중", TAKEDOWN_REQUESTED: "내림 요청", ENDED: "내림 완료", CANCELED: "취소" };
const choices = {
  purpose: [["PAID_AD", "유료 광고"], ["OWNED_SNS", "자사 SNS"], ["CRM_MESSAGE", "고객 메시지"], ["EXTERNAL_MEDIA", "외부 매체"]],
  channel: ["INSTAGRAM", "YOUTUBE", "KAKAO", "NAVER", "META_ADS", "GOOGLE_ADS", "OTHER"].map(x => [x, x]),
  placement: ["FEED", "STORY", "REELS", "BANNER", "SEARCH", "MESSAGE"].map(x => [x, x]),
  reason: [["SCHEDULE_END", "일정 종료"], ["WRONG_CONTENT", "잘못된 내용"], ["RIGHTS_WITHDRAWN", "권리 철회"], ["FILE_DEFECT", "파일 결함"], ["ALLOWED_PERIOD_END", "허용 기간 종료"]],
};
function displayValue(key: string, value: unknown): string {
  if (value == null) return ["rightsEndAt", "usableUntil"].includes(key) ? "기한 없음" : "미입력·미처리";
  const code = String(value);
  if (key === "status") return statuses[code] ?? code;
  if (key === "source") return ({ STYLE: "상품 사진", REVIEW: "고객 후기 사진" } as Record<string, string>)[code] ?? code;
  const options = key === "purpose" ? choices.purpose : key === "takedownReason" ? choices.reason : null;
  if (options) return options.find(([v]) => v === code)?.[1] ?? code;
  if (key.endsWith("At") || key === "usableUntil") return dateTime(value);
  return typeof value === "boolean" ? (value ? "예" : "아니요") : code;
}
export function ExternalMediaPanel({ styleId, canWrite }: { styleId: number; canWrite: boolean }) {
  const [page, setPage] = useState(1);
  const [selected, setSelected] = useState<number | null>(null);
  const [mode, setMode] = useState<string | null>(null);
  const [busy, setBusy] = useState(false), [error, setError] = useState(""), [notice, setNotice] = useState("");
  const list = useQuery({ queryKey: ["media-usages", styleId, page], queryFn: () => adminCall<Page>(`${base}?styleId=${styleId}&page=${page - 1}&size=20`) });
  const detail = useQuery({ queryKey: ["media-usage", selected], queryFn: () => adminCall<Usage>(`${base}/${selected}`), enabled: selected !== null });
  const row = detail.data;
  const submit = async (e: React.FormEvent<HTMLFormElement>) => {
    e.preventDefault(); if (busy) return;
    const fields = Object.fromEntries(new FormData(e.currentTarget).entries());
    const body: Record<string, unknown> = { ...fields };
    for (const k of Object.keys(body)) if (body[k] === "") body[k] = null;
    if (mode === "create") { body[String(fields.source) === "REVIEW" ? "reviewMediaId" : "styleMediaId"] = Number(fields.mediaId); delete body.mediaId; delete body.source; }
    else body.rowVersion = row?.rowVersion;
    setBusy(true); setError("");
    try {
      await adminCall(base + (mode === "create" ? "" : `/${selected}/${mode}`), { method: "POST", body: JSON.stringify(body) });
      setMode(null); setNotice("외부 게시 사진 기록을 저장했습니다."); await list.refetch(); if (selected) await detail.refetch();
    } catch (err) { setError(fail(err)); if (isApiError(err) && err.status === 409) { setMode(null); await detail.refetch(); await list.refetch(); } }
    finally { setBusy(false); }
  };
  const input = (name: string, label: string, type = "text", required = false) => <label className={form.field} key={name}>{label}<input className={form.control} name={name} type={type} required={required} /></label>;
  const select = (name: keyof typeof choices, label: string) => <label className={form.field}>{label}<select className={form.control} name={name}>{choices[name].map(([v,l]) => <option key={v} value={v}>{l}</option>)}</select></label>;
  return <section className={styles.block} aria-label="외부 게시 사진"><h2>외부 게시 사진</h2>
    {canWrite ? <button onClick={() => { setMode("create"); setError(""); }}>게시처 등록</button> : <p>쓰기 권한이 없어 조회만 할 수 있습니다.</p>}
    <button onClick={() => { void list.refetch(); if (selected) void detail.refetch(); }}>게시 기록 새로고침</button>
    {notice && <p role="status">{notice}</p>}{error && <p role="alert" className={form.alert}>{error}</p>}
    {list.isPending && <p>불러오는 중…</p>}{list.isError && <p role="alert">{fail(list.error)}</p>}
    {list.data && <><div className={table.wrap}><table className={table.table}><thead><tr><th>번호</th><th>게시처</th><th>상태</th></tr></thead><tbody>
      {!list.data.items.length && <tr><td colSpan={3}>등록된 외부 게시 사진이 없습니다.</td></tr>}
      {list.data.items.map(r => <tr key={r.id}><td><button onClick={() => { setSelected(r.id); setMode(null); setError(""); }}>게시 상세 #{r.id}</button></td><td>{r.channel} · {r.placement}</td><td>{statuses[r.status] ?? r.status}</td></tr>)}
    </tbody></table></div><Pagination page={page} size={20} sizes={[20]} total={list.data.totalCnt} onPage={setPage} onSize={() => {}} /></>}
    {selected && <><h3>외부 게시 사진 상세 #{selected}</h3>{detail.isPending && <p>불러오는 중…</p>}{detail.isError && <p role="alert">{fail(detail.error)}</p>}
      {row && <><dl className={table.dl}>{Object.entries(row).filter(([k]) => !["actions", "imageUrl"].includes(k)).map(([k,v]) => <div key={k}><dt>{labels[k] ?? k}</dt><dd>{displayValue(k, v)}</dd></div>)}</dl>
        {canWrite && [["POST", "post", "게시 기록"], ["REQUEST_TAKEDOWN", "takedown-request", "내림 요청"], ["CONFIRM_TAKEN_DOWN", "taken-down", "내림 확인"]].map(([a,m,l]) => row.actions.includes(a) && <button key={a} onClick={() => { setMode(m); setError(""); }}>{l}</button>)}
      </>}
    </>}
    <Dialog open={mode !== null} title={mode === "create" ? "게시처 등록" : mode === "post" ? "게시 기록" : mode === "taken-down" ? "내림 확인" : "내림 요청"} onClose={() => { if (!busy) setMode(null); }} actions={<><button disabled={busy} onClick={() => setMode(null)}>취소</button><button form="external-media-form" disabled={busy} type="submit">저장</button></>}>
      <form id="external-media-form" onSubmit={submit} className={styles.dialogForm}>
      {mode === "create" && <><label className={form.field}>사진 원천<select name="source"><option value="STYLE">상품 사진</option><option value="REVIEW">고객 후기 사진</option></select></label>{input("mediaId", "사진 번호", "number", true)}{select("purpose", "용도")}{select("channel", "게시처")}{select("placement", "게시 자리")}{input("rightsScope", "계약 이용 범위", "text", true)}{input("rightsStartAt", "계약 시작", "datetime-local", true)}{input("rightsEndAt", "계약 끝 (없으면 기한 없음)", "datetime-local")}{input("plannedStartAt", "게시 예정", "datetime-local", true)}{input("plannedEndAt", "내림 예정", "datetime-local")}{input("landingUrl", "연결 주소", "url")}{input("caption", "게시 문구")}</>}
      {mode === "post" && <>{input("postedAt", "게시 시각", "datetime-local", true)}{input("postId", "게시물 번호")}{input("postUrl", "게시물 주소", "url")}</>}
      {(mode === "takedown-request" || mode === "taken-down") && select("reason", "내림 사유")}
      {mode === "taken-down" && <>{input("takenDownAt", "내린 시각", "datetime-local", true)}{input("evidence", "내림 확인 근거", "text", true)}</>}
      <p>실제 외부 매체 게시·삭제는 직접 수행한 뒤 기록하세요. 고객 후기 사진은 유효한 마케팅 동의가 필요합니다.</p>
      {error && <p role="alert">{error}</p>}
      </form>
    </Dialog>
  </section>;
}
