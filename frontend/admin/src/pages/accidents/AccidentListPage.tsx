import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { ACCIDENT_DEADLINE, ACCIDENT_KIND, ACCIDENT_STATUS, ACCIDENT_TYPE, label } from "../../config/codes";
import { ACCIDENT_KEYS, accidentPath, daysLeftText, fetchAccidentAdmins, fetchAccidents, NOTICE_SOON_DAYS, type AccidentKind } from "../../lib/accidents";
import { errorText } from "../../lib/errors";
import { date, num, shortDateTime, won } from "../../lib/format";
import { useSearchForm } from "../../lib/useSearchForm";
import { ShipmentTabs } from "../shipments/ShipmentTabs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 배송 사고 목록 (13번, 태그 트리 05 2-1). 출고와 회수를 골라서 본다(사고-1 A). 개인정보가 없어 열람 사유를 받지 않고, 담당 창고만 서버가 준다.
const COLS = 9;
const STATUS = [["OPEN", "끝나지 않은 것"], ["ALL", "전체"], ...ACCIDENT_STATUS] as const;

/** 번호로 찾으면 끝난 사고도 나와야 한다 */
const defaults = (p: URLSearchParams) => ({
  ...(p.get("kind") === "pickup" ? {} : { kind: "shipment" }),
  ...(p.get("status") ? {} : { status: p.get("trackingNo") || p.get("caseNo") ? "ALL" : "OPEN" }),
});

export function AccidentListPage() {
  const sf = useSearchForm(ACCIDENT_KEYS, defaults);
  const { draft, query, set, go } = sf;
  const kind: AccidentKind = query.get("kind") === "pickup" ? "pickup" : "shipment";
  const { data, error, isFetching, isLoading, refetch, dataUpdatedAt } = useQuery({ queryKey: ["accidents", query.toString()], queryFn: () => fetchAccidents(query), placeholderData: keepPreviousData });
  const admins = useQuery({ queryKey: ["accidentAdmins"], queryFn: () => fetchAccidentAdmins("shipment"), staleTime: 300_000 });
  const adminList = (admins.data ?? []).map((a) => [String(a.ADMIN_USER_ID), String(a.ADMIN_NM)] as const);
  const check = (k: "followupDue" | "noticeSoon", text: string) => (
    <label className={form.check}>
      <input type="checkbox" checked={draft[k] === "true"} onChange={(e) => set(k, String(e.target.checked))} />
      {text}
    </label>
  );
  return (
    <>
      <h1 className={styles.title}>배송 사고</h1>
      <ShipmentTabs />
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="배송 사고 검색">
        <div className={styles.filterRow}>
          <SelectField label="구분" value={draft.kind} onChange={(v) => set("kind", v)} list={ACCIDENT_KIND} />
          <SelectField label="상태" value={draft.status} onChange={(v) => set("status", v)} list={STATUS} />
          <SelectField label="유형" value={draft.type} onChange={(v) => set("type", v)} list={ACCIDENT_TYPE} empty="전체" />
          <SelectField label="담당" value={draft.responsibleAdminId} onChange={(v) => set("responsibleAdminId", v)} list={adminList} empty="전체" />
          <label className={form.field}>
            <span>송장번호</span>
            <input className={form.control} autoComplete="off" value={draft.trackingNo} onChange={(e) => set("trackingNo", e.target.value)} />
          </label>
          <label className={form.field}>
            <span>택배사 접수 번호</span>
            <input className={form.control} autoComplete="off" value={draft.caseNo} onChange={(e) => set("caseNo", e.target.value)} />
          </label>
        </div>
        <div className={styles.filterRow}>
          <div className={styles.checks}>
            {check("followupDue", "오늘까지 확인할 것")}
            {check("noticeSoon", `통지 기한 ${NOTICE_SOON_DAYS}일 안`)}
          </div>
          <div className={styles.buttons}>
            <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
            <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
          </div>
        </div>
      </form>
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {(data || isLoading) && (
        <section aria-label="배송 사고 목록 결과" aria-busy={isFetching}>
          {data && (
            <p className={styles.count} role="status">
              {label(ACCIDENT_KIND, kind)} 사고 <b>{num(data.totalCnt)}</b>건 <span>기한이 가까운 순 · 조회 {new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false })}</span>
            </p>
          )}
          <div className={table.wrap} tabIndex={0} role="region" aria-label="배송 사고 표">
            <table className={table.table}>
              <thead>
                <tr>
                  <th>송장번호</th><th>유형</th><th>상태</th><th>가까운 기한</th><th>담당</th><th>다음 확인</th><th className={table.num}>청구액</th><th className={table.num}>승인액</th><th className={table.num}>받은 금액</th>
                </tr>
              </thead>
              <tbody>
                {!data && <LoadingRow cols={COLS} />}
                {data?.items.length === 0 && <tr><td colSpan={COLS} className={table.empty}>조건에 맞는 사고가 없습니다.</td></tr>}
                {data?.items.map((r) => (
                  <tr key={String(r.ACCIDENT_ID)}>
                    <td className={table.nowrap}>
                      <Link to={accidentPath(kind, r.ACCIDENT_ID)}>{String(r.TRACKING_NO ?? `사고 #${r.ACCIDENT_ID}`)}</Link>
                      {r.COURIER_CASE_NO && <div className={styles.muted}>접수 {String(r.COURIER_CASE_NO)}</div>}
                    </td>
                    <td className={table.nowrap}>{label(ACCIDENT_TYPE, r.ACCIDENT_TYPE_CD)}</td>
                    <td className={table.nowrap}><span className={table.badge}>{label(ACCIDENT_STATUS, r.ACCIDENT_STATUS_CD)}</span></td>
                    <td className={table.nowrap}>
                      {r.NEXT_DEADLINE_DT ? (
                        <>
                          {label(ACCIDENT_DEADLINE, r.NEXT_DEADLINE_CD)} {date(r.NEXT_DEADLINE_DT)}{" "}
                          <span className={Number(r.DAYS_LEFT) <= NOTICE_SOON_DAYS ? table.badgeStrong : table.badge}>{daysLeftText(r.DAYS_LEFT)}</span>
                        </>
                      ) : r.ACCIDENT_STATUS_CD === "CLOSED" ? "-" : "기한 없음"}
                    </td>
                    <td className={table.nowrap}>{String(r.RESPONSIBLE_ADMIN_NM ?? "담당 없음")}</td>
                    <td className={table.nowrap}>{shortDateTime(r.NEXT_FOLLOWUP_AT)}</td>
                    <td className={table.num}>{won(r.COMPENSATION_CLAIM_AMT)}</td>
                    <td className={table.num}>{won(r.COMPENSATION_APPROVED_AMT)}</td>
                    <td className={table.num}>{won(r.COMPENSATION_RECEIVED_AMT)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />}
        </section>
      )}
    </>
  );
}
