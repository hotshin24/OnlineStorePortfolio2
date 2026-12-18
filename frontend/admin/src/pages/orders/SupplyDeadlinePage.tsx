import { Link, useSearchParams } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { Pagination } from "../../components/ui/Pagination";
import { LoadingRow } from "../../components/ui/Loading";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { num } from "../../lib/format";
import { fetchSupplyDeadlines, type SupplyItem } from "../../lib/orders";
import { label, SHIPMENT_HOLD_REASON, SHIPMENT_REQUEST_STATUS, SUPPLY_BLOCK_REASON, SUPPLY_TIMING } from "../../config/codes";
import { OrderTabs } from "./OrderTabs";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import local from "./Supply.module.css";

// 관리자 22 공급 기한 (구현 IM-790~IM-794, 백엔드 IM-604 A·IM-606 A): 법정 공급 기한이 지났거나 오늘인 미출고 주문 상품과
// 다음 영업일이 기한인 재고 입고 대기. 매일 09:00 감시 알림과 같은 대상. 찾는 곳이고 처리는 주문·출고 상세에서 한다 (IM-792 A).
// 주소 ?reason=&page=&size= (뒤로 가기·새로고침 유지). 개인정보 없음 → 열람 사유·접속 기록 없음.
const COLS = 10;

export function SupplyDeadlinePage() {
  const [sp, setSp] = useSearchParams();
  const reason = sp.get("reason") ?? "";
  const page = Number(sp.get("page") ?? "1") || 1;
  const size = Number(sp.get("size") ?? "50") || 50;
  const q = new URLSearchParams({ page: String(page), size: String(size), ...(reason ? { reason } : {}) });
  const { data, error, isLoading, isFetching, refetch, dataUpdatedAt } = useQuery({
    queryKey: ["supplyDeadlines", q.toString()],
    queryFn: () => fetchSupplyDeadlines(q),
    placeholderData: keepPreviousData,
  });
  const { data: me } = useMe();
  const shipLink = can(me, "DLV_SHIPMENT");
  const pick = (r: string) => setSp(r ? { reason: r, size: String(size) } : { size: String(size) });
  const all = data ? Object.values(data.reasonCnts).reduce((a, n) => a + n, 0) : 0;

  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>주문 목록·상세</h1>
      </div>
      <OrderTabs />
      <p className={form.small}>
        기준일 {data?.baseDt ?? "-"} · 법정 공급 기한(결제 완료 + 3영업일)이 지났거나 오늘인 미출고 주문 상품과, 다음 영업일이 기한인 재고 입고 대기입니다.
        매일 09:00 감시 알림과 같은 대상입니다. 주문 단위로 기한만 거르려면 [주문] 탭의 공급 기한 조건을 씁니다.
      </p>

      {data && (
        <section aria-label="공급 기한 요약">
          <ul className={local.counts}>
            <li className={data.overdueCnt > 0 ? local.urgent : undefined}><small>기한 지남</small><strong>{num(data.overdueCnt)}</strong>건</li>
            <li className={data.dueTodayCnt > 0 ? local.urgent : undefined}><small>오늘 기한</small><strong>{num(data.dueTodayCnt)}</strong>건</li>
            <li><small>다음 영업일 (재고 입고 대기)</small><strong>{num(data.upcomingCnt)}</strong>건</li>
          </ul>
          <div className={local.reasons} role="group" aria-label="막힌 이유로 거르기">
            <button type="button" className={local.reason} aria-pressed={!reason} onClick={() => pick("")}>전체 {num(all)}</button>
            {SUPPLY_BLOCK_REASON.map(([c, n]) => {
              const cnt = data.reasonCnts[c] ?? 0;
              return (
                <button key={c} type="button" className={local.reason} aria-pressed={reason === c} disabled={cnt === 0 && reason !== c} onClick={() => pick(c)}>
                  {n} {num(cnt)}
                </button>
              );
            })}
          </div>
        </section>
      )}

      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}

      <div className={styles.countRow}>
        <p className={styles.count}>
          <b>{num(data?.totalCnt ?? 0)}</b>건{reason && ` · ${label(SUPPLY_BLOCK_REASON, reason)}`}
          {dataUpdatedAt > 0 && <span>조회 {new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false })}</span>}
        </p>
        <button type="button" className={form.textLink} onClick={() => void refetch()} disabled={isFetching}>
          {isFetching ? "불러오는 중…" : "다시 불러오기"}
        </button>
      </div>

      <div className={table.wrap}>
        <table className={table.table}>
          <thead>
            <tr>
              <th>기한</th><th>시점</th><th>주문번호</th><th>상품</th>
              <th className={table.num}>주문</th><th className={table.num}>취소</th><th className={table.num}>출고</th><th className={table.num}>남음</th>
              <th>막힌 이유</th><th>출고 요청</th>
            </tr>
          </thead>
          <tbody>
            {isLoading && <LoadingRow cols={COLS} />}
            {data && data.items.length === 0 && (
              <tr><td colSpan={COLS} className={table.empty}>{reason ? "이 이유로 막힌 주문 상품이 없습니다." : "공급 기한이 걸린 주문이 없습니다."}</td></tr>
            )}
            {data?.items.map((i) => <SupplyRow key={i.orderItemId} i={i} shipLink={shipLink} />)}
          </tbody>
        </table>
      </div>

      {data && data.totalCnt > 0 && (
        <Pagination page={page} size={size} total={data.totalCnt}
          onPage={(p) => setSp({ ...(reason ? { reason } : {}), page: String(p), size: String(size) })}
          onSize={(s) => setSp({ ...(reason ? { reason } : {}), size: String(s) })} />
      )}
      <p className={form.small}>처리(작업 지시·보류 해제·서면 다시 보내기)는 주문·출고 상세의 단추로 합니다. 이 목록은 늦는 주문을 찾는 곳입니다.</p>
    </>
  );
}

