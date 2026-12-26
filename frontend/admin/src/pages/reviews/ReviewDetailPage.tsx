import { useEffect, useRef, useState, type ReactNode } from "react";
import { Link, useLocation, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import {
  ACCESS_REASON, label, REVIEW_HELPFUL_EXCLUDED, REVIEW_HIDDEN_REASON, REVIEW_MODERATION_STATE, REVIEW_NOT_COUNTED, REVIEW_PRESERVED_FOR, REVIEW_MODERATION_TRIGGER, REVIEW_OBJECTION_RESULT, REVIEW_PHOTO_INSPECTION, REVIEW_REPORT_RESULT, REVIEW_SIZE_FEEDBACK, REVIEW_STATUS,
} from "../../config/codes";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { date, dateTime, num } from "../../lib/format";
import { fetchReview, photoView, replyReports, reviewCall, rightsTarget, targetName, useReviewAction, type ReviewAction, type ReviewPhoto, type ReviewReport } from "../../lib/reviews";
import { can, useMe } from "../../lib/session";
import { HelpfulDialog, HideDialog, ObjectionDialog, PhotoDialog, ReportDialog, RepublishDialog, RightsJudgeDialog, RightsNotifiedDialog, RightsStartDialog } from "./ReviewDialogs";
import { ReplyDialog, ReplyDismissDialog, ReplyRemoveDialog } from "./ReplyDialogs";
import { ReviewPhotoImage } from "./ReviewPhotoImage";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Reviews.module.css";

// 상품평 상세 (22번, 태그 트리 01 3-5). 단추와 막힌 까닭은 서버의 actions대로. 권한이 없는 처리는 단추를 보이지 않는다(저장할 때 서버가 다시 검사).
type Open = { k: "hide" | "delete" | "republish" | "report" | "rights" | "judge" | "reply" | "replyRemove" | "replyDismiss" } | { k: "notified"; id: number } | { k: "helpful"; memberNo: string | null } | { k: "objection"; id: number } | { k: "photo"; id: number } | { k: "view"; id: number } | null;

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
  const show = useReviewAction(() => reviewCall(d!.reviewId, `media/${showing.current!.mediaId}/show`, { rowVersion: d!.rowVersion }, reason!), () => setNotice("사진을 다시 보이게 했습니다."));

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
  // 게시 중인 사진만 바로 그린다. 가렸거나 고객이 뺀 사진은 볼 권한이 있는 사람이 [보기]를 눌러야 읽고, 볼 때마다 기록이 남는다 (PM-434 A, PM-436 A)
  const viewing = open?.k === "view" ? d.photos.find((p) => p.mediaId === open.id) : undefined;
  const readable = viewing && photoView(d, viewing) === "ask" ? [viewing] : d.photos.filter((p) => photoView(d, p) === "open");
  const writer = d.actions.some((a) => a.action === "RIGHTS_START" && a.reason !== "NO_PERMISSION");   // 변경 권한이 있는가
  const notified = open?.k === "notified" ? d.rightsRequests.find((x) => x.moderationId === open.id) : undefined;
  const canPhoto = act("PHOTO_HIDE");
  const mod = open?.k === "objection" ? d.moderations.find((x) => x.moderationId === open.id) : undefined;
  const photo = open?.k === "photo" ? d.photos.find((x) => x.mediaId === open.id) : undefined;

  const reports = d.reports.filter((r) => r.target !== "SELLER_REPLY");   // 답글의 신고는 답글 구역에만
  const replyAll = d.reports.filter((r) => r.target === "SELLER_REPLY"), replyReported = replyReports(d);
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
              <td className={table.nowrap}>{r.reporterMemberNo ?? "-"}{r.notCountedReason && r.notCountedReason !== "PROCESSED" && <div className={styles.muted}>세지 않음: {label(REVIEW_NOT_COUNTED, r.notCountedReason)}</div>}</td>
              <td>{label(REVIEW_REPORT_RESULT, r.result)}{r.falseReport && <span className={table.badge}>거짓 신고</span>}{r.processedAt && <div className={styles.muted}>{r.result === "CANCELED" ? "신고한 사람" : r.processedByAdminName ?? "자동"} · {dateTime(r.processedAt)}{r.comment && ` · ${r.comment}`}</div>}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );

  // 신고한 회원이 모두 거두어도 가린 답글은 저절로 보이지 않는다. 담당자가 보고 푼다
  const dismissText = !d.sellerReply?.hiddenAt ? "답글 신고 기각" : replyReported.length > 0 ? "신고 기각하고 다시 보이기" : "확인하고 다시 보이기";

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
            ...(d.compensationText ? [["대가 표시", d.compensationText] as [string, ReactNode]] : []),
          ]} />
          {d.body === null ? <p className={styles.muted}>보관 기간이 지나 내용을 비웠습니다.</p> : <p className={own.text}>{d.body}</p>}
        </SectionCard>

        <SectionCard title="사진">
          {canPhoto && !canPhoto.allowed && d.photos.length > 0 && <p id="why-PHOTO_HIDE" className={form.small}>{canPhoto.message}</p>}
          {d.photos.length === 0 && <p className={styles.muted}>사진이 없습니다.</p>}
          <ul className={own.photos}>
            {d.photos.map((p, n) => (
              <li key={p.mediaId}>
                {photoView(d, p) === "open" ? (
                  <button type="button" className={own.thumb} aria-label={`사진 ${n + 1} 크게 보기`} onClick={() => setOpen({ k: "view", id: p.mediaId })}>
                    <ReviewPhotoImage d={d} p={p} alt="" />
                  </button>
                ) : (
                  <div className={own.noPhoto}>{p.inspection !== "PASSED" ? label(REVIEW_PHOTO_INSPECTION, p.inspection) : p.status === "REMOVED_BY_WRITER" ? "고객이 지움" : "가린 사진"}</div>
                )}
                {p.preserved && <p className={form.small}>{label(REVIEW_PRESERVED_FOR, p.preserved.purpose)} 때문에 보존 중{p.preserved.until && ` · ${date(p.preserved.until)}에 파일을 지움`}</p>}
                {photoView(d, p) === "ask" && <button type="button" className={styles.toolSmall} aria-label={`사진 ${n + 1} 보기`} aria-describedby="photo-log" onClick={() => setOpen({ k: "view", id: p.mediaId })}>보기</button>}
                {p.status === "HIDDEN" && <p className={form.small}><span className={table.badgeStrong}>숨김</span> {label(REVIEW_HIDDEN_REASON, p.hiddenReason)} · {p.hiddenByAdminName ?? "자동"}</p>}
                {p.openReportMembers > 0 && <p className={form.small}>신고한 회원 {p.openReportMembers}명</p>}
                {canPhoto && p.status === "HIDDEN" && p.showBlockedReason && <p id={`show-${p.mediaId}`} className={form.small}>{p.showBlockedReason}</p>}
                {canPhoto && p.inspection === "PASSED" && p.status !== "REMOVED_BY_WRITER" && (
                  <button type="button" className={styles.toolSmall} disabled={!canPhoto.allowed || show.isPending || (p.status === "HIDDEN" && !!p.showBlockedReason)} aria-describedby={p.status === "HIDDEN" && p.showBlockedReason ? `show-${p.mediaId}` : undefined} aria-label={`사진 ${n + 1} ${p.status === "HIDDEN" ? "다시 보이기" : "숨기기"}`}
                    onClick={() => { if (p.status === "HIDDEN") { showing.current = p; show.mutate(undefined); } else setOpen({ k: "photo", id: p.mediaId }); }}>
                    {p.status === "HIDDEN" ? "다시 보이기" : "숨기기"}
                  </button>
                )}
              </li>
            ))}
          </ul>
          {d.photos.some((p) => photoView(d, p) === "ask") && <p id="photo-log" className={form.small}>가린 사진을 보면 본 사람과 때, 고른 열람 사유가 기록에 남습니다.</p>}
          {d.preservedViews.length > 0 && (
            <details className={styles.gapTop}>
              <summary className={form.small}>사진을 본 기록 {d.preservedViews.length}건</summary>
              <div className={table.wrap} tabIndex={0} role="region" aria-label="사진을 본 기록">
                <table className={table.table}>
                  <thead><tr><th>일시</th><th>사진</th><th>본 사람</th><th>열람 사유</th></tr></thead>
                  <tbody>{d.preservedViews.map((v, n) => <tr key={n}><td className={table.nowrap}>{dateTime(v.at)}</td><td className={table.nowrap}>{targetName({ target: "MEDIA", mediaId: v.mediaId }, d)}</td><td className={table.nowrap}>{v.adminName ?? "-"}</td><td>{label(ACCESS_REASON, v.reason)}</td></tr>)}</tbody>
                </table>
              </div>
            </details>
          )}
        </SectionCard>

        <div id="reply">
          <SectionCard title="판매자 답글" tools={<>{button("REPLY_WRITE", d.sellerReply ? "답글 고치기" : "답글 쓰기", () => setOpen({ k: "reply" }))}{d.sellerReply && button("REPLY_REMOVE", "답글 내리기", () => setOpen({ k: "replyRemove" }))}{(replyReported.length > 0 || d.sellerReply?.hiddenAt) && button("REPLY_REPORT_DISMISS", dismissText, () => setOpen({ k: "replyDismiss" }))}</>}>
            {why([["REPLY_WRITE", d.sellerReply ? "답글 고치기" : "답글 쓰기"], ...(d.sellerReply ? [["REPLY_REMOVE", "답글 내리기"] as [ReviewAction["action"], string]] : []), ...(replyReported.length > 0 || d.sellerReply?.hiddenAt ? [["REPLY_REPORT_DISMISS", dismissText] as [ReviewAction["action"], string]] : [])])}
            {d.sellerReply?.hiddenAt && <p className={form.alert}>임시로 숨김 · 심사 대기. 신고가 쌓여 {dateTime(d.sellerReply.hiddenAt)}부터 고객에게 보이지 않습니다. 고객의 상품평은 그대로 보입니다.</p>}
            {replyReported.length > 0 && <p className={form.notice}>답글에 처리할 신고 {num(replyReported.length)}건이 있습니다. 답글을 고치거나 내리면 신고를 인정한 것이고, 답글에 문제가 없으면 기각합니다. 고객의 상품평에는 영향이 없습니다.</p>}
            {!d.sellerReply ? <p className={styles.muted}>답글이 없습니다.</p> : (
              <>
                <p className={own.text}>{d.sellerReply.text}</p>
                <InfoList rows={[["쓴 사람", `${d.sellerReply.writerName ?? "-"} · ${dateTime(d.sellerReply.repliedAt)}`], ...(d.sellerReply.editedAt ? [["마지막으로 고친 때", dateTime(d.sellerReply.editedAt)] as [string, ReactNode]] : [])]} />
              </>
            )}
            {replyAll.length > 0 && reportTable(replyAll, "답글에 온 신고")}
            {d.replyHistory.length > 0 && (
              <details className={styles.gapTop}>
                <summary className={form.small}>답글을 쓰고 고친 이력 {d.replyHistory.length}건</summary>
                <div className={table.wrap} tabIndex={0} role="region" aria-label="답글을 쓰고 고친 이력">
                  <table className={table.table}>
                    <thead><tr><th>때</th><th>누가</th><th>한 일</th><th>앞의 글</th><th>까닭</th></tr></thead>
                    <tbody>{d.replyHistory.map((h, n) => <tr key={n}><td className={table.nowrap}>{dateTime(h.at)}</td><td className={table.nowrap}>{h.adminName ?? "-"}</td><td className={table.nowrap}>{!h.beforeText ? "씀" : h.afterText ? "고침" : "내림"}</td><td>{h.beforeText ? <p className={own.text}>{h.beforeText}</p> : "-"}</td><td>{h.reason ?? "-"}</td></tr>)}</tbody>
                  </table>
                </div>
              </details>
            )}
          </SectionCard>
        </div>

        <div id="reports">
          <SectionCard title="신고" tools={button("REPORT_PROCESS", "신고 처리", () => setOpen({ k: "report" }))}>
            {why([["REPORT_PROCESS", "신고 처리"]])}
            {d.priorityReview && <p className={form.notice}>글을 고친 뒤에도 신고가 이어졌습니다. 먼저 심사하세요.</p>}
            {reports.length > 0 && <p className={form.small}>자동 숨김에 센 회원 {num(d.countedMembers)}명</p>}
            {reports.length === 0 && <p className={styles.muted}>신고가 없습니다.</p>}
            {current.length > 0 && reportTable(current, "지금 글과 사진의 신고")}
            {before.length > 0 && (
              <details className={styles.gapTop}>
                <summary className={form.small}>글을 고치기 전의 신고 {before.length}건</summary>
                {reportTable(before, "글을 고치기 전의 신고")}
              </details>
            )}
          </SectionCard>
        </div>

        {(d.rightsRequests.length > 0 || writer) && (
          <div id="rights">
            <SectionCard title="권리침해 요청" tools={<>{button("RIGHTS_START", "권리침해로 가리기", () => setOpen({ k: "rights" }))}{d.rightsRequests.some((x) => x.state === "ACTIVE") && button("RIGHTS_JUDGE", "심사 결과 적기", () => setOpen({ k: "judge" }))}</>}>
              {why([["RIGHTS_START", "권리침해로 가리기"]])}
              {d.rightsRequests.some((x) => x.state === "ACTIVE") && why([["RIGHTS_JUDGE", "심사 결과 적기"]])}
              {d.rightsRequests.length === 0 && <p className={styles.muted}>받은 요청이 없습니다.</p>}
              <ol className={own.rounds}>
                {d.rightsRequests.map((x) => (
                  <li key={x.moderationId} className={own.round}>
                    <h3 className={own.roundTitle}>{dateTime(x.receivedAt)} 접수 · {rightsTarget(x, d)} <span className={x.state === "ACTIVE" ? table.badgeStrong : table.badge}>{x.state === "ACTIVE" ? "심사 전" : label(REVIEW_MODERATION_STATE, x.state)}</span></h3>
                    {x.overdue && <p className={form.alert}>가린 기간이 지났습니다. 저절로 공개하거나 지우지 않으니 심사해 주세요.</p>}
                    <InfoList rows={[
                      ["요청 내용", x.reason ?? "-"], ["적은 사람", x.ownerName ?? "-"], ["심사 기한", dateTime(x.dueAt)], ...(x.escalatedAt ? [["최고 관리자에게도 알리는 때", dateTime(x.escalatedAt)] as [string, ReactNode]] : []), ...(x.closedAt ? [["끝난 때", dateTime(x.closedAt)] as [string, ReactNode]] : []),
                      ["신청인에게", x.applicantNotifiedAt ? `${dateTime(x.applicantNotifiedAt)}에 알림` : <span className={table.badgeStrong}>아직 알리지 않음</span>], ["작성자에게", x.writerNotifiedAt ? `${dateTime(x.writerNotifiedAt)}에 알림` : "보내는 중이거나 보내지 못함"],
                    ]} />
                    {writer && !x.applicantNotifiedAt && <div className={own.acts}><button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "notified", id: x.moderationId })}>신청인에게 알린 것 적기</button></div>}
                  </li>
                ))}
              </ol>
            </SectionCard>
          </div>
        )}

        <div id="moderation">
          <SectionCard title="숨김과 이의">
            {d.moderations.length === 0 && <p className={styles.muted}>숨긴 적이 없습니다.</p>}
            <ol className={own.rounds}>
              {[...d.moderations].sort((a, b) => b.sequence - a.sequence).map((x) => (
                <li key={x.moderationId} className={own.round}>
                  <h3 className={own.roundTitle}>{x.sequence}번째 숨김 <span className={table.badge}>{label(REVIEW_MODERATION_STATE, x.state)}</span></h3>
                  <InfoList rows={[
                    ["계기", label(REVIEW_MODERATION_TRIGGER, x.trigger)], ["사유", `${label(REVIEW_HIDDEN_REASON, x.reason)}${x.detail ? ` · ${x.detail}` : ""}`], ["숨긴 때", `${dateTime(x.hiddenAt)} · ${x.hiddenByAdminName ?? "자동"}`],
                    ...(x.mediaId !== null ? [["가린 것", targetName({ target: "MEDIA", mediaId: x.mediaId }, d)] as [string, ReactNode]] : []),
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

        <SectionCard title="도움돼요" tools={writer && d.helpful.excludedCount > 0 && <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "helpful", memberNo: null })}>거른 것 모두 되돌리기</button>}>
          <InfoList rows={[["보이는 수", num(d.helpful.count)], ["거른 수", d.helpful.filterEnabled ? num(d.helpful.excludedCount) : `${num(d.helpful.excludedCount)} (거르기가 꺼져 있음)`]]} />
          {d.helpful.excluded.length > 0 && (
            <details className={styles.gapTop}>
              <summary className={form.small}>거른 기록 {d.helpful.excluded.length}건</summary>
              <div className={table.wrap} tabIndex={0} role="region" aria-label="거른 도움돼요">
                <table className={table.table}>
                  <thead><tr><th>거른 때</th><th>회원번호</th><th>까닭</th><th>상태</th></tr></thead>
                  <tbody>
                    {d.helpful.excluded.map((x) => (
                      <tr key={`${x.memberNo}-${x.at}`}>
                        <td className={table.nowrap}>{dateTime(x.at)}</td><td className={table.nowrap}>{x.memberNo}</td><td>{label(REVIEW_HELPFUL_EXCLUDED, x.reason)}</td>
                        <td className={table.nowrap}>{x.restoredAt ? `${dateTime(x.restoredAt)} 되돌림` : writer && x.restorable ? <button type="button" className={styles.toolSmall} aria-label={`${x.memberNo} 되돌리기`} onClick={() => setOpen({ k: "helpful", memberNo: x.memberNo })}>되돌리기</button> : "거름"}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </details>
          )}
        </SectionCard>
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

      {(open?.k === "hide" || open?.k === "delete") && <HideDialog d={d} reason={reason!} kind={open.k} onClose={close} onDone={done} />}
      {photo && <HideDialog d={d} reason={reason!} kind="photo" photo={photo} onClose={close} onDone={done} />}
      {open?.k === "republish" && <RepublishDialog d={d} reason={reason!} onClose={close} onDone={done} />}
      {open?.k === "reply" && <ReplyDialog d={d} reason={reason!} onClose={close} onDone={done} />}
      {open?.k === "replyRemove" && <ReplyRemoveDialog d={d} reason={reason!} onClose={close} onDone={done} />}
      {open?.k === "replyDismiss" && <ReplyDismissDialog d={d} reason={reason!} onClose={close} onDone={done} />}
      {open?.k === "report" && <ReportDialog d={d} reason={reason!} onClose={close} onDone={done} />}
      {mod && <ObjectionDialog d={d} reason={reason!} mod={mod} onClose={close} onDone={done} />}
      {open?.k === "rights" && <RightsStartDialog d={d} reason={reason!} onClose={close} onDone={done} />}
      {open?.k === "judge" && <RightsJudgeDialog d={d} reason={reason!} onClose={close} onDone={done} />}
      {notified && <RightsNotifiedDialog d={d} reason={reason!} request={notified} onClose={close} onDone={done} />}
      {open?.k === "helpful" && <HelpfulDialog d={d} reason={reason!} memberNo={open.memberNo} onClose={close} onDone={done} />}
      {viewing && readable.length > 0 && <PhotoDialog d={d} photos={readable} start={Math.max(0, readable.indexOf(viewing))} onClose={close} />}
    </>
  );
}
