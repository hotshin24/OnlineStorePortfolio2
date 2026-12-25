import { useState } from "react";
import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { SelectField } from "../../components/ui/DialogParts";
import { SortHead } from "../../components/ui/SortHead";
import { useSearchForm } from "../../lib/useSearchForm";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { num, shortDateTime } from "../../lib/format";
import { fetchReturns, RETURN_KEYS, type ReturnRow } from "../../lib/returns";
import { CLAIM_APPLICANT, label, RETURN_FAULT, RETURN_REASON, RETURN_STATUS } from "../../config/codes";
import { ReturnDialog } from "../orders/ReturnDialog";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import local from "./Returns.module.css";

// 관리자 35 반품 목록 (구현 IM-958 A): 주문 조회 또는 출고 조회 권한. 물류 담당은 담당 창고에서 나간 상품만(서버).
// 처음은 도착 대기만, 주소에 조건·쪽. 도착하면 줄의 [반품 확인]으로 받는다(주문·출고 상세와 같은 창).
const COLS = 10;
const STATUS = [...RETURN_STATUS, ["ALL", "전체"]] as const;
const DAY = 86_400_000;

function defaults(p: URLSearchParams) {
  if (p.get("status")) return {};
  // 주문번호·신청 번호로 찾으면 상태와 상관없이
  return { status: p.get("orderNo") || p.get("claimNo") ? "ALL" : "WAITING" };
}

