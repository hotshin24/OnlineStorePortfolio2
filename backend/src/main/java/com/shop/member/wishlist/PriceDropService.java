package com.shop.member.wishlist;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.Audited;
import com.shop.common.persistence.LockConflictRetry;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.member.MemberPolicy;
import com.shop.member.mapper.ConsentMapper;
import com.shop.member.mapper.MemberAccountMapper;
import com.shop.member.productalert.AlertHours;
import com.shop.member.service.ConsentChangeListener;
import com.shop.member.service.MemberLockSupport;
import com.shop.member.service.UnsubscribeService;
import com.shop.member.setting.MemberSettingService;
import com.shop.member.wishlist.WishlistMapper.Row;
import com.shop.notification.domain.NotificationSendRow;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationBusinessApplier;
import com.shop.notification.service.NotificationService;
import com.shop.product.domain.ColorItem;
import com.shop.product.service.ProductQueryService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 찜한 상품의 가격 인하 알림 (회원 C-406 조건부 A). 광고라서 이메일 광고 동의, 회원 설정, 그 상품의 켬이 모두 있어야 한다.
 * 스위치 WISH_PRICE_DROP_SEND_YN이 N이면 켜고 끄기만 되고 알림을 한 건도 만들지 않는다. 법무 검토와 별도 승인 전에는 켜지 않는다.
 * <p>잠그는 차례: 회원(공유) → 찜 행 → 발송 행. 중복은 발송 키(찜 번호와 판매가)로 막는다.</p>
 */
@Service
public class PriceDropService implements NotificationBusinessApplier, ConsentChangeListener {

    public static final String JOB = "MBR_WISH_PRICE_DROP_SEND";
    static final String REF = "MBR_WISHLIST_ITEM";
    private static final NotificationType TYPE = NotificationType.MBR_WISH_PRICE_DROP;
    private static final DateTimeFormatter SEEN_AT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final WishlistMapper mapper;
    private final MemberLockSupport locks;
    private final MemberAccountMapper members;
    private final ConsentMapper consents;
    private final MemberSettingService settings;
    private final MemberPolicy policy;
    private final ProductQueryService products;
    private final NotificationService notifications;
    private final UnsubscribeService unsubscribe;
    private final BatchRunner runner;
    private final Clock clock;
    private final TransactionTemplate tx;
    /** 보내는 시간대를 보는 시계. 시험에서 바꾼다 */
    Clock hours;

    public PriceDropService(WishlistMapper mapper, MemberLockSupport locks, MemberAccountMapper members, ConsentMapper consents, MemberSettingService settings, MemberPolicy policy,
                            ProductQueryService products, NotificationService notifications, UnsubscribeService unsubscribe, BatchRunner runner, Clock clock, PlatformTransactionManager tm) {
        this.mapper = mapper;
        this.locks = locks;
        this.members = members;
        this.consents = consents;
        this.settings = settings;
        this.policy = policy;
        this.products = products;
        this.notifications = notifications;
        this.unsubscribe = unsubscribe;
        this.runner = runner;
        this.clock = clock;
        this.hours = clock;
        this.tx = new TransactionTemplate(tm);
    }

    // ---------------------------------------------------------------- 켜고 끄기

    /** 지금 실제로 보내는가. 화면은 거짓이면 아직 보내지 않는다고 알린다 */
    public boolean sending() { return policy.wishPriceDropSend(); }

