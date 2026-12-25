import { useEffect, useRef, useState, type ReactNode } from "react";
import { Link, useLocation, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import {
  label, REVIEW_HIDDEN_REASON, REVIEW_MODERATION_STATE, REVIEW_MODERATION_TRIGGER, REVIEW_OBJECTION_RESULT, REVIEW_PHOTO_INSPECTION, REVIEW_REPORT_RESULT, REVIEW_SIZE_FEEDBACK, REVIEW_STATUS,
} from "../../config/codes";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { date, dateTime, num } from "../../lib/format";
import { fetchReview, photoSrc, reviewCall, targetName, useReviewAction, type ReviewAction, type ReviewPhoto, type ReviewReport } from "../../lib/reviews";
import { can, useMe } from "../../lib/session";
import { HideDialog, ObjectionDialog, PhotoDialog, ReportDialog, RepublishDialog } from "./ReviewDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Reviews.module.css";

// 상품평 상세 (22번, 태그 트리 01 3-5). 단추와 막힌 까닭은 서버의 actions대로. 권한이 없는 처리는 단추를 보이지 않는다(저장할 때 서버가 다시 검사).
type Open = { k: "hide" | "delete" | "republish" | "report" } | { k: "objection"; id: number } | { k: "photo"; id: number } | { k: "view"; id: number } | null;

export function ReviewDetailPage() {
  const { reviewId = "" } = useParams();
  const { hash } = useLocation();
  const reason = useAccessReason();
  const ready = reasonReady(reason);
  const { data: me } = useMe();
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const { data: d, error } = useQuery({ queryKey: ["review", reviewId, reason?.code, reason?.desc], queryFn: () => fetchReview(reviewId, reason!), enabled: ready });
  const showing = useRef<ReviewPhoto | null>(null);
  const show = useReviewAction(() => reviewCall(d!.reviewId, `media/${showing.current!.mediaId}/show`, { rowVersion: d!.rowVersion }), () => setNotice("사진을 다시 보이게 했습니다."));

  const moved = useRef(false);
  useEffect(() => {
    if (!d || !hash || moved.current) return;
    moved.current = true;
    document.getElementById(hash.slice(1))?.scrollIntoView({ block: "start" });
  }, [d, hash]);

  const title = (badge?: ReactNode) => (
    <>
      <Link to="/reviews" className={styles.back}>← 상품평 목록</Link>
      <div className={`${styles.head} ${styles.pageHead}`}>
        <h1 className={styles.title}>상품평 {reviewId} {badge}</h1>
        <AccessReasonBar />
      </div>
    </>
  );
  if (!ready) return <>{title()}<p className={form.small}>열람 사유를 고르면 내용이 보입니다.</p></>;
  if (error && !d) return <>{title()}<p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "상품평을 찾을 수 없습니다." : errorText(error)}</p></>;
  if (!d) return <>{title()}<Loading /></>;

  const close = () => setOpen(null);
  const done = (text: string) => {
    setNotice(text);
    close();
  };
  const act = (n: ReviewAction["action"]) => d.actions.find((a) => a.action === n && a.reason !== "NO_PERMISSION");
  const button = (n: ReviewAction["action"], text: string, run: () => void) => {
    const a = act(n);
    return a && <button key={n} type="button" className={styles.toolSmall} disabled={!a.allowed} aria-describedby={a.allowed ? undefined : `why-${n}`} onClick={run}>{text}</button>;
  };
  const why = (list: [ReviewAction["action"], string][]) =>
    list.map(([n, text]) => {
      const a = act(n);
      return a && !a.allowed && <p key={n} id={`why-${n}`} className={form.small}>{text}: {a.message ?? "지금은 할 수 없습니다."}</p>;
    });
  // 숨긴 사진은 권한이 있는 사람이 까닭을 고른 뒤에만 보고 열람 이력이 남는다(PM-434 A, PM-436 A). 그 API가 생기기 전에는 그림을 부르지 않는다
  const visible = (p: ReviewPhoto) => p.inspection === "PASSED" && p.status === "PUBLISHED";
  const readable = d.photos.filter(visible);
  const canPhoto = act("PHOTO_HIDE");
  const mod = open?.k === "objection" ? d.moderations.find((x) => x.moderationId === open.id) : undefined;
  const photo = open?.k === "photo" ? d.photos.find((x) => x.mediaId === open.id) : undefined;

  const reports = d.reports.filter((r) => r.target !== "SELLER_REPLY");   // 판매자 답글은 아직 열지 않음
  const [current, before] = [reports.filter((r) => !r.beforeLastEdit), reports.filter((r) => r.beforeLastEdit)];
  const reportTable = (list: ReviewReport[], name: string) => (
    <div className={table.wrap} tabIndex={0} role="region" aria-label={name}>
      <table className={table.table}>
        <thead><tr><th>신고 일시</th><th>대상</th><th>사유</th><th>신고한 회원</th><th>결과</th></tr></thead>
        <tbody>
          {list.map((r) => (
            <tr key={r.reportId}>
              <td className={table.nowrap}>{dateTime(r.reportedAt)}</td>
              <td className={table.nowrap}>{targetName(r, d)}</td>
              <td>{label(REVIEW_HIDDEN_REASON, r.reason)}{r.detail && <div className={styles.muted}>{r.detail}</div>}</td>
              <td className={table.nowrap}>{r.reporterMemberNo ?? "-"}</td>
              <td>{label(REVIEW_REPORT_RESULT, r.result)}{r.falseReport && <span className={table.badge}>거짓 신고</span>}{r.processedAt && <div className={styles.muted}>{r.processedByAdminName ?? "자동"} · {dateTime(r.processedAt)}{r.comment && ` · ${r.comment}`}</div>}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );

  return (
    <>
      {title(<span className={d.status === "PUBLISHED" ? table.badge : table.badgeStrong}>{label(REVIEW_STATUS, d.status)}</span>)}
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {(show.error || error) && <p className={form.alert} role="alert">{errorText(show.error ?? error)}</p>}
      <div className={own.stack}>
        <SectionCard title="내용" tools={<>{button("HIDE", "숨기기", () => setOpen({ k: "hide" }))}{button("REPUBLISH", "다시 게시", () => setOpen({ k: "republish" }))}{button("DELETE", "관리자 삭제", () => setOpen({ k: "delete" }))}</>}>
          {why([["HIDE", "숨기기"], ["REPUBLISH", "다시 게시"], ["DELETE", "관리자 삭제"]])}
          {d.status === "HIDDEN" && d.remainingHoldReasons.length > 0 && <p className={form.notice}>숨김 까닭: {d.remainingHoldReasons.map((x) => label(REVIEW_HIDDEN_REASON, x)).join(", ")}</p>}
          <InfoList rows={[
            ["상품", <>{can(me, "PRD_STYLE") ? <Link to={`/products/styles/${d.product.styleId}`}>{d.product.productName}</Link> : d.product.productName} ({d.product.styleNo})</>],
            ["산 옵션", `${d.product.colorName}${d.product.sizeName ? ` / ${d.product.sizeName}` : ""}`],
            ...(d.order ? [["주문", <>{can(me, "ORD_ORDER") ? <Link to={`/orders/${d.order.orderNo}`}>{d.order.orderNo}</Link> : d.order.orderNo} · 배송 완료 {date(d.order.deliveredAt)} · 남은 수량 {d.order.remainingQty}</>] as [string, ReactNode]] : []),
            ["별점", `${d.rating}점`], ["사이즈 체감", label(REVIEW_SIZE_FEEDBACK, d.sizeFeedback)], ["작성", `${dateTime(d.createdAt)}${d.editCount > 0 ? ` · ${d.editCount}번 고침 (마지막 ${dateTime(d.editedAt)})` : ""}`],
            ["도움돼요", num(d.helpfulCount)], ...(d.compensationText ? [["대가 표시", d.compensationText] as [string, ReactNode]] : []),
          ]} />
          {d.body === null ? <p className={styles.muted}>보관 기간이 지나 내용을 비웠습니다.</p> : <p className={own.text}>{d.body}</p>}
        </SectionCard>

        <SectionCard title="사진">
          {canPhoto && !canPhoto.allowed && d.photos.length > 0 && <p id="why-PHOTO_HIDE" className={form.small}>{canPhoto.message}</p>}
          {d.photos.length === 0 && <p className={styles.muted}>사진이 없습니다.</p>}
          <ul className={own.photos}>
            {d.photos.map((p, n) => (
              <li key={p.mediaId}>
                {visible(p) ? (
                  <button type="button" className={own.thumb} aria-label={`사진 ${n + 1} 크게 보기`} onClick={() => setOpen({ k: "view", id: p.mediaId })}>
                    <img src={photoSrc(d.reviewId, p.mediaId)} alt="" width={p.width} height={p.height} loading="lazy" />
                  </button>
                ) : (
                  <div className={own.noPhoto}>{p.inspection === "PASSED" ? "숨긴 사진" : label(REVIEW_PHOTO_INSPECTION, p.inspection)}</div>
                )}
                {p.status === "HIDDEN" && <p className={form.small}><span className={table.badgeStrong}>숨김</span> {label(REVIEW_HIDDEN_REASON, p.hiddenReason)} · {p.hiddenByAdminName ?? "자동"}</p>}
                {p.openReportMembers > 0 && <p className={form.small}>신고한 회원 {p.openReportMembers}명</p>}
                {canPhoto && p.status === "HIDDEN" && p.showBlockedReason && <p id={`show-${p.mediaId}`} className={form.small}>{p.showBlockedReason}</p>}
                {canPhoto && p.inspection === "PASSED" && (
                  <button type="button" className={styles.toolSmall} disabled={!canPhoto.allowed || show.isPending || (p.status === "HIDDEN" && !!p.showBlockedReason)} aria-describedby={p.status === "HIDDEN" && p.showBlockedReason ? `show-${p.mediaId}` : undefined} aria-label={`사진 ${n + 1} ${p.status === "HIDDEN" ? "다시 보이기" : "숨기기"}`}
                    onClick={() => { if (p.status === "HIDDEN") { showing.current = p; show.mutate(undefined); } else setOpen({ k: "photo", id: p.mediaId }); }}>
                    {p.status === "HIDDEN" ? "다시 보이기" : "숨기기"}
                  </button>
                )}
              </li>
            ))}
          </ul>
        </SectionCard>

        <div id="reports">
          <SectionCard title="신고" tools={button("REPORT_PROCESS", "신고 처리", () => setOpen({ k: "report" }))}>
            {why([["REPORT_PROCESS", "신고 처리"]])}
            {d.reports.length === 0 && <p className={styles.muted}>신고가 없습니다.</p>}
            {current.length > 0 && reportTable(current, "지금 글과 사진의 신고")}
            {before.length > 0 && (
              <details className={styles.gapTop}>
                <summary className={form.small}>글을 고치기 전의 신고 {before.length}건</summary>
                {reportTable(before, "글을 고치기 전의 신고")}
              </details>
            )}
          </SectionCard>
        </div>

        <div id="moderation">
          <SectionCard title="숨김과 이의">
            {d.moderations.length === 0 && <p className={styles.muted}>숨긴 적이 없습니다.</p>}
            <ol className={own.rounds}>
              {[...d.moderations].sort((a, b) => b.sequence - a.sequence).map((x) => (
                <li key={x.moderationId} className={own.round}>
                  <h3 className={own.roundTitle}>{x.sequence}번째 숨김 <span className={table.badge}>{label(REVIEW_MODERATION_STATE, x.state)}</span></h3>
                  <InfoList rows={[
                    ["계기", label(REVIEW_MODERATION_TRIGGER, x.trigger)], ["사유", `${label(REVIEW_HIDDEN_REASON, x.reason)}${x.detail ? ` · ${x.detail}` : ""}`], ["숨긴 때", `${dateTime(x.hiddenAt)} · ${x.hiddenByAdminName ?? "자동"}`],
                    ...(x.reportMembersWhenHidden ? [["그때 신고한 회원", `${x.reportMembersWhenHidden}명`] as [string, ReactNode]] : []),
                    ...(x.tempMeasureEndAt ? [["가림이 끝나는 때", dateTime(x.tempMeasureEndAt)] as [string, ReactNode]] : []), ...(x.closedAt ? [["끝난 때", dateTime(x.closedAt)] as [string, ReactNode]] : []),
                    ...(x.objection ? [["이의", `${dateTime(x.objection.at)}${x.objection.result ? ` · ${label(REVIEW_OBJECTION_RESULT, x.objection.result)} · ${x.objection.processedByAdminName ?? "-"}` : " · 처리 전"}`] as [string, ReactNode]] : []),
                    ...(x.objection?.resultReason ? [["판단한 까닭", x.objection.resultReason] as [string, ReactNode]] : []),
                  ]} />
                  {x.objection && <p className={own.text}>{x.objection.content ?? "이의 내용을 비웠습니다."}</p>}
                  {x.objection && !x.objection.result && <div className={own.acts}>{button("OBJECTION_JUDGE", "이의 처리", () => setOpen({ k: "objection", id: x.moderationId }))}{why([["OBJECTION_JUDGE", "이의 처리"]])}</div>}
                </li>
              ))}
            </ol>
          </SectionCard>
        </div>

        <SectionCard title="작성자">
          <InfoList rows={[
            ["회원번호", d.writer.withdrawn || !d.writer.memberNo ? "탈퇴한 회원" : can(me, "MBR_MEMBER") ? <Link to={`/members/${d.writer.memberNo}`}>{d.writer.memberNo}</Link> : d.writer.memberNo],
            ["보이는 이름", d.writer.displayName ?? "-"], ["작성 당시 등급", d.gradeName ?? "-"],
          ]} />
        </SectionCard>
        <SectionCard title="상태 이력">
          <div className={table.wrap} tabIndex={0} role="region" aria-label="상태 이력">
            <table className={table.table}>
              <thead><tr><th>일시</th><th>상태</th><th>까닭</th><th>처리</th></tr></thead>
              <tbody>
                {d.history.map((h, n) => (
                  <tr key={n}><td className={table.nowrap}>{dateTime(h.at)}</td><td>{h.from ? `${label(REVIEW_STATUS, h.from)} → ` : ""}{label(REVIEW_STATUS, h.to)}</td><td>{h.reason ? label(REVIEW_HIDDEN_REASON, h.reason) : "-"}</td>
                    <td className={table.nowrap}>{h.adminName ?? (h.actorType === "MEMBER" ? "작성자" : "자동")}</td></tr>
                ))}
              </tbody>
            </table>
          </div>
        </SectionCard>
      </div>

      {(open?.k === "hide" || open?.k === "delete") && <HideDialog d={d} kind={open.k} onClose={close} onDone={done} />}
      {photo && <HideDialog d={d} kind="photo" photo={photo} onClose={close} onDone={done} />}
      {open?.k === "republish" && <RepublishDialog d={d} onClose={close} onDone={done} />}
      {open?.k === "report" && <ReportDialog d={d} onClose={close} onDone={done} />}
      {mod && <ObjectionDialog d={d} mod={mod} onClose={close} onDone={done} />}
      {open?.k === "view" && <PhotoDialog d={d} photos={readable} start={Math.max(0, readable.findIndex((p) => p.mediaId === open.id))} onClose={close} />}
    </>
  );
}
