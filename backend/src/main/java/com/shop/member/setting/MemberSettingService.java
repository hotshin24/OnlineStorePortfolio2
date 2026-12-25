package com.shop.member.setting;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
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

    public MemberSettingService(MemberSettingMapper mapper, MemberLockSupport locks, PlatformTransactionManager tm) {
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
            Row r = new Row();
            r.memberId = memberId;
            r.restockNotificationYn = in.restock() ? "Y" : "N";
            r.launchNotificationYn = in.launch() ? "Y" : "N";
            r.rowVer = in.rowVersion();
            if (mapper.updateNotifications(r) != 1) throw new RowVersionConflictException("MBR_MEMBER_SETTING", memberId);
        })));
        return notifications(memberId);
    }

    @Override
    public void onWithdrawn(long memberId, LocalDateTime now) { mapper.delete(memberId); }
}