    /** 이 상품의 알림을 켠다. 여러 번 눌러도 같다. 회원 설정의 찜 가격 인하 알림도 함께 켠다 */
    public void turnOn(long memberId, long styleColorId) {
        LockConflictRetry.run("찜 가격 알림", () -> tx.executeWithoutResult(s -> ActorContext.runAs(Actor.member(memberId), () -> {
            locks.lockShared(memberId);
            if (!active(memberId)) throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "알림을 켤 수 없는 회원 상태입니다.");
            Row w = mapper.lock(memberId, styleColorId);
            if (w == null) throw new BusinessException(ErrorCode.WISHLIST_ITEM_NOT_FOUND, "Save this item first.");
            if (w.wishlistedSalePriceAmt == null) throw new BusinessException(ErrorCode.PRICE_ALERT_NOT_AVAILABLE, "We don't know the price when you saved this item. Remove it and save it again.");
            if (!emailAgreed(memberId)) throw new BusinessException(ErrorCode.MARKETING_CONSENT_REQUIRED, "Turn on marketing emails first.");
            mapper.setPriceAlert(w.wishlistItemId, "Y", new Audited() {});
            settings.turnOnPriceDrop(memberId);
        })));
    }

    /** 끈다. 아직 보내지 않은 알림도 거둔다. 찜하지 않은 상품이어도 성공 */
    public void turnOff(long memberId, long styleColorId) {
        LockConflictRetry.run("찜 가격 알림", () -> tx.executeWithoutResult(s -> ActorContext.runAs(Actor.member(memberId), () -> {
            locks.lockShared(memberId);
            Row w = mapper.lock(memberId, styleColorId);
            if (w == null) return;
            mapper.setPriceAlert(w.wishlistItemId, "N", new Audited() {});
            notifications.withdraw(TYPE, REF, w.wishlistItemId, memberId);
        })));
    }

    /** 찜을 지울 때 함께 부른다. 찜 행을 잡은 트랜잭션 안 */
    void forget(Row w) { notifications.withdraw(TYPE, REF, w.wishlistItemId, w.memberId); }

    @Override
    public void onConsentChanged(long memberId, String item, boolean agreed, java.time.LocalDateTime now) {
        if (agreed || !"ADVERTISING_EMAIL".equals(item)) return;
        for (long id : mapper.alertIds(memberId)) notifications.withdraw(TYPE, REF, id, memberId);
    }

    // ---------------------------------------------------------------- 만들기

    @Scheduled(fixedDelayString = "${shop.batch.schedule.mbr-wish-price-drop-send:PT10M}", initialDelayString = "${shop.batch.schedule.mbr-wish-price-drop-send:PT10M}")
    @BatchJob(JOB)
    public BatchRunRow send() {
        return runner.run(JOB, ctx -> {
            if (!sending()) {
                ctx.count("sendDisabled");
                return;
            }
            LocalDateTime since = mapper.lastFinishedStart(JOB, ctx.runId());   // 끝까지 간 앞 실행이 시작한 때. 처음이면 볼 것이 없다
            if (since == null) return;
            long after = 0;
            for (List<Long> ids; !(ids = mapper.findDropped(since, after, ctx.pageSize())).isEmpty(); after = ids.getLast())
                ctx.each(ids, id -> "WISH:" + id, id -> sendOne(id) ? Outcome.SUCCESS : Outcome.SKIPPED);
        });
    }

    boolean sendOne(long wishlistItemId) {
        return Boolean.TRUE.equals(tx.execute(s -> {
            Row w = mapper.findById(wishlistItemId);
            if (w == null) return false;
            locks.lockShared(w.memberId);
            w = mapper.lock(w.memberId, w.styleColorId);
            if (w == null || w.wishlistItemId != wishlistItemId || !wanted(w)) return false;
            ColorItem c = buyable(w.styleColorId);
            if (c == null || !drops(w, c.salePriceAmt)) return false;
            String key = TYPE.name() + ":" + w.wishlistItemId + ":" + c.salePriceAmt.toPlainString() + ":";
            if (notifications.hasLive(key)) return false;   // 같은 값을 이미 알렸거나 보내는 중
            notifications.withdraw(TYPE, REF, w.wishlistItemId, w.memberId);   // 앞선 값의 것이 아직 나가지 않았으면 거둔다
            notifications.request(TYPE, Recipient.member(w.memberId), key + notifications.countRequests(key), REF, w.wishlistItemId,
                    Map.of("상품명", c.styleNm, "컬러명", c.colorDisplayNm, "찜가격", won(w.wishlistedSalePriceAmt), "현재가격", won(c.salePriceAmt), "확인시각", now().format(SEEN_AT),
                            "수신거부링크", unsubscribe.link(w.memberId)));
            return true;
        }));
    }

    /** 찜할 때보다 낮고, 앞서 알린 값보다도 낮다 */
    private static boolean drops(Row w, BigDecimal price) {
        return price != null && w.wishlistedSalePriceAmt != null && price.compareTo(w.wishlistedSalePriceAmt) < 0
                && (w.priceDropNotifiedPriceAmt == null || price.compareTo(w.priceDropNotifiedPriceAmt) < 0);
    }

    private boolean wanted(Row w) { return "Y".equals(w.priceDropNotificationYn) && active(w.memberId) && settings.priceDrop(w.memberId) && emailAgreed(w.memberId); }
    private boolean active(long memberId) { return "ACTIVE".equals(members.findMember(memberId).memberStatusCd); }
    boolean emailAgreed(long memberId) { return consents.findCurrent(memberId).stream().anyMatch(c -> "ADVERTISING_EMAIL".equals(c.getConsentItemCd()) && "Y".equals(c.getAgreedYn())); }

    /** 어느 채널에서든 보이고, 살 수 있는 사이즈가 하나라도 있을 때만 */
    private ColorItem buyable(long styleColorId) {
        for (SalesChannel ch : SalesChannel.values()) {
            ColorItem c = products.colorItems(ch, List.of(styleColorId)).get(styleColorId);
            if (c != null && c.visible && c.skus.stream().anyMatch(k -> k.purchasable)) return c;
        }
        return null;
    }

    // ---------------------------------------------------------------- 보내기 직전과 결과

    @Override
    public boolean supports(String typeCd) { return TYPE.name().equals(typeCd); }

    /** 값, 판매 상태, 세 동의, 스위치를 다시 본다. 값이 그사이 바뀌었으면 보내지 않는다. 더 내린 값은 작업이 새로 만든다 */
    @Override
    public Hold beforeSend(NotificationSendRow row) {
        Row w = row.businessRefId == null ? null : mapper.findById(row.businessRefId);
        if (!sending() || w == null || !wanted(w)) return new Hold(null);
        ColorItem c = buyable(w.styleColorId);
        if (c == null || c.salePriceAmt == null || c.salePriceAmt.compareTo(priceOf(row)) != 0) return new Hold(null);
        Duration wait = AlertHours.untilOpen(hours);
        return wait.isZero() ? null : new Hold(now().plus(wait));
    }

    @Override
    public void apply(NotificationSendRow row, LocalDateTime at) { mapper.markPriceDropNotified(row.businessRefId, priceOf(row), at, new Audited() {}); }

    /** 발송 키: 종류:찜 번호:판매가:차수 */
    private static BigDecimal priceOf(NotificationSendRow row) { return new BigDecimal(row.sendKeyVal.split(":")[2]); }

    private static String won(BigDecimal v) { return String.format(Locale.ROOT, "%,d", v.longValueExact()); }
    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
