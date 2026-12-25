package com.shop.member.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.batch.DailyChecks;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.history.StatusHistory;
import com.shop.member.MemberPolicy;
import com.shop.member.domain.AccountRows.MemberState;
import com.shop.member.domain.AccountRows.Write;
import com.shop.member.mapper.MemberAccountMapper;
import com.shop.member.mapper.MemberGradeMapper;
import com.shop.notification.service.NotificationService;
import com.shop.order.service.OrderPiiArchiveService;
import com.shop.system.service.PiiArchive;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 회원 탈퇴 확정 MBR_WITHDRAWAL_BATCH (작업 6번, 앱 배치, 매일 03:00, 구현 IM-241 A, 외부 분석 판정 IM-242 A).
 * 회원 1명 = 트랜잭션 1개. 정책명세 탈퇴 확정 조 1차 항(1~7, 12)을 한 트랜잭션에서 처리한다:
 * ① 회원 행 잠금 뒤 예정 시각이 지난 유예 회원만 조건부 UPDATE로 비식별화(CI 해시 → 재가입 판별 해시, 실명·생년월일·최근 이용 일시 NULL,
 *    기타 내용·철회 안내 일시 NULL, 재가입 신규 혜택 제한 만료일 = 확정일 + 6개월, 외부 분석 삭제 상태)
 * ② 상태 이력 ③ 회원 상세 → 로그인 계정 → 토큰 행 → 기기 행 삭제 ④ 알림 대기 행 취소·끝난 행 수신처 해시 NULL (C-262).
 * 외부 분석: 국외 이전 동의 이력이 한 번도 없으면 외부 전송 없음 + 식별값 NULL, 있으면 요청 대기(식별값 유지). 요청 대기 행을 처리하는
 * 업체 어댑터·재시도 배치는 분석 업체 계약 때 (IM-242 A). 동의 행·가입 유입 경로는 남긴다 (28-1).
 * 분리 보관 (28-8·28-10, 시스템 SY-80 A, 구현 IM-859 A~IM-862 A): 결제된 주문이 있는 회원의 이름·휴대폰·이메일은 확정 트랜잭션에서,
 * 주문·결제·출고는 다음 단계에서 주문 1건 = 트랜잭션 1개로 옮긴다(청약철회 기간·환불이 남은 주문은 다음 실행에서 다시 본다).
 * 끝 단계로 회원 매일 검증 규칙(탈퇴 회원의 상세 행 남음, C-190 A)을 대조한다 (구현 IM-249 A).
 * 끝나지 않은 거래(결제 완료~구매 확정 전 주문 상품, 완료되지 않은 환불 요청)가 있으면 확정을 미루고 다음 실행에서 다시 본다.
 * 상태는 탈퇴 유예 그대로이고 철회할 수 있다. 미룬 회원 수는 결과 요약 deferred (C-297 A, 구현 IM-376 A).
 */
@Service
public class MemberWithdrawalBatchService {

    public static final String JOB = "MBR_WITHDRAWAL_BATCH";
    /** 끝 단계 매일 검증 규칙 (구현 IM-249 A) */
    public static final List<String> CHECK_RULES = List.of("WITHDRAWN_DETAIL_REMAINS");

    private final BatchRunner runner;
    private final MemberAccountMapper mapper;
    private final MemberGradeMapper grades;
    private final StatusHistory history;
    private final NotificationService notifications;
    private final MemberPolicy props;
    private final TransactionTemplate tx;
    private final DailyChecks checks;
    private final MemberAccountService accounts;
    private final OrderPiiArchiveService orderArchive;
    private final PiiArchive archive;
    private final FieldCipher cipher;
    private final com.shop.member.social.SocialLoginService social;
    private final com.shop.member.mapper.DeliveryAddressMapper addresses;
    private final com.shop.ai.run.AiMemberSupport ai;
    private final com.shop.member.mapper.ConsentMapper consents;
    private final org.springframework.beans.factory.ObjectProvider<MemberWithdrawalListener> listeners;
    private final GuardianConsentService guardians;

