package com.shop.member.setting;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.Audited;
import com.shop.common.persistence.LockConflictRetry;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.service.MemberLockSupport;
import com.shop.member.service.MemberWithdrawalListener;
import com.shop.member.setting.MemberSettingMapper.Row;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;

/** 회원 개인 설정 (C-326 A). 가입할 때 한 행을 만들고 탈퇴를 확정하면 지운다 (C-172 A) */
@Service
public class MemberSettingService implements MemberWithdrawalListener {

    /** @param rowVersion 화면이 읽은 버전. 그사이 다른 화면이 바꿨으면 409 */
    public record Notifications(Boolean restock, Boolean launch, Long rowVersion) {}

    private final MemberSettingMapper mapper;
    private final MemberLockSupport locks;
    private final TransactionTemplate tx;
    private final com.shop.member.productalert.ProductAlertMapper alerts;
    private final java.time.Clock clock;

    public MemberSettingService(MemberSettingMapper mapper, MemberLockSupport locks, PlatformTransactionManager tm, com.shop.member.productalert.ProductAlertMapper alerts, java.time.Clock clock) {
        this.alerts = alerts;
        this.clock = clock;
        this.mapper = mapper;
        this.locks = locks;
        this.tx = new TransactionTemplate(tm);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void create(long memberId) {
        Row r = new Row();
        r.memberId = memberId;
        mapper.insertDefault(r);
    }

    /** 행이 없으면(표가 생긴 뒤 옛 서버로 가입한 회원) 표의 기본값과 같게 읽는다 */
    public Notifications notifications(long memberId) {
        Row r = mapper.find(memberId);
        return r == null ? new Notifications(true, true, 0L) : new Notifications("Y".equals(r.restockNotificationYn), "Y".equals(r.launchNotificationYn), r.rowVer);
    }

    public Notifications change(long memberId, Notifications in) {
        if (in == null || in.restock() == null || in.launch() == null || in.rowVersion() == null) throw new BusinessException(ErrorCode.INVALID_REQUEST, "알림 설정을 확인해 주세요.");
        LockConflictRetry.run("알림 설정", () -> tx.executeWithoutResult(s -> ActorContext.runAs(Actor.member(memberId), () -> {
            locks.lockShared(memberId);
            create(memberId);
            Row old = mapper.find(memberId);
            Row r = new Row();
            r.memberId = memberId;
            r.restockNotificationYn = in.restock() ? "Y" : "N";
            r.launchNotificationYn = in.launch() ? "Y" : "N";
            r.rowVer = in.rowVersion();
            if (mapper.updateNotifications(r) != 1) throw new RowVersionConflictException("MBR_MEMBER_SETTING", memberId);
            LocalDateTime now = LocalDateTime.now(clock).truncatedTo(java.time.temporal.ChronoUnit.MICROS);   // 설정 행을 바꾼 뒤에 읽는다
            if (in.restock() && "N".equals(old.restockNotificationYn)) alerts.resumeRestock(memberId, now, new Audited() {});
            if (in.launch() && "N".equals(old.launchNotificationYn)) alerts.resumeLaunch(memberId, now, new Audited() {});
        })));
        return notifications(memberId);
    }

    public boolean priceDrop(long memberId) {
        Row r = mapper.find(memberId);
        return r != null && "Y".equals(r.priceDropNotificationYn);
    }

    /** 상품에서 가격 알림을 켤 때 함께 켠다. 이미 켜져 있으면 그대로 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void turnOnPriceDrop(long memberId) {
        create(memberId);
        Row r = new Row();
        r.memberId = memberId;
        mapper.turnOnPriceDrop(r);
    }

    @Override
    public void onWithdrawn(long memberId, LocalDateTime now) { mapper.delete(memberId); }
}
