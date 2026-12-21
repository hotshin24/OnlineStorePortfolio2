import { useState } from "react";
import { Link, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { fetchMember, type MemberUnmasked } from "../../lib/members";
import { num, shortDateTime } from "../../lib/format";
import {
  CONSENT_ITEM, CONSENT_PATH, GENDER, GRADE_CHANGE_REASON, label, MEMBER_STATUS, MEMBER_TYPE, MOBILE_CARRIER, ORDER_STATUS, SALES_CHANNEL, WITHDRAWAL_REASON, WITHDRAWAL_TYPE,
} from "../../config/codes";
import { UnmaskDialog } from "./MemberDialogs";
import { AdRefusalDialog, LogoutAllDialog, TestAccountDialog, WithdrawalDialog } from "./MemberRequestDialogs";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import { Loading } from "../../components/ui/Loading";

// 관리자 12 회원 상세 (설계 회원 ② 10~17, ③ 18·23, 화면 IM-679 A 한 쪽 카드). 조회는 열람 사유 있을 때만, VIEW 접속 기록.
// 고객 요청 대신 처리(모든 기기 로그아웃·탈퇴 대리 접수·광고 수신 대리 거부, 권한 MBR_REQUEST)와 테스트 계정 지정(MBR_MEMBER WRITE)은
// 관련 카드마다 단추 (API IM-882~IM-885, 화면 IM-901 A). 수동 등급은 수동 등급 쪽에서 (IM-680 C).
export function MemberDetailPage() {
  const { memberNo = "" } = useParams();
  const reason = useAccessReason();
  const { data: me } = useMe();
  const [unmask, setUnmask] = useState(false);
  const [plain, setPlain] = useState<MemberUnmasked | null>(null);
  const [open, setOpen] = useState<"" | "logout" | "withdrawal" | "ads" | "test">("");
  const [notice, setNotice] = useState("");
  const ready = reasonReady(reason);
  const { data, error } = useQuery({ queryKey: ["member", memberNo, reason?.code, reason?.desc], queryFn: () => fetchMember(memberNo, reason!), enabled: ready });
  const back = <Link className={styles.back} to="/members">← 회원 목록</Link>;
  if (!ready) return (<>{back}<div className={styles.pageHead}><h1 className={styles.title}>{memberNo}</h1><AccessReasonBar /></div><p className={form.small}>열람 사유를 고르면 회원 정보를 불러옵니다.</p></>);
  if (error) return (<>{back}<p className={form.alert} role="alert">{errorText(error)}</p></>);
  if (!data) return (<>{back}<Loading /></>);
  const m = data.member;
  const ymd = (v: unknown) => (v ? String(v).slice(0, 10) : "-");
  const request = can(me, "MBR_REQUEST", "WRITE");
  const agreedAds = data.consents.filter((c) => c.AGREED_YN === "Y").map((c) => String(c.CONSENT_ITEM_CD)).filter((c) => c.startsWith("ADVERTISING_") || c === "NIGHT_ADVERTISING");
  return (
    <>
      {back}
      <div className={styles.pageHead}>
        <h1 className={styles.title}>
          {m.MEMBER_NO} {m.NICKNAME_NM ? `· ${m.NICKNAME_NM}` : ""}
          <span className={m.MEMBER_STATUS_CD === "ACTIVE" ? table.badge : table.badgeStrong}>{label(MEMBER_STATUS, m.MEMBER_STATUS_CD)}</span>
          <span className={table.badge}>{m.GRADE_CD}{m.MANUAL_GRADE_YN === "Y" ? " · 수동" : ""}</span>
          {m.TEST_ACCOUNT_YN === "Y" && <span className={table.badge}>테스트 계정</span>}
        </h1>
        <AccessReasonBar />
      </div>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {m.MEMBER_STATUS_CD === "WITHDRAWAL_PENDING" && (
        <p className={form.notice} role="status">탈퇴 유예 중입니다. {shortDateTime(m.WITHDRAWAL_SCHEDULED_AT)} 확정 예정 (끝나지 않은 거래가 있으면 배치가 확정을 미룹니다, C-297 A).</p>
      )}
      <div className={styles.grid}>
        <section className={styles.card} aria-labelledby="m-info">
          <h2 id="m-info">회원 정보 (⑪)</h2>
          <dl className={table.dl}>
            <dt>이름</dt><dd>{plain?.identity?.memberNm ?? m.MEMBER_NM}</dd>
            <dt>이메일</dt><dd>{plain?.contact?.email ?? m.EMAIL_MASKED ?? "-"} {m.EMAIL_VERIFIED_YN === "Y" && "✔인증"}</dd>
            <dt>휴대폰</dt><dd>{plain?.contact?.mobilePhone ?? m.MOBILE_PHONE_MASKED ?? "-"} ({label(MOBILE_CARRIER, m.MOBILE_CARRIER_CD)})</dd>
            <dt>생년월일 · 성별</dt><dd>{plain?.identity?.birthDt ?? m.BIRTH_DT ?? "-"} · {label(GENDER, m.GENDER_CD)}</dd>
            <dt>외국인</dt><dd>{m.FOREIGNER_YN === "Y" ? "예" : "아니오"}</dd>
            <dt>회원 유형</dt><dd>{label(MEMBER_TYPE, m.MEMBER_TYPE_CD)}</dd>
            <dt>가입</dt><dd>{shortDateTime(m.JOINED_AT)}</dd>
            <dt>최근 본인인증</dt><dd>{shortDateTime(m.LAST_IDENTITY_VERIFIED_AT)}</dd>
          </dl>
          <dl className={table.dl}><dt>테스트 계정</dt><dd>{m.TEST_ACCOUNT_YN === "Y" ? "예 (통계에서 빠짐)" : "아니오"}</dd></dl>
          <div className={styles.buttons}>
            {can(me, "MBR_MEMBER", "PII_UNMASK") && <button type="button" className={styles.tool} onClick={() => setUnmask(true)}>개인정보 보기</button>}
            {can(me, "MBR_MEMBER", "WRITE") && m.MEMBER_STATUS_CD !== "WITHDRAWN" && (
              <button type="button" className={styles.tool} onClick={() => setOpen("test")}>{m.TEST_ACCOUNT_YN === "Y" ? "테스트 계정 해제" : "테스트 계정 지정"}</button>
            )}
          </div>
          {plain && <p className={form.small}>가림을 풀었습니다 ({plain.groups.join(", ")}). 쪽을 떠나면 다시 가려집니다.</p>}
        </section>
        <section className={styles.card} aria-labelledby="m-login">
          <h2 id="m-login">로그인·기기 (⑬⑭)</h2>
          <dl className={table.dl}>
            <dt>최근 로그인</dt><dd>{shortDateTime(m.LAST_LOGIN_AT)} · {label(SALES_CHANNEL, m.LAST_LOGIN_CHANNEL_CD)}</dd>
            <dt>최근 활동</dt><dd>{shortDateTime(m.LAST_ACTIVITY_AT)}</dd>
            <dt>살아 있는 기기</dt><dd>{num(data.activeDeviceCnt)}대</dd>
          </dl>
          {request && m.MEMBER_STATUS_CD !== "WITHDRAWN" && (
            <button type="button" className={styles.tool} onClick={() => setOpen("logout")}>모든 기기 로그아웃</button>
          )}
        </section>
        <section className={styles.card} aria-labelledby="m-grade">
          <h2 id="m-grade">등급 (㉓)</h2>
          <dl className={table.dl}>
            <dt>지금 등급</dt><dd>{m.GRADE_NM ?? m.GRADE_CD} ({shortDateTime(m.GRADE_APPLIED_AT)} 적용)</dd>
            <dt>수동 등급</dt><dd>{m.MANUAL_GRADE_YN === "Y" ? `예 · ${ymd(m.MANUAL_GRADE_END_DT)}까지 · ${m.MANUAL_GRADE_REASON_CN ?? ""}` : "아니오"}</dd>
            <dt>원래 등급</dt><dd>{m.BASE_GRADE_CD ?? "-"}</dd>
          </dl>
          {can(me, "MBR_MEMBER", "WRITE") && (
            <Link className={styles.tool} to={`/members/manual-grades?memberNo=${m.MEMBER_NO}`}>{m.MANUAL_GRADE_YN === "Y" ? "수동 등급 연장·바꾸기" : "수동 등급 지정"}</Link>
          )}
        </section>
        <section className={styles.card} aria-labelledby="m-wd">
          <h2 id="m-wd">탈퇴·휴면 (⑱)</h2>
          <dl className={table.dl}>
            <dt>탈퇴</dt><dd>{m.WITHDRAWAL_TYPE_CD ? `${label(WITHDRAWAL_TYPE, m.WITHDRAWAL_TYPE_CD)} · ${label(WITHDRAWAL_REASON, m.WITHDRAWAL_REASON_CD)}` : "-"}</dd>
            <dt>신청 · 확정 예정</dt><dd>{shortDateTime(m.WITHDRAWAL_REQUESTED_AT)} · {shortDateTime(m.WITHDRAWAL_SCHEDULED_AT)}</dd>
            <dt>확정</dt><dd>{shortDateTime(m.WITHDRAWN_AT)}</dd>
            <dt>휴면 전환 · 해제</dt><dd>{shortDateTime(m.DORMANT_CONVERTED_AT)} · {shortDateTime(m.DORMANT_RELEASED_AT)}</dd>
          </dl>
          {request && m.MEMBER_STATUS_CD === "ACTIVE" && <button type="button" className={styles.tool} onClick={() => setOpen("withdrawal")}>탈퇴 대리 접수</button>}
          <p className={form.small}>관리자는 철회를 대신하지 않습니다. 탈퇴 대리 접수는 정상 회원만 받습니다.</p>
        </section>
      </div>
      <section className={styles.block} aria-labelledby="m-consent">
        <h2 id="m-consent">동의 현황 (⑮)</h2>
        {request && agreedAds.length > 0 && (
          <div className={styles.buttons}><button type="button" className={styles.tool} onClick={() => setOpen("ads")}>광고 수신 대리 거부</button></div>
        )}
        <div className={table.wrap}>
          <table className={table.table}>
            <thead><tr><th>항목</th><th>동의</th><th>약관 버전</th><th>바뀐 일시</th><th>경로</th><th>채널</th></tr></thead>
            <tbody>
              {data.consents.length === 0 && <tr><td colSpan={6} className={table.empty}>동의 행이 없습니다.</td></tr>}
              {data.consents.map((c) => (
                <tr key={String(c.CONSENT_ITEM_CD)}>
                  <td>{label(CONSENT_ITEM, c.CONSENT_ITEM_CD)}</td><td>{c.AGREED_YN === "Y" ? "예" : "아니오"}</td><td>{c.TERMS_VER ?? "-"}</td>
                  <td className={table.nowrap}>{shortDateTime(c.CONSENT_CHANGED_AT)}</td><td>{label(CONSENT_PATH, c.CONSENT_PATH_CD)}</td><td>{label(SALES_CHANNEL, c.SALES_CHANNEL_CD)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>
      <section className={styles.block} aria-labelledby="m-orders">
        <h2 id="m-orders">최근 주문</h2>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead><tr><th>주문번호</th><th>주문 일시</th><th>상태</th><th>대표 상품</th><th className={table.num}>결제 금액</th></tr></thead>
            <tbody>
              {data.recentOrders.length === 0 && <tr><td colSpan={5} className={table.empty}>주문이 없습니다.</td></tr>}
              {data.recentOrders.map((o) => (
                <tr key={String(o.ORDER_NO)}>
                  <td className={table.nowrap}>{can(me, "ORD_ORDER") ? <Link to={`/orders/${o.ORDER_NO}`}>{o.ORDER_NO}</Link> : o.ORDER_NO}</td>
                  <td className={table.nowrap}>{shortDateTime(o.ORDERED_AT)}</td><td>{label(ORDER_STATUS, o.ORDER_STATUS_CD)}</td>
                  <td>{String(o.REPRESENTATIVE_PRODUCT_NM ?? "").replace(/ 외 \d+건$/, "")}{Number(o.ORDER_ITEM_CNT) > 1 ? ` 외 ${Number(o.ORDER_ITEM_CNT) - 1}건` : ""}</td>
                  <td className={table.num}>{num(o.PAYMENT_AMT)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>
      <section className={styles.block} aria-labelledby="m-grade-hist">
        <h2 id="m-grade-hist">등급 변경 이력 (최근 20)</h2>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead><tr><th>일시</th><th>이전 → 새</th><th>사유</th><th>메모</th><th>행위자</th></tr></thead>
            <tbody>
              {data.gradeHists.length === 0 && <tr><td colSpan={5} className={table.empty}>이력이 없습니다.</td></tr>}
              {data.gradeHists.map((h, i) => (
                <tr key={i}>
                  <td className={table.nowrap}>{shortDateTime(h.CHANGED_AT)}</td><td>{h.PREVIOUS_GRADE_CD ?? "-"} → <b>{h.NEW_GRADE_CD}</b></td>
                  <td>{label(GRADE_CHANGE_REASON, h.CHANGE_REASON_CD)}</td><td>{h.CHANGE_MEMO_CN ?? "-"}</td><td>{h.CREATED_BY_TYPE_CD} {h.CREATED_BY}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>
      {open === "logout" && <LogoutAllDialog memberNo={memberNo} deviceCnt={Number(data.activeDeviceCnt)} onClose={() => setOpen("")} onDone={setNotice} />}
      {open === "withdrawal" && <WithdrawalDialog memberNo={memberNo} onClose={() => setOpen("")} onDone={setNotice} />}
      {open === "ads" && <AdRefusalDialog memberNo={memberNo} agreed={agreedAds} onClose={() => setOpen("")} onDone={setNotice} />}
      {open === "test" && <TestAccountDialog memberNo={memberNo} current={m.TEST_ACCOUNT_YN === "Y"} onClose={() => setOpen("")} onDone={setNotice} />}
      {unmask && <UnmaskDialog memberNo={memberNo} onClose={() => setUnmask(false)} onDone={setPlain} />}
    </>
  );
}