    public MemberWithdrawalBatchService(BatchRunner runner, MemberAccountMapper mapper, MemberGradeMapper grades, StatusHistory history,
                                        NotificationService notifications, MemberPolicy props, PlatformTransactionManager tm,
                                        DailyChecks checks, MemberAccountService accounts, OrderPiiArchiveService orderArchive, PiiArchive archive,
                                        FieldCipher cipher, com.shop.member.social.SocialLoginService social,
                                        com.shop.member.mapper.DeliveryAddressMapper addresses, com.shop.ai.run.AiMemberSupport ai,
                                        com.shop.member.mapper.ConsentMapper consents,
                                        org.springframework.beans.factory.ObjectProvider<MemberWithdrawalListener> listeners,
                                        GuardianConsentService guardians) {
        this.guardians = guardians;
        this.listeners = listeners;
        this.consents = consents;
        this.ai = ai;
        this.runner = runner;
        this.mapper = mapper;
        this.grades = grades;
        this.history = history;
        this.notifications = notifications;
        this.props = props;
        this.tx = new TransactionTemplate(tm);
        this.checks = checks;
        this.accounts = accounts;
        this.orderArchive = orderArchive;
        this.archive = archive;
        this.cipher = cipher;
        this.social = social;
        this.addresses = addresses;
    }

