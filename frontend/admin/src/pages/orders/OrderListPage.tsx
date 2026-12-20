import { useState } from "react";
import { Link, useNavigate } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { OrderTabs } from "./OrderTabs";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { Pagination } from "../../components/ui/Pagination";
import { ColumnResizer } from "../../components/ui/ColumnResizer";
import { useColumnWidths } from "../../lib/useColumnWidths";
import { PiiDownloadDialog } from "../../components/ui/PiiDownloadDialog";
import type { PiiDownloadResult } from "../../lib/piiDownload";
import { can, useMe } from "../../lib/session";
import { useSearchForm } from "../../lib/useSearchForm";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import { isApiError } from "../../lib/api";
import { downloadOrders, fetchOrders, ORDER_DOWNLOAD_GROUPS, SEARCH_KEYS, type Row } from "../../lib/orders";
import { daysAgo, num, shortDateTime } from "../../lib/format";
import { label, ORDER_STATUS, SALES_CHANNEL } from "../../config/codes";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 02 주문 목록 (설계 관리자_주문_화면.pdf 목록 ①~⑪, 구현 IM-552~IM-557).
// 검색 조건·쪽은 주소(?from&to&…&page)에 두어 상세에서 뒤로 오면 그대로 (IM-557 A). 조회는 조회 사유가 있을 때만 (IM-553 A).
const DEFAULT_DAYS = 6;
/** 열과 처음 너비(px). 마지막 열(표시)은 너비 없이 남는 폭을 채움 */
const COLUMNS: [string, number | null][] = [["주문번호", 170], ["주문 일시", 110], ["상품", 320], ["주문자", 130], ["결제 금액", 110], ["상태", 100], ["표시", null]];
const NUM_COL = 4;   // 기본 7일 (서버 shop.admin.query.order-default-days와 같음, 최대 92일)

/** 주소에 기간·결제 완료일·한 건 조건이 없으면 최근 7일 (결제 완료일은 홈 "결제 완료 주문" 카드가 넣음, IM-937 B) */
function defaults(p: URLSearchParams) {
  if (["from", "to", "paidFrom", "paidTo", "orderNo", "memberNo", "ordererPhone", "recipientPhone"].some((k) => p.has(k))) return {};
  return { from: daysAgo(DEFAULT_DAYS), to: daysAgo(0) };
}