export function ReturnListPage() {
  const { data: me } = useMe();
  const sf = useSearchForm(RETURN_KEYS, defaults, ["orderNo", "claimNo"]);
  const { draft, query, set, go } = sf;
  const { data, error, isLoading, isFetching, refetch, dataUpdatedAt } = useQuery({
    queryKey: ["returns", query.toString()],
    queryFn: () => fetchReturns(query),
    placeholderData: keepPreviousData,
  });
  const [target, setTarget] = useState<ReturnRow | null>(null);
  const oldest = query.get("sort") === "asc";
  const orderLink = can(me, "ORD_ORDER");
  const canReceive = (r: ReturnRow) =>
    r.statusCd === "WAITING" && r.remainQty > 0 && can(me, "DLV_SHIPMENT", "WRITE") && !!me && (me.warehouseScopes.includes(-1) || (r.warehouseId !== null && me.warehouseScopes.includes(r.warehouseId)));

  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>반품</h1>
      </div>

      {data && (
        <div className={local.summary}>
        <KpiGrid
          label="반품 요약"
          items={[
            { key: "waiting", label: "도착 대기", value: data.summary.waitingCnt, unit: "건", to: "/returns" },
            { key: "late", label: `신청 뒤 ${data.lateDays}일 넘게 도착 안 함`, value: data.summary.lateCnt, unit: "건", to: "/returns?late=true" },
            { key: "done", label: "이번 달 완료", value: data.summary.monthCompletedCnt, unit: "건", to: `/returns?status=COMPLETED&from=${data.baseDt.slice(0, 8)}01&to=${data.baseDt}` },
          ]}
        />
        </div>
      )}

      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="반품 검색">
        <div className={styles.filterRow}>
          <SelectField label="상태" value={draft.status} onChange={(v) => set("status", v)} list={STATUS} />
          <SelectField label="사유" value={draft.reason} onChange={(v) => set("reason", v)} list={RETURN_REASON} empty="전체" />
          <SelectField label="반송비" value={draft.fault} onChange={(v) => set("fault", v)} list={RETURN_FAULT} empty="전체" />
          <label className={form.field}>
            <span>{draft.status === "COMPLETED" ? "완료 일자" : "신청 일자"}</span>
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
            <input className={form.control} value={draft.claimNo} onChange={(e) => set("claimNo", e.target.value)} placeholder="C20261216-123456" />
          </label>
        </div>
        <div className={styles.filterRow}>
          <label className={form.check}>
            <input type="checkbox" checked={draft.late === "true"} onChange={(e) => set("late", String(e.target.checked))} />
            <span>7일 넘게 도착 안 한 것만</span>
          </label>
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

      {error && (
        <p className={form.alert} role="alert">
          {errorText(error)}
        </p>
      )}

      <section aria-label="반품 목록 결과" aria-busy={isFetching}>
        <div className={styles.countRow}>
          <p className={styles.count}>
            목록 <b>{num(data?.totalCnt ?? 0)}</b>건 {dataUpdatedAt > 0 && <span>조회 {new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false })}</span>}
          </p>
        </div>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr>
                <SortHead label="신청 일시" dir={oldest ? "asc" : "desc"} onToggle={() => go({ sort: oldest ? "" : "asc", page: "" })} />
                <th>신청 번호</th>
                <th>주문번호</th>
                <th>상품</th>
                <th className={table.num}>받음 / 신청</th>
                <th>사유</th>
                <th>반송비</th>
                <th>신청자</th>
                <th>상태</th>
                <th>처리</th>
              </tr>
            </thead>
            <tbody>
              {isLoading && <LoadingRow cols={COLS} />}
              {data?.items.length === 0 && (
                <tr>
                  <td colSpan={COLS} className={table.empty}>조건에 맞는 반품이 없습니다.</td>
                </tr>
              )}
              {data?.items.map((r) => {
                const days = Math.round((Date.parse(data.baseDt) - Date.parse(r.requestedAt.slice(0, 10))) / DAY);
                return (
                  <tr key={r.claimItemId}>
                    <td className={table.nowrap}>
                      {shortDateTime(r.requestedAt)}
                      {r.statusCd === "WAITING" && days > data.lateDays && <> <span className={table.badgeStrong}>{days}일째</span></>}
                    </td>
                    <td className={table.nowrap}>{r.claimNo}</td>
                    <td className={table.nowrap}>{orderLink ? <Link to={`/orders/${r.orderNo}`}>{r.orderNo}</Link> : r.orderNo}</td>
                    <td>
                      {r.styleNm}
                      <br />
                      <small className={styles.muted}>{r.colorNm} / {r.sizeNm}</small>
                    </td>
                    <td className={table.num}>
                      <b>{num(r.receivedQty)}</b> / {num(r.requestedQty)}
                    </td>
                    <td className={table.nowrap}>{label(RETURN_REASON, r.reasonCd)}</td>
                    <td className={table.nowrap}>{label(RETURN_FAULT, r.faultPartyCd)}</td>
                    <td className={table.nowrap}>{label(CLAIM_APPLICANT, r.applicantTypeCd)}</td>
                    <td className={table.nowrap}>
                      <span className={table.badge}>{label(RETURN_STATUS, r.statusCd)}</span>
                      {r.closedAt && <><br /><small className={styles.muted}>{shortDateTime(r.closedAt)}</small></>}
                    </td>
                    <td className={table.nowrap}>
                      {canReceive(r) ? (
                        <button type="button" className={local.receive} onClick={() => setTarget(r)} aria-label={`반품 확인 ${r.claimNo} ${r.styleNm}`}>
                          반품 확인
                        </button>
                      ) : "-"}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
        {data && data.totalCnt > 0 && (
          <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />
        )}
        <p className={form.small}>상품이 창고에 도착하면 [반품 확인]으로 받습니다. 저장하면 재고 입고와 환불 요청이 함께 만들어집니다. 고객이 쓴 글은 주문 상세에 있습니다.</p>
      </section>

      {target && (
        <ReturnDialog
          target={{
            orderItemId: target.orderItemId, name: `${target.styleNm} ${target.colorNm}/${target.sizeNm}`, remain: target.remainQty,
            appliedQty: target.requestedQty - target.receivedQty, rowVersion: target.rowVersion,
            deliveredAt: target.deliveredAt, requestedAt: target.requestedAt, reasonCd: target.reasonCd,
            pickup: target.pickup === "Y" ? { confirmable: target.pickupConfirmableQty ?? 0, open: target.pickupOpenQty ?? 0 } : null,
          }}
          onClose={() => setTarget(null)}
        />
      )}
    </>
  );
}
