package com.shop.member.tag;

import com.shop.common.persistence.Audited;
import com.shop.member.service.ConsentChangeListener;
import com.shop.member.service.MemberWithdrawalListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 회원이 맞춤 기획전 동의를 거두면 구매로 붙은 태그를 그 자리에서 떼고, 탈퇴가 확정되면 태그의 기록까지 지운다 (C-401 A, C-408 A).
 * 밤 작업을 기다리지 않는다: 거둔 바로 뒤의 화면에도 태그가 쓰이지 않아야 한다. 손으로 붙인 태그는 구매를 보고 붙인 것이 아니라 남기지만, 쓰는 곳이 같은 동의를 본다.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class MemberTagCleaner implements ConsentChangeListener, MemberWithdrawalListener {

    /** 태그와 태그로 여는 기획전만의 동의. 개인화나 광고 수신과 서로 켜고 끄지 않는다 (2026-12-25 15:13 답) */
    static final String CONSENT = "PERSONALIZED_EXHIBITION";

    private final MemberTagMapper mapper;

    public MemberTagCleaner(MemberTagMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void onConsentChanged(long memberId, String item, boolean agreed, LocalDateTime now) {
        if (CONSENT.equals(item) && !agreed) mapper.releaseRuleTags(memberId, "PERSONALIZATION_OFF", now, null, new Audited() {});
    }

    /**
     * 두 계정을 합친다 (확정표 3장). 동의를 "둘 다 켠 것만 남김"으로 먼저 정리한 뒤에 부른다.
     * 조건으로 붙은 것은 옮기지 않는다: 없어지는 계정의 구매로 센 근거이고, 남는 계정이 동의했으면 다음 밤에 합쳐진 구매로 새로 본다.
     * @return 옮긴 행의 수
     */
    public int merge(long source, long target, LocalDateTime now) {
        mapper.lockOfMembers(source, target);
        mapper.deleteRuleTags(source);
        mapper.closeDuplicates(source, target, now, new Audited() {});
        int moved = mapper.move(source, target, new Audited() {});
        if (!mapper.isConsented(target)) mapper.releaseRuleTags(target, "PERSONALIZATION_OFF", now, null, new Audited() {});
        return moved;
    }

    @Override
    public void onWithdrawn(long memberId, LocalDateTime now) {
        mapper.deleteAll(memberId);
    }
}
