import { useState } from "react";
import { Link } from "react-router";
import { endChangeable, priceRowState, targetText } from "../../lib/prices";
import { columnCodes, type StyleOptions } from "../../lib/products";
import type { Row } from "../../lib/orders";
import { num, shortDateTime } from "../../lib/format";
import { label } from "../../config/codes";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 스타일 가격 행 표 (관리자 09, IM-628 A): 상품 상세 가격 구역과 새 요청의 스타일 찾기가 같이 쓴다.
// 행 상태는 철회 · 끝남 · 반영 중 · 결재 대기 · 예약. onEndChange가 있으면 종료를 바꿀 수 있는 판매가 행에 [종료 바꾸기].

export function PriceTimeline({ options: o, rows, limit, onEndChange }: {
  options: StyleOptions | undefined;
  rows: Row[];
  limit?: number;
  onEndChange?: (r: Row) => void;
}) {
  const [all, setAll] = useState(false);
  const types = columnCodes(o, "PRD_PRICE_HIST.PRICE_ROW_TYPE_CD");
  const reasons = columnCodes(o, "PRD_PRICE_HIST.PRICE_CHANGE_REASON_CD");
  const withdrawals = columnCodes(o, "PRD_PRICE_HIST.PRICE_WITHDRAWAL_REASON_CD");
  const shown = all || !limit ? rows : rows.slice(0, limit);
  return (
    <>
      <div className={table.wrap}>
        <table className={table.table}>
          <thead>
            <tr>
              <th>종류</th>
              <th>대상</th>
              <th className={table.num}>금액</th>
              <th>적용 시작 ~ 종료</th>
              <th>사유</th>
              <th>상태</th>
              <th>요청</th>
              {onEndChange && <th />}
            </tr>
          </thead>
          <tbody>
            {rows.length === 0 && (
              <tr>
                <td colSpan={onEndChange ? 8 : 7} className={table.empty}>
                  가격 행이 없습니다. 승인 전 스타일은 최초 가격을 요청합니다.
                </td>
              </tr>
            )}
            {shown.map((r) => {
              const st = priceRowState(r);
              return (
                <tr key={String(r.priceHistId)}>
                  <td className={table.nowrap}>{label(types, r.priceRowTypeCd)}</td>
                  <td className={table.nowrap}>{targetText(r)}</td>
                  <td className={table.num}>{num(r.amount)}</td>
                  <td className={table.nowrap}>
                    {shortDateTime(r.applyStartAt)} ~ {r.applyEndAt ? shortDateTime(r.applyEndAt) : "종료 없음"}
                  </td>
                  <td className={table.nowrap}>
                    {label(reasons, r.priceChangeReasonCd)}
                    {r.markdownRoundSn ? ` ${num(r.markdownRoundSn)}차` : ""}
                  </td>
                  <td>
                    <span className={st.strong ? table.badgeStrong : table.badge}>{st.text}</span>
                    {r.withdrawnAt && <span className={styles.muted}> {label(withdrawals, r.withdrawalReasonCd)}</span>}
                  </td>
                  <td className={table.nowrap}>{r.requestNo ? <Link to={`/products/price-changes/${r.requestNo}`}>{String(r.requestNo)}</Link> : "-"}</td>
                  {onEndChange && (
                    <td>
                      {endChangeable(r) && (
                        <button type="button" className={styles.toolSmall} onClick={() => onEndChange(r)}>
                          종료 바꾸기
                        </button>
                      )}
                    </td>
                  )}
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
      {limit && rows.length > limit && (
        <button type="button" className={form.textLink} onClick={() => setAll(!all)}>
          {all ? "최근 행만" : `모두 보기 (${rows.length}행)`}
        </button>
      )}
    </>
  );
}
