import { useState } from "react";
import { Link, useLocation, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { errorText } from "../../lib/errors";
import { adminDownload } from "../../lib/api";
import { can, useMe } from "../../lib/session";
import { byMe, columnCodes, fetchStyleOptions } from "../../lib/products";
import { fetchPriceRequest, priceUploadFile, priceRowState, targetText, type WithdrawKind } from "../../lib/prices";
import type { Row } from "../../lib/orders";
import { dateTime, num, shortDateTime } from "../../lib/format";
import { label } from "../../config/codes";
import { LimitCompare, type LimitRow } from "./LimitCompare";
import { DecisionDialog, WithdrawDialog } from "./PriceDialogs";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import { Loading } from "../../components/ui/Loading";
import { AiCard } from "../../components/ai/AiCard";
import { AGENT } from "../../lib/ai";

// 관리자 09 가격 변경 요청 상세 (설계 관리자_가격_화면.pdf ③⑤⑥⑦⑧⑨). 결재는 승인 권한이 있고 요청자가 아닌 사람 (PC-48 재확인 A, IM-149).
// 철회는 작성 권한. 최종 판단(재계산·잠금)은 서버가 하고, 화면은 결과를 다시 읽어 보인다.
type Open = { k: "decide"; approve: boolean } | { k: "withdraw"; kind: WithdrawKind; id: string | number; what: string } | null;

export function PriceRequestDetailPage() {
  const { requestNo = "" } = useParams();
  const state = useLocation().state as { notice?: string } | null;
  const { data: me } = useMe();
  const { data: o } = useQuery({ queryKey: ["styleOptions"], queryFn: fetchStyleOptions, staleTime: 60_000 });
  const { data: r, error } = useQuery({ queryKey: ["priceRequest", requestNo], queryFn: () => fetchPriceRequest(requestNo) });
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState<string | null>(state?.notice ?? null);

  const head = (
    <Link to="/products/price-changes" className={styles.back}>
      ← 요청 목록
    </Link>
  );
  if (error) return (<>{head}<p className={form.alert} role="alert">{errorText(error)}</p></>);
  if (!r) return (<>{head}<Loading /></>);

  const approvals = columnCodes(o, "PRD_PRICE_CHANGE_REQUEST.PRICE_CHANGE_APPROVAL_STATUS_CD");
  const types = columnCodes(o, "PRD_PRICE_HIST.PRICE_ROW_TYPE_CD");
  const reasons = columnCodes(o, "PRD_PRICE_HIST.PRICE_CHANGE_REASON_CD");
  const withdrawals = columnCodes(o, "PRD_PRICE_HIST.PRICE_REVOCATION_REASON_CD");
  const endTypes = columnCodes(o, "PRD_PRICE_APPLY_END_CHANGE.APPLY_END_CHANGE_TYPE_CD");
  const endStatuses = columnCodes(o, "PRD_PRICE_APPLY_END_CHANGE.APPLY_END_CHANGE_STATUS_CD");
  const endReasons = columnCodes(o, "PRD_PRICE_APPLY_END_CHANGE.APPLY_END_CHANGE_REASON_CD");
  const limitSources = columnCodes(o, "PRD_PRICE_APPLY_END_CHANGE.DISCOUNT_LIMIT_SOURCE_CD");
  const write = can(me, "PRD_PRICE_CHANGE", "WRITE");
  const approver = can(me, "PRD_PRICE_CHANGE", "APPROVE");
  const mine = byMe("ADMIN", r.requestedByAdminUserId, me?.adminUserId);
  const pending = r.approvalStatusCd === "PENDING" && !r.revokedAt;
  const styleNoOf = new Map(r.rows.map((x) => [Number(x.styleId), String(x.styleNo)]));
  for (const e of r.endChanges) styleNoOf.set(Number(e.styleId), String(e.styleNo));
  const waiting = r.rows.some((x) => !x.appliedAt && !x.revokedAt) || r.endChanges.some((e) => e.applyEndChangeStatusCd === "PENDING");
  const rowState = (x: Row) => priceRowState({ ...x, approvalStatusCd: r.approvalStatusCd });
  const basis = (r.approvalBasis ?? []) as Row[];
  // 수가 아닌 값이 섞인 줄은 견주지 않는다 (표에는 그대로 남는다)
  const limits = basis.map((b): LimitRow => ({ styleNo: styleNoOf.get(Number(b["스타일 ID"])) ?? String(b["스타일 ID"]), rate: Number(b["최대 할인율"] || NaN), limit: Number(b["적용 한도"] || NaN), over: b["한도 초과"] === "Y" })), known = limits.filter((x) => Number.isFinite(x.rate) && Number.isFinite(x.limit));
  const done = (text: string) => (setOpen(null), setNotice(text));

  return (
    <>
      {head}
      <div className={styles.pageHead}>
        <h1 className={styles.title}>
          {r.requestNo} {r.title}{" "}
          {r.revokedAt ? (
            <span className={table.badge}>철회</span>
          ) : (
            <span className={pending ? table.badgeStrong : table.badge}>{label(approvals, r.approvalStatusCd)}</span>
          )}
        </h1>
      </div>
      <p className={styles.sub}>
        요청 {r.requestedByAdminNm ?? r.requestedByAdminUserId} · {dateTime(r.requestedAt)} · 스타일 {num(r.targetStyleCnt)} · 행 {num(r.targetPriceRowCnt)}
        {r.desc && ` · ${r.desc}`}
        {r.uploadFile === true && (
          <>
            {" · 엑셀로 만든 요청 "}
            <button type="button" className={form.textLink} onClick={() => void adminDownload(priceUploadFile(r.requestNo)).catch((e) => setNotice(errorText(e)))}>
              원본 엑셀 받기
            </button>
          </>
        )}
      </p>
      {notice && (
        <p className={form.notice} role="status">
          {notice}
        </p>
      )}

      <LimitCompare rows={known} missing={limits.filter((x) => !known.includes(x)).map((x) => x.styleNo)} />
      <div className={styles.grid}>
        <section className={styles.card} aria-labelledby="sec-basis">
          <h2 id="sec-basis">결재 근거</h2>
          <dl className={table.dl}>
            <dt>요청 최대 할인율</dt>
            <dd>{r.maxRequestedDiscountRt == null ? "-" : `${num(r.maxRequestedDiscountRt)}%`}</dd>
            <dt>특별 할인 스타일</dt>
            <dd>{num(r.overLimitStyleCnt)}</dd>
            <dt>기본 한도</dt>
            <dd>{r.requestDefaultDiscountLimitRt == null ? "-" : `${num(r.requestDefaultDiscountLimitRt)}%`}</dd>
          </dl>
          {basis.length > 0 && (
            <div className={table.wrap}>
              <table className={table.table}>
                <thead>
                  <tr>
                    <th>품번</th>
                    <th className={table.num}>최대 할인율</th>
                    <th>근거 행</th>
                    <th className={table.num}>적용 한도</th>
                    <th>특별 할인</th>
                  </tr>
                </thead>
                <tbody>
                  {basis.map((b) => (
                    <tr key={String(b["스타일 ID"])}>
                      <td>{styleNoOf.get(Number(b["스타일 ID"])) ?? String(b["스타일 ID"])}</td>
                      <td className={table.num}>{String(b["최대 할인율"])}%</td>
                      <td>
                        판매가 #{String(b["판매가 행 ID"])} / 정가 #{String(b["근거 정가 행 ID"] ?? "-")}
                      </td>
                      <td className={table.num}>
                        {String(b["적용 한도"])}% <span className={styles.muted}>{label(limitSources, b["한도 출처"])}</span>
                      </td>
                      <td>{b["한도 초과"] === "Y" ? <span className={table.badgeStrong}>기준 {String(b["기준 한도"] ?? b["적용 한도"])}% 초과</span> : "-"}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
          <p className={form.small}>화면의 %는 표시용이고 서버는 금액을 정수 곱셈으로 비교합니다 (PC-280 A).</p>
        </section>

        <section className={styles.card} aria-labelledby="sec-decide">
          <h2 id="sec-decide">결재</h2>
          <dl className={table.dl}>
            <dt>결재 필요</dt>
            <dd>{r.approvalRequired ? "필요 (특별 할인)" : "불필요"}</dd>
            <dt>결재자 · 일시</dt>
            <dd>{r.approvalDecidedAt ? `${r.approvedByAdminNm ?? r.approvalDecidedByAdminUserId} · ${dateTime(r.approvalDecidedAt)}` : "-"}</dd>
            <dt>의견</dt>
            <dd>{r.approvalComment ?? "-"}</dd>
          </dl>
          {pending && approver && !mine && (
            <div className={styles.tools}>
              <button type="button" className={styles.tool} onClick={() => setOpen({ k: "decide", approve: true })}>
                승인
              </button>
              <button type="button" className={styles.tool} onClick={() => setOpen({ k: "decide", approve: false })}>
                반려
              </button>
            </div>
          )}
          {pending && mine && <p className={styles.muted}>요청한 사람은 결재할 수 없습니다.</p>}
          {pending && !mine && !approver && <p className={styles.muted}>가격 결재 권한이 있는 관리자가 결재합니다.</p>}
          {pending && <p className={form.small}>결재 기한은 가장 이른 적용 시작이고, 지나면 배치가 "결재 기한 경과"로 정리합니다 (PC-63 A).</p>}
        </section>
      </div>

      {pending && <AiCard agentCd={AGENT.PRICE} title="AI 검토" context={{ screenCd: "PRICE_REQUEST", targetNo: requestNo }} examples={["결재 전에 확인할 점을 알려 주세요."]} />}

      <section className={styles.block} aria-labelledby="sec-rows">
        <h2 id="sec-rows">가격 행 {r.rows.length}개</h2>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr>
                <th>번호</th>
                <th>종류</th>
                <th>대상</th>
                <th className={table.num}>금액</th>
                <th>적용 시작 ~ 종료</th>
                <th>사유</th>
                <th>상태</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {r.rows.length === 0 && (
                <tr>
                  <td colSpan={8} className={table.empty}>
                    가격 행 없이 종료 변경만 있는 요청입니다.
                  </td>
                </tr>
              )}
              {r.rows.map((x) => {
                const st = rowState(x);
                const canWithdraw = write && !x.appliedAt && !x.revokedAt && x.priceChangeReasonCd !== "RESTORE";
                return (
                  <tr key={String(x.priceHistId)}>
                    <td>#{String(x.priceHistId)}</td>
                    <td className={table.nowrap}>{label(types, x.priceRowTypeCd)}</td>
                    <td>
                      <Link to={`/products/styles/${x.styleId}`}>{String(x.styleNo)}</Link> · {targetText(x)}
                    </td>
                    <td className={table.num}>{num(x.amount)}</td>
                    <td className={table.nowrap}>
                      {shortDateTime(x.applyStartAt)} ~ {x.applyEndAt ? shortDateTime(x.applyEndAt) : "종료 없음"}
                    </td>
                    <td className={table.nowrap}>
                      {label(reasons, x.priceChangeReasonCd)}
                      {x.markdownRoundSn ? ` ${num(x.markdownRoundSn)}차` : ""}
                    </td>
                    <td>
                      <span className={st.strong ? table.badgeStrong : table.badge}>{st.text}</span>
                      {x.revokedAt && (
                        <div className={styles.muted}>
                          {label(withdrawals, x.withdrawalReasonCd)} · {x.withdrawnByAdminNm ?? "배치"} · {shortDateTime(x.revokedAt)}
                        </div>
                      )}
                      {x.supersededByPriceHistId && <div className={styles.muted}>대체 행 #{String(x.supersededByPriceHistId)}</div>}
                      {x.appliedAt && <div className={styles.muted}>반영 {shortDateTime(x.appliedAt)}</div>}
                    </td>
                    <td>
                      {canWithdraw && (
                        <button type="button" className={styles.toolSmall}
                          onClick={() => setOpen({ k: "withdraw", kind: "row", id: Number(x.priceHistId), what: `#${x.priceHistId} ${x.styleNo} ${targetText(x)} ${num(x.amount)}원` })}>
                          행 철회
                        </button>
                      )}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
        <p className={form.small}>복귀 행은 따로 철회하지 않고 특가를 철회하면 함께 철회됩니다 (PC-292 A).</p>
      </section>

      {r.endChanges.length > 0 && (
        <section className={styles.block} aria-labelledby="sec-ends">
          <h2 id="sec-ends">종료 변경 {r.endChanges.length}개</h2>
          <div className={table.wrap}>
            <table className={table.table}>
              <thead>
                <tr>
                  <th>대상 행</th>
                  <th>변경 전 → 후</th>
                  <th>유형</th>
                  <th>사유</th>
                  <th>반영 마감</th>
                  <th>연장 구간 할인율</th>
                  <th>결과</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {r.endChanges.map((e) => (
                  <tr key={String(e.priceApplyEndChangeId)}>
                    <td>
                      #{String(e.priceHistId)} {String(e.styleNo)} · {e.colorNm ? `컬러 ${e.colorNm}` : "스타일 전체"} · {num(e.salePriceAmt)}
                    </td>
                    <td className={table.nowrap}>
                      {e.beforeApplyEndAt ? shortDateTime(e.beforeApplyEndAt) : "종료 없음"} → {shortDateTime(e.afterApplyEndAt)}
                    </td>
                    <td>{label(endTypes, e.applyEndChangeTypeCd)}</td>
                    <td>
                      {label(endReasons, e.applyEndChangeReasonCd)}
                      {e.applyEndChangeReasonCn ? ` · ${e.applyEndChangeReasonCn}` : ""}
                    </td>
                    <td className={table.nowrap}>{shortDateTime(e.applyDeadlineAt)}</td>
                    <td>
                      {e.extendedMaxDiscountRt == null ? "-" : `${String(e.extendedMaxDiscountRt)}%`}
                      {e.overLimitYn === "Y" && <span className={table.badgeStrong}> 특별 할인</span>}
                    </td>
                    <td>
                      <span className={e.applyEndChangeStatusCd === "PENDING" ? table.badgeStrong : table.badge}>{label(endStatuses, e.applyEndChangeStatusCd)}</span>
                      {e.applyFailureReasonCn && <div className={styles.muted}>{String(e.applyFailureReasonCn)}</div>}
                    </td>
                    <td>
                      {write && e.applyEndChangeStatusCd === "PENDING" && (
                        <button type="button" className={styles.toolSmall}
                          onClick={() => setOpen({ k: "withdraw", kind: "endChange", id: Number(e.priceApplyEndChangeId), what: `종료 변경 #${e.priceApplyEndChangeId}` })}>
                          철회
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}

      <section className={styles.card} aria-labelledby="sec-withdraw">
        <h2 id="sec-withdraw">철회</h2>
        {r.revokedAt ? (
          <dl className={table.dl}>
            <dt>일시 · 관리자</dt>
            <dd>
              {dateTime(r.revokedAt)} · {r.withdrawnByAdminNm ?? "배치"}
            </dd>
            <dt>사유</dt>
            <dd>
              {label(withdrawals, r.withdrawalReasonCd)}
              {r.withdrawalReasonCn ? ` · ${r.withdrawalReasonCn}` : ""}
            </dd>
          </dl>
        ) : write && waiting ? (
          <button type="button" className={styles.tool}
            onClick={() => setOpen({ k: "withdraw", kind: "request", id: r.requestNo, what: `${r.requestNo} ${r.title}의 반영 전 행 전부` })}>
            요청 전체 철회
          </button>
        ) : (
          <p className={styles.muted}>{waiting ? "철회는 가격 변경 작성 권한이 있는 관리자가 합니다." : "반영 전 행이 없어 철회할 것이 없습니다."}</p>
        )}
      </section>

      {open?.k === "decide" && (
        <DecisionDialog requestNo={r.requestNo} approve={open.approve} overLimit={Number(r.overLimitStyleCnt ?? 0)} onClose={() => setOpen(null)} onDone={done} />
      )}
      {open?.k === "withdraw" && (
        <WithdrawDialog options={o} kind={open.kind} id={open.id} requestNo={r.requestNo} what={open.what} onClose={() => setOpen(null)} onDone={done} />
      )}
    </>
  );
}
