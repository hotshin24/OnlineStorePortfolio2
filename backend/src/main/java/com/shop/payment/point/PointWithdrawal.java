package com.shop.payment.point;

import com.shop.member.service.MemberWithdrawalListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 탈퇴 확정에서 남은 적립금을 없앤다 (PYC-244 B). <b>꺼 둔다.</b> 약관에 적고 탈퇴 화면에서 없어질 금액을 보이고 확인받는 것이 전제인데, 이 정책이 적법한지 아직 확인하지 못했다.
 * 켜기 전에는 탈퇴한 회원의 원장이 그대로 남는다.
 */
@Component
public class PointWithdrawal implements MemberWithdrawalListener {

    private final PointLedgerService points;
    private final boolean enabled;

    public PointWithdrawal(PointLedgerService points, @Value("${shop.point.forfeit-on-withdrawal:false}") boolean enabled) {
        this.points = points;
        this.enabled = enabled;
    }

    @Override
    public void onWithdrawn(long memberId, LocalDateTime now) {
        if (enabled) points.forfeit(memberId);
    }
}
