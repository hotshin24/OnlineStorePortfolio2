import { useRef, useState, type FormEvent, type ReactNode } from "react";
import { Link, useNavigate } from "react-router";
import { keepPreviousData, useMutation, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { label, PICKUP_MANUAL_CHECK_REASON, PICKUP_REASON, PICKUP_REQUEST_STATUS, WAREHOUSE } from "../../config/codes";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { date, num, shortDateTime } from "../../lib/format";
import { fetchPickupCounts, fetchPickups, findBox, PICKUP_KEYS, type FoundBox, type NextAction } from "../../lib/pickups";
import { useSearchForm } from "../../lib/useSearchForm";
import { can, useMe } from "../../lib/session";
import { ShipmentTabs } from "../shipments/ShipmentTabs";
import { CreateDialog } from "./PickupDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Pickups.module.css";

// 회수 목록 (22번 IM-1403 A·IM-1404 A). 개인정보가 없어 열람 사유를 받지 않는다. 담당 창고만 서버가 준다.
const COLS = 9;
const STATUS = [["OPEN", "끝나지 않은 것"], ["ALL", "전체"], ...PICKUP_REQUEST_STATUS] as const;

/** 번호로 찾으면 끝난 회수도 나와야 한다 */
const defaults = (p: URLSearchParams) => (p.get("status") ? {} : { status: p.get("orderNo") || p.get("claimNo") ? "ALL" : "OPEN" });

/** 바로 열지 않고 먼저 알려야 하는 박스 (확정 설계 20-4) */
const STOP: Partial<Record<NextAction, string>> = {
  RESTORE: "취소한 송장의 박스가 도착했습니다. 바로 세지 말고 회수 상세에서 처리하세요.",
  CUSTOMER_PROPERTY: "이미 끝난 회수의 박스입니다. 고객의 물건이니 새 반품으로 받거나 고객에게 돌려보내세요.",
};

function BoxFinder() {
  const navigate = useNavigate();
  const input = useRef<HTMLInputElement>(null);
  const [no, setNo] = useState("");
  const m = useMutation({
    mutationFn: findBox,
    onSuccess: (r: FoundBox) => {
      if (r.KIND === "PICKUP" && r.REQUESTS.length === 1 && !STOP[r.REQUESTS[0].NEXT_ACTION_CD]) navigate(`/pickups/${r.REQUESTS[0].PICKUP_REQUEST_ID}?box=${r.PICKUP_WAYBILL_ID}`);
      else input.current?.select();
    },
    onError: () => input.current?.select(),   // 다음 스캔이 앞 번호에 이어 붙지 않게
  });
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (no.trim() && !m.isPending) m.mutate(no.trim());
  };
  let result: ReactNode = null;
  if (m.error)
    result = isApiError(m.error) && m.error.status === 404 ? "이 번호의 회수 박스가 없습니다." : isApiError(m.error) && m.error.code === "ADMIN_SCOPE_DENIED" ? "담당 창고의 박스가 아닙니다." : errorText(m.error);
  else if (m.data?.KIND === "SHIPMENT")
    result = (
      <>
        출고 송장번호입니다. 회수 박스가 아닙니다.{" "}
        {m.data.SHIPMENT_REQUEST_IDS.map((id) => <Link key={id} to={`/shipments/${id}`}>출고 요청 #{id} </Link>)}
      </>
    );
  else if (m.data?.KIND === "PICKUP") {
    const { REQUESTS: list, PICKUP_WAYBILL_ID: box } = m.data;
    result = (
      <>
        {list.length > 1 && <span>한 박스에 회수 {list.length}건이 들어 있습니다. 열 회수를 고르세요.</span>}
        {list.map((x) => (
          <span key={x.PICKUP_REQUEST_ID} className={own.found}>
            <Link to={`/pickups/${x.PICKUP_REQUEST_ID}?box=${box}`}>회수 #{x.PICKUP_REQUEST_ID}</Link> {label(PICKUP_REQUEST_STATUS, x.PICKUP_REQUEST_STATUS_CD)}
            {STOP[x.NEXT_ACTION_CD] && ` · ${STOP[x.NEXT_ACTION_CD]}`}
          </span>
        ))}
      </>
    );
  }
  return (
    <>
      <form className={own.scan} onSubmit={submit} aria-label="송장번호로 박스 찾기">
        <label className={form.field}>
          <span>송장번호로 박스 찾기</span>
          <input ref={input} className={form.control} inputMode="numeric" autoComplete="off" placeholder="바코드를 찍거나 번호를 쓰세요" value={no} onChange={(e) => setNo(e.target.value)} />
        </label>
        <button type="submit" className={styles.search} disabled={!no.trim() || m.isPending}>
          {m.isPending ? "찾는 중…" : "박스 열기"}
        </button>
      </form>
      {result && <p className={form.alert} role="alert">{result}</p>}
    </>
  );
}

export function PickupListPage() {
  const sf = useSearchForm(PICKUP_KEYS, defaults, ["orderNo", "claimNo"]);
  const navigate = useNavigate();
  const { data: me } = useMe();
  const [creating, setCreating] = useState(false);
  const { draft, query, set, go } = sf;
  const counts = useQuery({ queryKey: ["pickupCounts"], queryFn: fetchPickupCounts, staleTime: 60_000 });
  const { data, error, isFetching, isLoading, refetch, dataUpdatedAt } = useQuery({ queryKey: ["pickups", query.toString()], queryFn: () => fetchPickups(query), placeholderData: keepPreviousData });
  // 읽지 못한 건수는 0이 아니라 "-"
  const kpi = (key: string, text: string, value: number | undefined, to: string) => ({ key, label: text, value: value ?? null, unit: "건", to: `/pickups?${to}` });
  const c = counts.data ?? {};
  const check = (k: "manualOpen" | "overdue" | "countWaiting" | "resultPending", text: string) => (
    <label className={form.check}>
      <input type="checkbox" checked={draft[k] === "true"} onChange={(e) => set(k, String(e.target.checked))} />
      {text}
    </label>
  );
  return (
    <>
      <h1 className={styles.title}>회수</h1>
      <ShipmentTabs />
      <div className={own.kpis}>
        <KpiGrid
          label="회수 요약"
          items={[
            kpi("count", "도착, 세기 전", c.COUNT_WAITING, "status=ALL&countWaiting=true"),
            kpi("checking", "수량 확인 중", c.ARRIVAL_CHECKING, "status=ARRIVAL_CHECKING"),
            kpi("failed", "회수 실패", c.PICKUP_FAILED, "status=PICKUP_FAILED"),
            kpi("pending", "접수 결과 확인 중", c.RESULT_PENDING, "status=ALL&resultPending=true"),
          ]}
        />
      </div>
      <BoxFinder />
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="회수 검색">
        <div className={styles.filterRow}>
          <SelectField label="상태" value={draft.status} onChange={(v) => set("status", v)} list={STATUS} />
          <SelectField label="원인" value={draft.reason} onChange={(v) => set("reason", v)} list={PICKUP_REASON} empty="전체" />
          <SelectField label="도착 창고" value={draft.warehouseId} onChange={(v) => set("warehouseId", v)} list={WAREHOUSE} empty="전체" />
          <label className={form.field}>
            <span>요청 일자</span>
            <span className={styles.range}>
              <input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} aria-label="시작일" />
              ~
              <input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} aria-label="종료일" />
            </span>
          </label>
          <label className={form.field}>
            <span>주문번호</span>
            <input className={form.control} value={draft.orderNo} onChange={(e) => set("orderNo", e.target.value)} placeholder="20261216-2KHP88" />
          </label>
          <label className={form.field}>
            <span>신청 번호</span>
            <input className={form.control} value={draft.claimNo} onChange={(e) => set("claimNo", e.target.value)} placeholder="C20261222-482913" />
          </label>
        </div>
        <div className={styles.filterRow}>
          <div className={styles.checks}>
            {check("countWaiting", "도착, 세기 전")}
            {check("resultPending", "접수 결과 확인 중")}
            {check("manualOpen", "예외만")}
            {check("overdue", "접수 목표일(회사 기준) 지난 것만")}
          </div>
          <div className={styles.buttons}>
            <button type="submit" className={styles.search} disabled={isFetching}>
              {isFetching ? "검색 중…" : "검색"}
            </button>
            <button type="button" className={styles.reset} onClick={sf.reset}>
              초기화
            </button>
          </div>
        </div>
      </form>
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {(data || isLoading) && (
        <section aria-label="회수 목록 결과" aria-busy={isFetching}>
          {data && (
            <div className={styles.countRow}>
              <p className={styles.count}>
                목록 <b>{num(data.totalCnt)}</b>건 <span>접수 목표일(회사 기준)이 이른 순 · 조회 {new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false })}</span>
              </p>
              {can(me, "DLV_SHIPMENT", "WRITE") && <button type="button" className={styles.toolSmall} onClick={() => setCreating(true)}>회수 요청 만들기</button>}
            </div>
          )}
          <div className={table.wrap}>
            <table className={table.table}>
              <thead>
                <tr>
                  <th>회수</th><th>요청 일시</th><th>주문번호 / 신청 번호</th><th>원인</th><th>상품</th><th className={table.num}>요청 / 도착</th><th>상태</th><th>첫 박스 도착</th><th>접수 목표일(회사 기준) · 예외</th>
                </tr>
              </thead>
              <tbody>
                {!data && <LoadingRow cols={COLS} />}
                {data?.items.length === 0 && <tr><td colSpan={COLS} className={table.empty}>조건에 맞는 회수가 없습니다.</td></tr>}
                {data?.items.map((r) => (
                  <tr key={String(r.PICKUP_REQUEST_ID)}>
                    <td className={table.nowrap}><Link to={`/pickups/${r.PICKUP_REQUEST_ID}`}>#{String(r.PICKUP_REQUEST_ID)}</Link></td>
                    <td className={table.nowrap}>{shortDateTime(r.REQUESTED_AT)}</td>
                    <td className={table.nowrap}>
                      {String(r.ORDER_NO ?? "-")}
                      <div className={styles.muted}>{String(r.CLAIM_NO ?? "")}</div>
                    </td>
                    <td className={table.nowrap}>{label(PICKUP_REASON, r.PICKUP_REASON_CD)}</td>
                    <td>{String(r.ITEM_NM ?? "-")}{Number(r.ITEM_CNT ?? 1) > 1 && ` 외 ${Number(r.ITEM_CNT) - 1}개`}</td>
                    <td className={table.num}>{num(r.REQUEST_QTY)} / {num(r.ARRIVED_QTY)}</td>
                    <td className={table.nowrap}>
                      <span className={r.PICKUP_REQUEST_STATUS_CD === "PICKUP_FAILED" ? table.badgeStrong : table.badge}>{label(PICKUP_REQUEST_STATUS, r.PICKUP_REQUEST_STATUS_CD)}</span>
                      {r.RESULT_PENDING_YN === "Y" && <span className={table.badgeStrong}>접수 결과 확인 중</span>}
                      {Number(r.BOX_CNT ?? 0) > 0 && <div className={styles.muted}>박스 {num(r.BOX_CNT)}개 중 {num(r.ARRIVED_BOX_CNT)}개 도착{Number(r.COUNT_WAITING_BOX_CNT ?? 0) > 0 && ` · 세지 않음 ${num(r.COUNT_WAITING_BOX_CNT)}개`}</div>}
                    </td>
                    <td className={table.nowrap}>{shortDateTime(r.FIRST_BOX_ARRIVED_AT)}</td>
                    <td>
                      {date(r.INTERNAL_PICKUP_TARGET_DT)} {r.OVERDUE_YN === "Y" && <span className={table.badgeStrong}>목표일 지남</span>}
                      {r.PICKUP_MANUAL_CHECK_REASON_CD && <div className={styles.muted}>{label(PICKUP_MANUAL_CHECK_REASON, r.PICKUP_MANUAL_CHECK_REASON_CD)}</div>}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />}
        </section>
      )}
      {creating && <CreateDialog claimNo={query.get("claimNo") ?? ""} onClose={() => setCreating(false)} onDone={(x) => navigate(`/pickups/${x}`)} />}
    </>
  );
}
