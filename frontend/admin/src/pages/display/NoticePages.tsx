import { useState, type FormEvent } from "react";
import { Link, useLocation, useNavigate, useParams } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { InfoList } from "../../components/ui/InfoList";
import { Loading, LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { SectionCard } from "../../components/ui/SectionCard";
import { DISPLAY_STATUS, label, NOTICE_TYPE } from "../../config/codes";
import { actionOf } from "../../lib/actionView";
import { isApiError } from "../../lib/api";
import { fetchDisplay, fetchDisplays, saveDisplay, timeText, useDisplayAction, type Notice, type NoticeRow } from "../../lib/display";
import { errorText } from "../../lib/errors";
import { dateTime, num, shortDateTime } from "../../lib/format";
import { toServerTime } from "../../lib/prices";
import { can, useMe } from "../../lib/session";
import { useSearchForm } from "../../lib/useSearchForm";
import { DifferenceNotice, DisplayActions, DisplayHistory, MovedNotice } from "./DisplayParts";
import form from "../../components/ui/Form.module.css";
import sec from "../../components/ui/FormSections.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Display.module.css";

// 공지 목록·상세·쓰기 (22번, 태그 트리 10 2-4). 본문은 HTML이 아니라 글자 그대로다.
const KEYS = ["status", "type", "keyword", "page", "size"] as const;
const HEADS = ["제목", "유형", "상태", "고객에게", "게시 기간", "쓴 사람", "고친 때"];
const BREACH = "PII_BREACH";

export function NoticeListPage() {
  const { data: me } = useMe();
  const notice = (useLocation().state as { notice?: string } | null)?.notice;
  const { draft, query, set, go, submit, reset } = useSearchForm(KEYS, () => ({}));
  const { data, error, isFetching, refetch } = useQuery({ queryKey: ["displays", "notices", query.toString()], queryFn: () => fetchDisplays<NoticeRow>("notices", query), placeholderData: keepPreviousData });
  return (
    <>
      <div className={styles.countRow}>
        <h1 className={styles.title}>공지</h1>
        {can(me, "PRM_NOTICE", "WRITE") && <Link to="/notices/new" className={styles.search}>새 공지</Link>}
      </div>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      <form className={styles.filters} onSubmit={submit(refetch)} aria-label="공지 검색">
        <div className={styles.filterRow}>
          <SelectField label="상태" value={draft.status} onChange={(v) => set("status", v)} list={DISPLAY_STATUS} empty="전체" />
          <SelectField label="유형" value={draft.type} onChange={(v) => set("type", v)} list={NOTICE_TYPE} empty="전체" />
          <label className={form.field}><span>제목</span><input className={form.control} value={draft.keyword} autoComplete="off" onChange={(e) => set("keyword", e.target.value)} /></label>
          <div className={styles.buttons}>
            <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
            <button type="button" className={styles.reset} onClick={reset}>초기화</button>
          </div>
        </div>
      </form>
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      <section aria-label="공지 결과" aria-busy={isFetching}>
        {data && <p className={styles.count}>목록 <b>{num(data.totalCnt)}</b>건</p>}
        <div className={table.wrap} tabIndex={0} role="region" aria-label="공지 목록">
          <table className={table.table}>
            <thead><tr>{HEADS.map((h) => <th key={h}>{h}</th>)}</tr></thead>
            <tbody>
              {!data && !error && <LoadingRow cols={HEADS.length} />}
              {data?.items.length === 0 && <tr><td colSpan={HEADS.length} className={table.empty}>조건에 맞는 공지가 없습니다.</td></tr>}
              {data?.items.map((r) => (
                <tr key={r.noticeId}>
                  <td><Link to={`/notices/${r.noticeId}`}>{r.title}</Link>{r.topFixed && <> <span className={table.badge}>고정</span></>}</td>
                  <td className={table.nowrap}>{label(NOTICE_TYPE, r.type)}</td>
                  <td className={table.nowrap}><span className={r.status === "IN_REVIEW" ? table.badgeStrong : table.badge}>{label(DISPLAY_STATUS, r.status)}</span></td>
                  <td className={table.nowrap}>{r.visible ? "보임" : "안 보임"}{r.visible && r.status !== "PUBLISHED" && <div className={styles.muted}>앞에 승인한 내용</div>}</td>
                  <td className={table.nowrap}>{shortDateTime(r.startAt)}<div className={styles.muted}>~ {r.endAt ? shortDateTime(r.endAt) : "정하지 않음"}</div></td>
                  <td className={table.nowrap}>{r.writtenByName ?? "-"}</td>
                  <td className={table.nowrap}>{shortDateTime(r.updatedAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(x) => go({ page: String(x) })} onSize={(s) => go({ size: String(s), page: "" })} />}
      </section>
    </>
  );
}

const useNotice = (id: string) => useQuery({ queryKey: ["display", "notices", id], queryFn: () => fetchDisplay<Notice>("notices", id) });

export function NoticeDetailPage() {
  const { id = "" } = useParams();
  const passed = (useLocation().state as { notice?: string } | null)?.notice ?? "";
  const [notice, setNotice] = useState(passed);
  const { data: d, error } = useNotice(id);
  const back = <Link to="/notices" className={styles.back}>← 공지 목록</Link>;
  if (!d) return <>{back}<h1 className={styles.title}>공지</h1>{error ? <p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "공지를 찾을 수 없습니다." : errorText(error)}</p> : <Loading />}</>;
  return (
    <>
      {back}
      <h1 className={styles.title}>{d.title} <span className={table.badge}>{label(DISPLAY_STATUS, d.status)}</span></h1>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      <DifferenceNotice d={d} />
      <div className={sec.stack}>
        <DisplayActions kind="notices" id={id} name={d.title} code={`공지 ${id}`} d={d} onDone={setNotice} />
        <SectionCard title="내용"><p className={own.text}>{d.body}</p></SectionCard>
        <SectionCard title="게시">
          <InfoList rows={[["유형", label(NOTICE_TYPE, d.type)], ...(d.incidentNo ? [["사고 번호", d.incidentNo] as [string, string]] : []), ["게시 기간", `${dateTime(d.startAt)} ~ ${d.endAt ? dateTime(d.endAt) : "정하지 않음"}`], ["맨 위 고정", d.topFixed ? "고정" : "안 함"]]} />
        </SectionCard>
        <DisplayHistory kind="notices" id={id} d={d} />
      </div>
    </>
  );
}

type F = { type: string; title: string; body: string; topFixed: boolean; startAt: string; endAt: string; incidentNo: string };

export function NoticeNewPage() {
  return <NoticeForm title="새 공지" back="/notices" start={{ type: "GENERAL", title: "", body: "", topFixed: false, startAt: "", endAt: "", incidentNo: "" }} />;
}

export function NoticeEditPage() {
  const { id = "" } = useParams();
  const { data: d, error } = useNotice(id);
  const back = `/notices/${id}`;
  if (!d) return <><Link to={back} className={styles.back}>← 공지</Link><h1 className={styles.title}>공지 고치기</h1>{error ? <p className={form.alert} role="alert">{errorText(error)}</p> : <Loading />}</>;
  return <NoticeForm key={id} title="공지 고치기" back={back} saved={d} start={{ type: d.type, title: d.title, body: d.body, topFixed: d.topFixed, startAt: timeText(d.startAt), endAt: timeText(d.endAt), incidentNo: d.incidentNo ?? "" }} />;
}

function NoticeForm({ title, back, start, saved }: { title: string; back: string; start: F; saved?: Notice }) {
  const navigate = useNavigate();
  const [f, setF] = useState(start);
  const [ver, setVer] = useState(saved?.rowVersion ?? null);
  const [open] = useState(() => !saved || actionOf(saved.actions, "EDIT").allowed);
  const put = (x: Partial<F>) => setF((o) => ({ ...o, ...x }));
  const breach = f.type === BREACH;
  const save = useDisplayAction(() => saveDisplay<Notice>("notices", saved ? String(saved.noticeId) : null, {
    rowVersion: ver, type: f.type, title: f.title.trim(), body: f.body, topFixed: breach || f.topFixed, startAt: toServerTime(f.startAt), endAt: f.endAt ? toServerTime(f.endAt) : null, incidentNo: breach ? f.incidentNo.trim() : null,
  }), (r) => navigate(`/notices/${r.noticeId}`, { state: { notice: r.status === "IN_REVIEW" ? "저장했습니다. 검수를 기다리며, 승인할 때까지 고객은 앞 내용을 봅니다." : "저장했습니다. 검수를 요청해야 고객에게 보일 수 있습니다." } }));
  if (!open) return <><Link to={back} className={styles.back}>← 공지</Link><h1 className={styles.title}>{title}</h1><p className={form.notice}>지금 상태에서는 고칠 수 없거나 고칠 권한이 없습니다.</p></>;
  const changed = !!saved && saved.rowVersion !== ver;
  const missing = [f.title.trim() === "" && "제목", f.body.trim() === "" && "본문", !f.startAt && "게시 시작", breach && !f.endAt && "게시 종료", breach && !/^PIB\d{8}-\d{2}$/.test(f.incidentNo.trim()) && "사고 번호"].filter(Boolean);
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (missing.length === 0 && !changed) save.mutate(undefined);
  };
  return (
    <>
      <Link to={back} className={styles.back}>← {saved ? "공지" : "공지 목록"}</Link>
      <h1 className={styles.title}>{title}</h1>
      {saved?.status === "PUBLISHED" && <p className={form.notice}>저장하면 바로 검수 대기가 됩니다. 승인할 때까지 고객은 지금 내용을 봅니다.</p>}
      <form className={sec.stack} onSubmit={submit}>
        <fieldset className={sec.section}>
          <legend>내용</legend>
          <div className={sec.row}>
            <SelectField label="유형" value={f.type} onChange={(v) => put({ type: v })} list={NOTICE_TYPE} disabled={!!saved} />
            {breach && <label className={form.field}><span>사고 번호 (필수, PIB로 시작)</span><input className={form.control} value={f.incidentNo} maxLength={14} autoComplete="off" onChange={(e) => put({ incidentNo: e.target.value })} /></label>}
            <label className={`${form.field} ${sec.wide}`}><span>제목 (필수)</span><input className={form.control} value={f.title} maxLength={100} autoComplete="off" onChange={(e) => put({ title: e.target.value })} /></label>
          </div>
          {breach && <p className={form.alert}>30일 이상 게시해야 하고, 그동안 숨기거나 철회할 수 없습니다. 틀렸으면 고쳐서 승인을 받습니다.</p>}
          <label className={`${form.field} ${own.body} ${styles.gapTop}`}><span>본문 (필수, 쓴 글자 그대로 보임)</span><textarea className={form.control} rows={14} value={f.body} maxLength={20000} onChange={(e) => put({ body: e.target.value })} /></label>
        </fieldset>
        <fieldset className={sec.section}>
          <legend>게시</legend>
          <div className={sec.row}>
            <label className={form.field}><span>게시 시작 (필수)</span><input type="datetime-local" className={form.control} value={f.startAt} disabled={!!saved?.visible} onChange={(e) => put({ startAt: e.target.value })} /></label>
            <label className={form.field}><span>{breach ? "게시 종료 (필수, 시작 30일 뒤부터)" : "게시 종료 (비우면 정하지 않음)"}</span><input type="datetime-local" className={form.control} value={f.endAt} onChange={(e) => put({ endAt: e.target.value })} /></label>
            <label className={form.check}><input type="checkbox" checked={breach || f.topFixed} disabled={breach} onChange={(e) => put({ topFixed: e.target.checked })} />맨 위에 고정</label>
          </div>
          {saved?.visible && <p className={form.small}>고객에게 보이는 동안에는 시작 시각을 바꿀 수 없습니다.</p>}
        </fieldset>
        <section className={sec.section} aria-label="저장">
          {missing.length > 0 && <p className={form.small}>비었거나 잘못 쓴 칸: {missing.join(", ")}</p>}
          {save.error && <p className={form.alert} role="alert">{errorText(save.error)}</p>}
          {changed && <MovedNotice to={back} onConfirm={() => setVer(saved.rowVersion)} />}
          <div className={styles.tools}>
            <Link to={back} className={styles.cancel}>그만두기</Link>
            <button type="submit" className={styles.ok} disabled={missing.length > 0 || changed || save.isPending}>{save.isPending ? "저장 중…" : "저장"}</button>
          </div>
        </section>
      </form>
    </>
  );
}
