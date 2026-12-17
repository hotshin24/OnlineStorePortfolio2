import { Fragment, useState } from "react";
import { Link, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import {
  approvedBasicEditable, colorEditable, columnCodes, fetchStyle, fetchStyleOptions, groupCodes, HIST_COLUMN, parseJson, styleEditable, type ColorRow,
} from "../../lib/products";
import type { Row } from "../../lib/orders";
import { date, dateTime, num, won } from "../../lib/format";
import { label } from "../../config/codes";
import { ColorDialog, DecisionDialog, InspectionDialog, SaleDetailDialog, SkuDialog, StageDialog, StyleBasicDialog } from "./StyleDialogs";
import { ContentDialog } from "./ContentDialog";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import own from "./Products.module.css";

// 관리자 07 스타일 상세 (설계 관리자_상품_화면.pdf ①~⑫, 구현 IM-594 A): 구역을 읽기로 보이고 구역마다 [편집] 창 하나.
// 단추는 권한·상태로 보이고 최종 판단은 서버. 미디어·수정 검수·판매 상태·세트 구성은 관리자 08, 가격 변경 요청은 관리자 09.
type Open =
  | { k: "basic" } | { k: "sale" } | { k: "content" } | { k: "stage" } | { k: "inspect" }
  | { k: "decide"; target: "style" | "color"; id: number; name: string; approve: boolean }
  | { k: "color"; color?: Row } | { k: "sku"; color: ColorRow; sku?: Row }
  | null;

const yn = (v: unknown) => (v === "Y" ? "Y" : "N");

export function StyleDetailPage() {
  const { styleId: id = "" } = useParams();
  const { data: me } = useMe();
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const { data: o } = useQuery({ queryKey: ["styleOptions"], queryFn: fetchStyleOptions, staleTime: 60_000 });
  const { data, error } = useQuery({ queryKey: ["style", id], queryFn: () => fetchStyle(id) });
  const back = (
    <Link to="/products/styles" className={styles.back}>
      ← 스타일 목록
    </Link>
  );
  if (!data)
    return (
      <>
        {back}
        {error ? (
          <p className={form.alert} role="alert">
            {errorText(error)}
          </p>
        ) : (
          <p className={form.small}>불러오는 중…</p>
        )}
      </>
    );

  const s = data.style;
  const n = data.names;
  const write = can(me, "PRD_STYLE", "WRITE");
  const approver = can(me, "PRD_STYLE", "APPROVE");
  const editable = styleEditable(s);
  const status = String(s.REGISTRATION_STATUS_CD);
  const stages = columnCodes(o, "PRD_STYLE.STYLE_STAGE_CD");
  const statuses = columnCodes(o, "PRD_STYLE.REGISTRATION_STATUS_CD");
  const sales = columnCodes(o, "PRD_STYLE.SALE_STATUS_CD");
  const mine = (typeCd: unknown, by: unknown) => typeCd === "ADMIN" && String(by) === String(me?.adminUserId);
  const requestedByMe = !!data.inspectionRequestedBy && mine(data.inspectionRequestedBy.typeCd, data.inspectionRequestedBy.id);
  const canRequest = write && editable && s.STYLE_STAGE_CD === "SALES_REGISTRATION" && data.missing.length === 0;
  const sizes = [...new Set(data.colors.flatMap((c) => c.SKUS.map((k) => String(k.SIZE_CD))))];
  const sizeOrder = groupCodes(o, n.SIZE_SYSTEM_CD as string).map(([c]) => c);
  sizes.sort((a, b) => sizeOrder.indexOf(a) - sizeOrder.indexOf(b));
  const content = data.content;
  const notice2 = parseJson<Record<string, unknown>>(content.ITEM_NOTICE_JSON, {});
  const measure = parseJson<Record<string, unknown>>(content.SIZE_MEASUREMENT_JSON, {});
  const tags = parseJson<string[]>(content.TAG_JSON, []);
  const done = (text: string) => (setOpen(null), setNotice(text));
  const histLabel = (h: Row, v: unknown) => {
    if (v === null || v === undefined) return "-";
    if (h.STATUS_COLUMN_NM === "STYLE_STAGE_CD") return label(stages, v);
    if (h.STATUS_COLUMN_NM === "REGISTRATION_STATUS_CD") return label(statuses, v);
    if (h.STATUS_COLUMN_NM === "SALE_STATUS_CD") return label(sales, v);
    return v === "APPROVED" ? "승인" : v === "REJECTED" ? "반려" : String(v);
  };
  const colorName = (id: unknown) => {
    const c = data.colors.find((x) => String(x.STYLE_COLOR_ID) === String(id));
    return c ? `${c.COLOR_CD} ${c.COLOR_DISPLAY_NM}` : `컬러 #${id}`;
  };

  return (
    <>
      {back}
      <div className={styles.head}>
        <h1 className={styles.title}>
          {s.STYLE_NO} {s.STYLE_NM}
          <span className={table.badge}>{label(stages, s.STYLE_STAGE_CD)}</span>
          <span className={status === "INSPECTION_REQUESTED" ? table.badgeStrong : table.badge}>{label(statuses, s.REGISTRATION_STATUS_CD)}</span>
          <span className={table.badge}>{label(sales, s.SALE_STATUS_CD)}</span>
        </h1>
        <p className={styles.sub}>
          {n.BRAND_NM} · {n.SEASON_CD} {n.SEASON_NM} · {n.CATEGORY_PATH_NM} · 담당 MD {n.RESPONSIBLE_MD_ADMIN_NM ?? "-"} · 행 버전 {num(s.ROW_VERSION_NO)}
        </p>
      </div>
      {notice && (
        <p className={form.notice} role="status">
          {notice}
        </p>
      )}

      <section className={styles.card} aria-labelledby="sec-flow">
        <h2 id="sec-flow">검수</h2>
        {editable && data.missing.length > 0 && (
          <div className={form.alert} role="note">
            <b>검수 요청 전에 채울 것 {data.missing.length}개</b>
            <ul>
              {data.missing.map((x) => (
                <li key={x}>{x.replace(/컬러 (\d+) /, (_m, cid) => `${colorName(cid)} `)}</li>
              ))}
            </ul>
          </div>
        )}
        {!data.priceReady && (
          <p className={form.small}>최초 가격이 아직 반영되지 않았습니다. 승인 전에 가격 변경 요청으로 정가·판매가를 넣어야 합니다 (가격 화면은 관리자 09).</p>
        )}
        <ol className={styles.steps}>
          <li className={s.STYLE_STAGE_CD === "SALES_REGISTRATION" ? styles.stepDone : styles.stepOn}>
            <span>① 단계 {label(stages, s.STYLE_STAGE_CD)}</span>
            {write && editable && s.STYLE_STAGE_CD !== "SALES_REGISTRATION" && s.STYLE_STAGE_CD !== "DROPPED" && (
              <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "stage" })}>
                단계 바꾸기
              </button>
            )}
          </li>
          <li className={status === "INSPECTION_REQUESTED" || status === "APPROVED" ? styles.stepDone : editable && s.STYLE_STAGE_CD === "SALES_REGISTRATION" ? styles.stepOn : undefined}>
            <span>② 검수 요청{status === "REJECTED" ? " (반려됨, 고친 뒤 다시)" : ""}</span>
            {write && editable && s.STYLE_STAGE_CD === "SALES_REGISTRATION" && (
              <button type="button" className={styles.toolSmall} disabled={!canRequest} onClick={() => setOpen({ k: "inspect" })}>
                검수 요청
              </button>
            )}
            {write && editable && s.STYLE_STAGE_CD !== "SALES_REGISTRATION" && <span className={styles.muted}>판매 등록 단계에서 요청합니다</span>}
          </li>
          <li className={status === "APPROVED" ? styles.stepDone : status === "INSPECTION_REQUESTED" ? styles.stepOn : undefined}>
            <span>③ 승인·반려</span>
            {approver && status === "INSPECTION_REQUESTED" && !requestedByMe && (
              <>
                <button type="button" className={styles.toolSmall} disabled={!data.priceReady}
                  onClick={() => setOpen({ k: "decide", target: "style", id: Number(s.STYLE_ID), name: `${s.STYLE_NO} ${s.STYLE_NM}`, approve: true })}>
                  승인
                </button>
                <button type="button" className={styles.toolSmall}
                  onClick={() => setOpen({ k: "decide", target: "style", id: Number(s.STYLE_ID), name: `${s.STYLE_NO} ${s.STYLE_NM}`, approve: false })}>
                  반려
                </button>
              </>
            )}
            {status === "INSPECTION_REQUESTED" && requestedByMe && <span className={styles.muted}>검수를 요청한 사람은 승인할 수 없습니다</span>}
            {status === "INSPECTION_REQUESTED" && !approver && <span className={styles.muted}>승인 권한자가 합니다</span>}
            {s.FIRST_REGISTRATION_APPROVED_AT && <span className={styles.muted}>최초 승인 {dateTime(s.FIRST_REGISTRATION_APPROVED_AT)}</span>}
          </li>
          <li className={s.FIRST_DISPLAYED_AT ? styles.stepDone : undefined}>
            <span>④ 공개</span>
            <span className={styles.muted}>{s.FIRST_DISPLAYED_AT ? `최초 공개 ${dateTime(s.FIRST_DISPLAYED_AT)}` : "승인 뒤 공개 시작 시각에 공개 배치가 공개합니다"}</span>
          </li>
        </ol>
      </section>

      <div className={`${styles.grid} ${styles.gapTop}`}>
        <section className={styles.card} aria-labelledby="sec-basic">
          <h2 id="sec-basic">기본 정보·판매 기간</h2>
          <dl className={table.dl}>
            <dt>성별 · 운영</dt>
            <dd>
              {label(columnCodes(o, "PRD_STYLE.TARGET_GENDER_CD"), s.TARGET_GENDER_CD)} · {label(columnCodes(o, "PRD_STYLE.STYLE_OPERATION_TYPE_CD"), s.STYLE_OPERATION_TYPE_CD)}
            </dd>
            <dt>구성 · 과세</dt>
            <dd>
              {label(columnCodes(o, "PRD_STYLE.STYLE_COMPOSITION_TYPE_CD"), s.STYLE_COMPOSITION_TYPE_CD)} {num(s.PIECE_QTY)}벌 ·{" "}
              {label(columnCodes(o, "PRD_STYLE.TAXATION_TYPE_CD"), s.TAXATION_TYPE_CD)}
            </dd>
            <dt>판매</dt>
            <dd>
              {dateTime(s.SALE_START_AT)} ~ {s.SALE_END_AT ? dateTime(s.SALE_END_AT) : "종료 없음"}
            </dd>
            <dt>공개 시작</dt>
            <dd>{s.DISPLAY_START_AT ? dateTime(s.DISPLAY_START_AT) : "판매 시작과 같음"}</dd>
            <dt>채널</dt>
            <dd>
              PC {yn(s.PC_EXPOSURE_YN)} · 모바일 웹 {yn(s.MOBILE_WEB_EXPOSURE_YN)} · 앱 {yn(s.APP_EXPOSURE_YN)}
            </dd>
          </dl>
          {write && (editable || approvedBasicEditable(s)) && (
            <button type="button" className={styles.tool} onClick={() => setOpen({ k: "basic" })}>
              편집
            </button>
          )}
        </section>
        <section className={styles.card} aria-labelledby="sec-sale">
          <h2 id="sec-sale">판매 조건</h2>
          <dl className={table.dl}>
            <dt>구매 대상</dt>
            <dd>
              {label(columnCodes(o, "PRD_STYLE_SALE_DETAIL.PURCHASE_TARGET_CD"), data.saleDetail.PURCHASE_TARGET_CD)}
              {data.saleDetail.MIN_PURCHASE_GRADE_CD && ` · ${label(groupCodes(o, "MEMBER_GRADE"), data.saleDetail.MIN_PURCHASE_GRADE_CD)} 이상`}
            </dd>
            <dt>한도</dt>
            <dd>
              1회 {data.saleDetail.PER_ORDER_LIMIT_QTY ?? "-"} · 1일 {data.saleDetail.DAILY_LIMIT_QTY ?? "-"} · 누적 {data.saleDetail.PER_MEMBER_TOTAL_LIMIT_QTY ?? "-"}
            </dd>
            <dt>혜택 제외</dt>
            <dd>
              {[["쿠폰", "COUPON_EXCLUDED_YN"], ["적립금 사용", "POINT_USE_EXCLUDED_YN"], ["적립", "POINT_EARN_EXCLUDED_YN"], ["임직원 할인", "EMPLOYEE_DISCOUNT_EXCLUDED_YN"], ["등급 할인", "GRADE_DISCOUNT_EXCLUDED_YN"]]
                .filter(([, k]) => data.saleDetail[k] === "Y").map(([nm]) => nm).join(", ") || "없음"}
            </dd>
            <dt>청약철회 제한</dt>
            <dd>{label(columnCodes(o, "PRD_STYLE_SALE_DETAIL.WITHDRAWAL_RESTRICTION_CD"), data.saleDetail.WITHDRAWAL_RESTRICTION_CD)}</dd>
            <dt>배송</dt>
            <dd>
              {label(columnCodes(o, "PRD_STYLE_SALE_DETAIL.DELIVERY_TYPE_CD"), data.saleDetail.DELIVERY_TYPE_CD)} · 묶음 {yn(data.saleDetail.BUNDLE_DELIVERY_YN)} · 박스{" "}
              {label(columnCodes(o, "PRD_STYLE_SALE_DETAIL.BOX_SIZE_CD"), data.saleDetail.BOX_SIZE_CD)}
            </dd>
          </dl>
          {write && editable && (
            <button type="button" className={styles.tool} onClick={() => setOpen({ k: "sale" })}>
              편집
            </button>
          )}
        </section>
      </div>

      <section className={styles.block} aria-labelledby="sec-color">
        <div className={styles.countRow}>
          <h2 id="sec-color">컬러 {data.colors.length}개 · SKU {num(data.colors.reduce((a, c) => a + c.SKUS.length, 0))}개</h2>
          {write && s.STYLE_STAGE_CD !== "DROPPED" && status !== "INSPECTION_REQUESTED" && status !== "MODIFICATION_REQUESTED" && (
            <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "color" })}>
              컬러 추가
            </button>
          )}
        </div>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr>
                <th>컬러</th>
                <th>SKU · 사이즈</th>
                <th>바코드</th>
                <th>승인</th>
                <th>노출</th>
                <th>판매</th>
                <th>일정 예외 · 출고 예정</th>
                <th className={table.num}>판매가 · 추가 금액</th>
                <th className={table.num}>1회 한도</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {data.colors.length === 0 && (
                <tr>
                  <td colSpan={10} className={table.empty}>
                    아직 컬러가 없습니다. 컬러를 더하고 컬러마다 SKU를 1개 이상 더하세요.
                  </td>
                </tr>
              )}
              {data.colors.map((c) => {
                const later = !!s.FIRST_REGISTRATION_APPROVED_AT && !c.FIRST_APPROVED_AT;
                const full = colorEditable(s, c);
                return (
                  <Fragment key={String(c.STYLE_COLOR_ID)}>
                    <tr>
                      <td>
                        <span aria-hidden className={own.swatch} style={{ background: String(c.COLOR_SWATCH_HEX_VAL ?? c.COLOR_HEX_VAL ?? "transparent") }} />
                        <b>{c.COLOR_CD}</b> {c.COLOR_DISPLAY_NM}
                      </td>
                      <td>{c.SKUS.length}개</td>
                      <td />
                      <td>{c.FIRST_APPROVED_AT ? date(c.FIRST_APPROVED_AT) : later ? <span className={table.badgeStrong}>승인 대기</span> : "스타일과 함께"}</td>
                      <td>{yn(c.DISPLAY_YN)}</td>
                      <td>{label(sales, c.SALE_STATUS_CD)}</td>
                      <td>
                        {c.SALE_START_AT && `판매 ${dateTime(c.SALE_START_AT)} `}
                        {c.PREORDER_YN === "Y" && "예약 "}
                        {c.SHIPMENT_EXPECTED_DT && `출고 ${date(c.SHIPMENT_EXPECTED_DT)}~${date(c.SHIPMENT_EXPECTED_END_DT)}`}
                        {!c.SALE_START_AT && c.PREORDER_YN !== "Y" && !c.SHIPMENT_EXPECTED_DT && "-"}
                      </td>
                      <td className={table.num}>{c.CURRENT_SALE_PRICE_AMT ? won(c.CURRENT_SALE_PRICE_AMT) : ""}</td>
                      <td />
                      <td>
                        <div className={styles.rowTools}>
                          {write && (
                            <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "color", color: c })}>
                              편집
                            </button>
                          )}
                          {write && full && (
                            <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "sku", color: c })}>
                              SKU 추가
                            </button>
                          )}
                          {approver && later && !mine(c.CREATED_BY_TYPE_CD, c.CREATED_BY) && (
                            <>
                              <button type="button" className={styles.toolSmall}
                                onClick={() => setOpen({ k: "decide", target: "color", id: Number(c.STYLE_COLOR_ID), name: `${s.STYLE_NO} ${c.COLOR_CD} ${c.COLOR_DISPLAY_NM}`, approve: true })}>
                                승인
                              </button>
                              <button type="button" className={styles.toolSmall}
                                onClick={() => setOpen({ k: "decide", target: "color", id: Number(c.STYLE_COLOR_ID), name: `${s.STYLE_NO} ${c.COLOR_CD} ${c.COLOR_DISPLAY_NM}`, approve: false })}>
                                반려
                              </button>
                            </>
                          )}
                          {later && mine(c.CREATED_BY_TYPE_CD, c.CREATED_BY) && <span className={styles.muted}>더한 사람은 승인할 수 없습니다</span>}
                        </div>
                      </td>
                    </tr>
                    {c.SKUS.map((k) => (
                      <tr key={String(k.SKU_ID)}>
                        <td />
                        <td>
                          {k.SIZE_CD} <span className={styles.muted}>{k.SKU_NO}</span>
                        </td>
                        <td>{k.BARCODE_NO ?? "-"}</td>
                        <td />
                        <td>{yn(k.DISPLAY_YN)}</td>
                        <td>{label(sales, k.SALE_STATUS_CD)}</td>
                        <td>{k.SHIPMENT_EXPECTED_DT ? `출고 ${date(k.SHIPMENT_EXPECTED_DT)}~${date(k.SHIPMENT_EXPECTED_END_DT)}` : k.SALE_START_AT ? `판매 ${dateTime(k.SALE_START_AT)}` : "-"}</td>
                        <td className={table.num}>{Number(k.EXTRA_PRICE_AMT ?? 0) > 0 ? won(k.EXTRA_PRICE_AMT) : "0"}</td>
                        <td className={table.num}>{k.PER_ORDER_LIMIT_QTY ?? "-"}</td>
                        <td>
                          {write && (
                            <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "sku", color: c, sku: k })}>
                              편집
                            </button>
                          )}
                        </td>
                      </tr>
                    ))}
                  </Fragment>
                );
              })}
            </tbody>
          </table>
        </div>
      </section>

      <section className={styles.block} aria-labelledby="sec-content">
        <div className={styles.countRow}>
          <h2 id="sec-content">상세 콘텐츠</h2>
          {write && editable && (
            <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "content" })}>
              편집
            </button>
          )}
        </div>
        <div className={styles.grid}>
          <div className={styles.card}>
            <dl className={table.dl}>
              <dt>제조자 · 수입자</dt>
              <dd>
                {String(content.MANUFACTURER_NM ?? "-")} · {String(content.IMPORTER_NM ?? "-")}
              </dd>
              <dt>제조국</dt>
              <dd>{parseJson<string[]>(content.MANUFACTURING_COUNTRY_JSON, []).join(", ") || "-"}</dd>
              {Object.entries(notice2).map(([k, v]) => (
                <Fragment key={k}>
                  <dt>{k}</dt>
                  <dd>{String(v)}</dd>
                </Fragment>
              ))}
              <dt>세탁 기호</dt>
              <dd>
                {parseJson<string[]>(content.CARE_SYMBOL_JSON, []).map((x) => label(groupCodes(o, "CARE_SYMBOL"), x)).join(", ") || "-"}
              </dd>
            </dl>
          </div>
          <div className={styles.card}>
            <dl className={table.dl}>
              <dt>실측</dt>
              <dd>{Object.keys(measure).length ? `${[...sizes.filter((z) => z in measure), ...Object.keys(measure).filter((z) => !sizes.includes(z))].join(", ")} 사이즈` : "-"}</dd>
              <dt>핏 · 두께감</dt>
              <dd>
                {label(columnCodes(o, "PRD_STYLE_CONTENT.FIT_CD"), content.FIT_CD)} · {label(columnCodes(o, "PRD_STYLE_CONTENT.THICKNESS_CD"), content.THICKNESS_CD)}
              </dd>
              <dt>상세 속성</dt>
              <dd>
                {Object.entries(parseJson<Record<string, unknown>>(content.DETAIL_ATTRIBUTE_JSON, {})).map(([k, v]) => `${k} ${v}`).join(", ") || "-"}
              </dd>
              <dt>요약</dt>
              <dd>{String(content.SUMMARY_DESC ?? "-")}</dd>
              <dt>태그</dt>
              <dd>{tags.map((t) => `#${t}`).join(" ") || "-"}</dd>
            </dl>
          </div>
        </div>
      </section>

      <div className={styles.grid}>
        <section className={styles.card} aria-labelledby="sec-price">
          <h2 id="sec-price">가격</h2>
          <dl className={table.dl}>
            <dt>정가</dt>
            <dd>{won(s.LIST_PRICE_AMT)}</dd>
            <dt>판매가</dt>
            <dd>
              {won(s.CURRENT_SALE_PRICE_AMT)}
              {s.CURRENT_PRICE_APPLY_END_AT && ` (~${dateTime(s.CURRENT_PRICE_APPLY_END_AT)})`}
            </dd>
          </dl>
          <p className={form.small}>가격은 가격 변경 요청으로만 바뀝니다 (관리자 09에서 화면을 만듭니다).</p>
        </section>
        <section className={styles.card} aria-labelledby="sec-media">
          <h2 id="sec-media">이미지·영상 {data.media.length}개</h2>
          <div className={styles.rowTools}>
            {data.media.slice(0, 8).map((x) =>
              x.MEDIA_KIND_CD === "IMAGE" && x.MEDIA_URL ? (
                <img key={String(x.STYLE_MEDIA_ID)} src={String(x.MEDIA_URL)} alt={String(x.ALTERNATIVE_TEXT_CN ?? x.MEDIA_TITLE_NM ?? "")} className={own.thumb} />
              ) : null,
            )}
          </div>
          <p className={form.small}>
            검수 통과 {data.media.filter((x) => x.FILE_REVIEW_STATUS_CD === "PASSED").length} · 검수 대기 {data.media.filter((x) => x.FILE_REVIEW_STATUS_CD === "PENDING").length}. 올리기·검수는 관리자 08입니다.
          </p>
        </section>
      </div>

      <section className={styles.block} aria-labelledby="sec-hist">
        <h2 id="sec-hist">변경 이력</h2>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr>
                <th>일시</th>
                <th>대상</th>
                <th>항목</th>
                <th>변경</th>
                <th>사유·의견</th>
                <th>처리</th>
              </tr>
            </thead>
            <tbody>
              {data.history.length === 0 && (
                <tr>
                  <td colSpan={6} className={table.empty}>
                    아직 상태가 바뀐 적이 없습니다.
                  </td>
                </tr>
              )}
              {[...data.history].reverse().map((h) => (
                <tr key={String(h.STATUS_HIST_ID)}>
                  <td className={table.nowrap}>{dateTime(h.CHANGED_AT)}</td>
                  <td>{h.TARGET_TABLE_NM === "PRD_STYLE" ? "스타일" : colorName(h.TARGET_ID)}</td>
                  <td>{HIST_COLUMN[String(h.STATUS_COLUMN_NM)] ?? h.STATUS_COLUMN_NM}</td>
                  <td>
                    {histLabel(h, h.BEFORE_STATUS_CD)} → <b>{histLabel(h, h.AFTER_STATUS_CD)}</b>
                  </td>
                  <td>{h.CHANGE_REASON_DESC ?? "-"}</td>
                  <td>{h.CREATED_BY_ADMIN_NM ?? `${h.CREATED_BY_TYPE_CD} ${h.CREATED_BY}`}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      {open?.k === "basic" && <StyleBasicDialog options={o} style={s} onClose={() => setOpen(null)} onDone={(_id, text) => done(text)} />}
      {open?.k === "sale" && <SaleDetailDialog options={o} style={s} detail={data.saleDetail} onClose={() => setOpen(null)} onDone={done} />}
      {open?.k === "content" && <ContentDialog options={o} style={s} content={content} names={n} sizes={sizes} onClose={() => setOpen(null)} onDone={done} />}
      {open?.k === "stage" && <StageDialog options={o} style={s} onClose={() => setOpen(null)} onDone={done} />}
      {open?.k === "inspect" && <InspectionDialog style={s} onClose={() => setOpen(null)} onDone={done} />}
      {open?.k === "decide" && <DecisionDialog {...open} onClose={() => setOpen(null)} onDone={done} />}
      {open?.k === "color" && <ColorDialog options={o} style={s} color={open.color} onClose={() => setOpen(null)} onDone={done} />}
      {open?.k === "sku" && (
        <SkuDialog options={o} style={s} color={open.color} sku={open.sku} sizeSystem={(n.SIZE_SYSTEM_CD as string) ?? null} onClose={() => setOpen(null)} onDone={done} />
      )}
    </>
  );
}