export function OrderListPage() {
  const reason = useAccessReason();
  const navigate = useNavigate();
  const sf = useSearchForm(SEARCH_KEYS, defaults, ["orderNo", "memberNo", "ordererPhone", "recipientPhone"]);
  const { draft, query, set, go } = sf;
  const ready = reasonReady(reason);
  const { data, error, isFetching, refetch, dataUpdatedAt } = useQuery({
    queryKey: ["orders", query.toString(), reason?.code, reason?.desc],
    queryFn: () => fetchOrders(query, reason!),
    enabled: ready,
    placeholderData: keepPreviousData,
  });

  const { data: me } = useMe();
  const canDownload = can(me, "ORD_ORDER", "DOWNLOAD");
  const [dl, setDl] = useState(false);
  const [dlDone, setDlDone] = useState<PiiDownloadResult | null>(null);
  const cols = useColumnWidths("orders", COLUMNS.filter(([, w]) => w !== null).map(([, w]) => w as number));
  const submit = sf.submit(refetch);

  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>주문 목록</h1>
        <AccessReasonBar />
      </div>
      <OrderTabs />
      <form className={styles.filters} onSubmit={submit} aria-label="주문 검색">
        <div className={styles.filterRow}>
          <label className={form.field}>
            <span>주문 일시 (최대 92일)</span>
            <span className={styles.range}>
              <input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} aria-label="시작일" />
              ~
              <input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} aria-label="종료일" />
            </span>
          </label>
          <label className={form.field}>
            <span>결제 완료일 (통계와 같은 기준)</span>
            <span className={styles.range}>
              <input type="date" className={form.control} value={draft.paidFrom} onChange={(e) => set("paidFrom", e.target.value)} aria-label="결제 완료 시작일" />
              ~
              <input type="date" className={form.control} value={draft.paidTo} onChange={(e) => set("paidTo", e.target.value)} aria-label="결제 완료 종료일" />
            </span>
          </label>
          <label className={form.field}>
            <span>주문번호</span>
            <input className={form.control} value={draft.orderNo} onChange={(e) => set("orderNo", e.target.value)} placeholder="20261216-2KHP88" />
          </label>
          <label className={form.field}>
            <span>회원번호</span>
            <input className={form.control} value={draft.memberNo} onChange={(e) => set("memberNo", e.target.value)} placeholder="M0000000000" />
          </label>
          <label className={form.field}>
            <span>주문자 휴대폰</span>
            <input className={form.control} inputMode="tel" value={draft.ordererPhone} onChange={(e) => set("ordererPhone", e.target.value)} />
          </label>
          <label className={form.field}>
            <span>수령인 휴대폰</span>
            <input className={form.control} inputMode="tel" value={draft.recipientPhone} onChange={(e) => set("recipientPhone", e.target.value)} />
          </label>
        </div>
        <div className={styles.filterRow}>
          <label className={form.field}>
            <span>주문 상태</span>
            <select className={form.control} value={draft.status} onChange={(e) => set("status", e.target.value)}>
              <option value="">전체</option>
              {ORDER_STATUS.map(([c, n]) => (
                <option key={c} value={c}>
                  {n}
                </option>
              ))}
            </select>
          </label>
          <label className={form.field}>
            <span>판매 채널</span>
            <select className={form.control} value={draft.salesChannel} onChange={(e) => set("salesChannel", e.target.value)}>
              <option value="">전체</option>
              {SALES_CHANNEL.map(([c, n]) => (
                <option key={c} value={c}>
                  {n}
                </option>
              ))}
            </select>
          </label>
          <label className={form.field}>
            <span>공급 기한</span>
            <select className={form.control} value={draft.supplyDueDays} onChange={(e) => set("supplyDueDays", e.target.value)}>
              <option value="">전체</option>
              <option value="0">오늘까지</option>
              <option value="1">1영업일 이내</option>
              <option value="2">2영업일 이내</option>
              <option value="3">3영업일 이내</option>
            </select>
          </label>
          <div className={styles.checks}>
            <label className={form.check}>
              <input type="checkbox" checked={draft.holdOnly === "true"} onChange={(e) => set("holdOnly", String(e.target.checked))} />
              보류 중만
            </label>
            <label className={form.check}>
              <input type="checkbox" checked={draft.guestOnly === "true"} onChange={(e) => set("guestOnly", String(e.target.checked))} />
              비회원만
            </label>
            <label className={form.check}>
              <input type="checkbox" checked={draft.resaleOnly === "true"} onChange={(e) => set("resaleOnly", String(e.target.checked))} />
              재판매 의심만
            </label>
            <label className={form.check}>
              <input type="checkbox" checked={draft.excludeTest === "true"} onChange={(e) => set("excludeTest", String(e.target.checked))} />
              테스트 계정 주문 빼기
            </label>
          </div>
          <div className={styles.buttons}>
            <button type="submit" className={styles.search} disabled={!ready || isFetching}>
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
          {isApiError(error) ? (error.detail ?? "조회하지 못했습니다.") : "서버에 연결할 수 없습니다."}
        </p>
      )}
      {!ready && <p className={form.small}>오른쪽 위 열람 사유를 고르면 목록을 불러옵니다.</p>}

      {dlDone && (
        <p className={form.notice} role="status">
          <strong>{dlDone.fileName}</strong> {num(dlDone.rows)}건을 받았습니다. 개인정보 접속 기록(다운로드)에 남았습니다.
          {dlDone.marketing && " 광고에 동의하지 않은 회원의 연락처는 비워서 받았습니다."}
        </p>
      )}
      {data && (
        <section aria-label="주문 목록 결과" aria-busy={isFetching}>
          <div className={styles.countRow}>
            <p className={styles.count}>
              목록 <b>{num(data.totalCnt)}</b>건 <span>{data.condition} · 조회 {new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false })}</span>
            </p>
            {canDownload && <button type="button" className={styles.toolSmall} onClick={() => { setDlDone(null); setDl(true); }}>개인정보 다운로드</button>}
            {cols.changed && (
              <button type="button" className={form.textLink} onClick={cols.resetAll}>
                열 너비 처음대로
              </button>
            )}
          </div>
          <div className={table.wrap}>
            <table className={`${table.table} ${table.fixed}`} style={{ minWidth: cols.minWidth }}>
              <colgroup>
                {COLUMNS.map(([name, w], i) => (
                  <col key={name} style={w === null ? undefined : { width: cols.widths[i] }} />
                ))}
              </colgroup>
              <thead>
                <tr>
                  {COLUMNS.map(([name, w], i) => (
                    <th key={name} className={i === NUM_COL ? table.num : undefined}>
                      {name}
                      {w !== null && (
                        <ColumnResizer label={name} width={cols.widths[i]} onResize={(px) => cols.resize(i, px)} onReset={() => cols.resetOne(i)} />
                      )}
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {data.items.length === 0 && (
                  <tr>
                    <td colSpan={7} className={table.empty}>
                      조건에 맞는 주문이 없습니다.
                    </td>
                  </tr>
                )}
                {data.items.map((o) => (
                  <tr key={String(o.ORDER_ID)} className={table.clickable} onClick={() => navigate(`/orders/${o.ORDER_NO}`)}>
                    <td className={table.nowrap}>
                      <Link to={`/orders/${o.ORDER_NO}`} onClick={(e) => e.stopPropagation()}>
                        {o.ORDER_NO}
                      </Link>
                    </td>
                    <td className={table.nowrap}>{shortDateTime(o.ORDERED_AT)}</td>
                    <td>{product(o)}</td>
                    <td className={table.nowrap}>
                      {o.MEMBER_NM ?? o.RECIPIENT_NM} ({o.GUEST_ORDER_YN === "Y" ? "비회원" : "회원"})
                    </td>
                    <td className={table.num}>{num(o.PAYMENT_AMT)}</td>
                    <td className={table.nowrap}>{label(ORDER_STATUS, o.ORDER_STATUS_CD)}</td>
                    <td>
                      {o.HOLD_YN === "Y" && <span className={table.badgeStrong}>보류</span>}
                      {o.GIFT_ORDER_YN === "Y" && <span className={table.badge}>선물</span>}
                      <span className={table.badge}>{label(SALES_CHANNEL, o.SALES_CHANNEL_CD)}</span>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pagination
            page={data.page}
            size={data.size}
            total={data.totalCnt}
            onPage={(p) => go({ page: String(p) })}
            onSize={(s) => go({ size: String(s), page: "" })}
          />
          <p className={form.small}>이름은 가려 보이고, 목록 조회는 개인정보 접속 기록(대량 조회)에 남습니다.</p>
        </section>
      )}
      {dl && data && (
        <PiiDownloadDialog title="주문 개인정보 다운로드" groups={ORDER_DOWNLOAD_GROUPS} totalCnt={data.totalCnt} condition={data.condition}
          marketingNote="주문 개인정보는 마케팅 사유로 받을 수 없습니다. 회원 명단에서 받아 주세요 (IM-694 A)." marketingBlocked
          onDownload={(g, r, pw) => downloadOrders(query, g, r, pw)} onClose={() => setDl(false)} onDone={setDlDone} />
      )}
    </>
  );
}

/** 대표 상품명: 저장된 값에 붙은 " 외 N건"을 떼고 주문 상품 수로 다시 붙임 (고객 주문 목록과 같은 규칙) */
function product(o: Row): string {
  const n = Number(o.ORDER_ITEM_CNT ?? 1);
  const name = String(o.REPRESENTATIVE_PRODUCT_NM ?? "-").replace(/ 외 \d+건$/, "");
  return `${name}${n > 1 ? ` 외 ${n - 1}건` : ""}`;
}