    @Scheduled(cron = "${shop.batch.schedule.mbr-withdrawal-batch:0 0 3 * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow confirmWithdrawals() {
        return runner.run(JOB, ctx -> {
            long after = 0;
            while (true) {
                List<Long> ids = mapper.findWithdrawalTargets(ctx.now(), after, ctx.pageSize());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "MEMBER:" + id, id -> tx.execute(s -> {
                    Result r = confirmOne(id, ctx.now());
                    if (r == Result.WITHDRAWN) ctx.count("withdrawn");
                    if (r == Result.DEFERRED) ctx.count("deferred");
                    return r == Result.WITHDRAWN ? Outcome.SUCCESS : Outcome.SKIPPED;
                }));
                after = ids.getLast();
                if (ids.size() < ctx.pageSize()) break;
            }
            after = 0;
            while (true) {
                List<Long> ids = orderArchive.targets(after, ctx.pageSize(), ctx.now().toLocalDate());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "ORDER:" + id, id -> {
                    if (!orderArchive.archive(id, ctx.now())) return Outcome.SKIPPED;
                    ctx.count("archivedOrders");
                    return Outcome.SUCCESS;
                });
                after = ids.getLast();
                if (ids.size() < ctx.pageSize()) break;
            }
            // STB-70 전에 확정된 회원의 동의 행 정리. 다 비우고 나면 대상이 없다
            after = 0;
            while (true) {
                List<Long> ids = consents.findWithdrawnWithOpenConsents(after, ctx.pageSize());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "CONSENT_MEMBER:" + id, id -> tx.execute(s -> {
                    mapper.lockMember(id);   // 회원 행 → 동의 행 순서 (동의 변경과 같음)
                    consents.closeOnWithdrawal(id, new Write());
                    ctx.count("closedConsentMembers");
                    return Outcome.SUCCESS;
                }));
                after = ids.getLast();
                if (ids.size() < ctx.pageSize()) break;
            }
            // 만 19세가 된 회원의 법정대리인 동의를 끝내고 대리인 이름과 요청 IP를 지운다 (C-88, C-89)
            after = 0;
            while (true) {
                List<Long> ids = guardians.adultMembers(ctx.now().toLocalDate(), after, ctx.pageSize());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "GUARDIAN_MEMBER:" + id, id -> {
                    guardians.endOnAdulthood(id, ctx.now());
                    ctx.count("adulthoodConsentMembers");
                    return Outcome.SUCCESS;
                });
                after = ids.getLast();
                if (ids.size() < ctx.pageSize()) break;
            }
            // 회원 매일 검증: 탈퇴 회원에게 상세 행이 없음 (C-190 A, 구현 IM-249 A)
            checks.run(ctx, JOB, "회원 매일 검증", CHECK_RULES, mapper::countCheck, mapper::check, null);
        });
    }

    enum Result { WITHDRAWN, DEFERRED, SKIPPED }

    private Result confirmOne(long memberId, LocalDateTime now) {
        MemberState m = mapper.lockMember(memberId);
        if (m == null || !"WITHDRAWAL_PENDING".equals(m.memberStatusCd) || m.withdrawalScheduledAt.isAfter(now)) return Result.SKIPPED;
        // 유예 회원은 새 주문을 만들 수 없어(가드) 회원 행을 잠근 뒤 한 번 세면 된다 (구현 IM-376 A)
        if (accounts.pendingTransactions(memberId) > 0) return Result.DEFERRED;
        java.util.Map<String, Object> contact = mapper.findContact(memberId);   // 아래 UPDATE가 이름을 지우기 전에 읽는다
        boolean transferred = mapper.countAnalyticsTransferConsent(memberId) > 0;
        guardians.endOnWithdrawal(memberId, now);   // 생년월일이 지워지기 전에 보관 기한을 계산한다 (C-89, C-96)
        Write w = Write.of(memberId, now);
        w.rejoinRestrictionEndDt = now.toLocalDate().plusMonths(props.rejoinBenefitRestrictionMonths());
        w.analyticsStatusCd = transferred ? "PENDING" : "NOT_TRANSFERRED";
        w.clearAnalyticsId = !transferred;
        if (mapper.confirmWithdrawal(w) != 1) return Result.SKIPPED;   // 같은 순간 철회가 먼저 커밋됨 (C-138)
        history.record(MemberAccountService.MEMBER, memberId, MemberAccountService.STATUS, "WITHDRAWAL_PENDING", "WITHDRAWN", "탈퇴 확정 배치", now);
        archiveContact(memberId, contact, now);
        grades.deleteHists(memberId);   // 등급 변경 이력 즉시 삭제 (C-167 B, 구현 IM-671 A)
        mapper.deleteDetail(memberId);
        consents.closeOnWithdrawal(memberId, new Write());   // 동의 행은 증빙만 남김: 현재 표시·안내 일시·요청 IP를 비움 (C-200 A, STB-70)
        addresses.deleteAll(memberId);   // 배송지 주소록은 상세 행(기본 배송지 FK)을 지운 뒤 모두 지움 (28-4, C-189 B, 1차 C-311 A)
        social.revokeOnWithdrawal(memberId, now);   // 소셜 행: 제공자 연결 폐기 1회, 실패한 행은 재시도 배치가 (28-3 보완, 구현 IM-929 A)
        mapper.deleteLoginAccounts(memberId);   // 이메일 행과 폐기가 끝난 행만 (폐기 대기 행은 남김)
        mapper.deleteTokens(memberId);
        mapper.deleteDevices(memberId);
        notifications.forgetMember(memberId);
        ai.forget(memberId, now);   // AI 질문과 답은 바로 지우고 회원 연결을 끊음 (AI-80 A)
        listeners.forEach(l -> l.onWithdrawn(memberId, now));   // 상품평 (PM-139 A, PM-426 A)
        return Result.WITHDRAWN;
    }

    /** 거래 기록용 이름·휴대폰·이메일 (28-8, 주문 OC-227 B): 결제된 주문이 있는 회원만, 가장 늦은 주문의 파기 예정일까지 (IM-862 A) */
    private void archiveContact(long memberId, java.util.Map<String, Object> c, LocalDateTime now) {
        OrderPiiArchiveService.MemberRetention r = orderArchive.memberRetention(memberId, now.toLocalDate());
        if (r == null) return;
        var why = new PiiArchive.Retention("WITHDRAWN_TRANSACTION", "ORDERER_INFORMATION", r.baseDt(), r.endDt());
        var name = new java.util.HashMap<String, String>();
        name.put("MEMBER_NM", (String) c.get("MEMBER_NM"));
        archive.store(memberId, MemberAccountService.MEMBER, memberId, name, why, now);
        var contact = new java.util.LinkedHashMap<String, String>();
        contact.put("MOBILE_PHONE_NUMBER", cipher.decryptToString((byte[]) c.get("MOBILE_PHONE_NUMBER_ENC")));
        contact.put("EMAIL", cipher.decryptToString((byte[]) c.get("EMAIL_ENC")));
        archive.store(memberId, "MBR_MEMBER_DETAIL", memberId, contact, why, now);
    }
}