function SupplyRow({ i, shipLink }: { i: SupplyItem; shipLink: boolean }) {
  return (
    <tr>
      <td className={table.nowrap}>{i.supplyActionDueDt.slice(5)}</td>
      <td className={table.nowrap}>
        <span className={i.timing === "UPCOMING" ? table.badge : table.badgeStrong}>{label(SUPPLY_TIMING, i.timing)}</span>
      </td>
      <td className={table.nowrap}>
        <Link to={`/orders/${i.orderNo}`}>{i.orderNo}</Link>
        <br />
        <small className={styles.muted}>{i.orderItemNo}</small>
      </td>
      <td className={table.nowrap}>{[i.styleNm, i.colorNm, i.sizeNm].filter(Boolean).join(" · ")}</td>
      <td className={table.num}>{num(i.orderQty)}</td>
      <td className={table.num}>{num(i.canceledQty)}</td>
      <td className={table.num}>{num(i.shippedQty)}</td>
      <td className={table.num}><b>{num(i.remainingQty)}</b></td>
      <td>
        {label(SUPPLY_BLOCK_REASON, i.blockReasonCd) || i.blockReasonCd}
        {i.holdReasonCd && <><br /><small className={styles.muted}>보류: {label(SHIPMENT_HOLD_REASON, i.holdReasonCd) || i.holdReasonCd}</small></>}
      </td>
      <td className={table.nowrap}>
        {i.shipmentRequestId == null ? "-" : shipLink ? <Link to={`/shipments/${i.shipmentRequestId}`}>#{i.shipmentRequestId}</Link> : `#${i.shipmentRequestId}`}
        {i.shipmentRequestStatusCd && <><br /><small className={styles.muted}>{label(SHIPMENT_REQUEST_STATUS, i.shipmentRequestStatusCd)}</small></>}
      </td>
    </tr>
  );
}
