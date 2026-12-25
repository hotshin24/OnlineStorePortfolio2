package com.shop.member.merge;

import com.shop.payment.point.MemberMergeView;
import com.shop.payment.point.PointLedgerService;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** 적립금과 병합의 연결. 옛 회원 번호로 온 적립금 일이 남는 회원을 찾아가게 하고, 병합할 때 잔액을 옮긴다 */
@Component
public class MergeView implements MemberMergeView, MemberMergeListener {

    private final MergeMapper mapper;
    private final ObjectProvider<PointLedgerService> points;   // 적립금 서비스가 이 연결을 쓰므로 늦게 찾는다

    public MergeView(MergeMapper mapper, ObjectProvider<PointLedgerService> points) {
        this.mapper = mapper;
        this.points = points;
    }

    @Override
    public Collection<Long> absorbedBy(long memberId) {
        Set<Long> out = new LinkedHashSet<>();
        Deque<Long> todo = new ArrayDeque<>(mapper.findSourcesOf(memberId));
        while (!todo.isEmpty()) {
            long m = todo.pop();
            if (m != memberId && out.add(m)) todo.addAll(mapper.findSourcesOf(m));
        }
        return out;
    }

    /** 합쳐진 계정이 다시 합쳐졌으면 맨 끝의 회원 */
    @Override
    public long survivorOf(long memberId) {
        Set<Long> seen = new LinkedHashSet<>();
        long now = memberId;
        for (Long next = mapper.findTargetOf(now); next != null && seen.add(now); next = mapper.findTargetOf(now)) now = next;
        return now;
    }

    @Override
    public Map<String, Object> onMerged(long s, long t, LocalDateTime at) {
        try {
            PointLedgerService.Moved m = points.getObject().move(s, t);
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("movedPointAmt", m.confirmedAmt());
            r.put("movedScheduledPointCnt", m.scheduledCnt());
            r.put("movedScheduledPointAmt", m.scheduledAmt());
            return r;
        } catch (BusinessException e) {
            if (e.code() == ErrorCode.POINT_IN_USE) throw new MergeBlockedException(MergeBlockedException.Reason.PAYMENT_IN_PROGRESS);
            throw e;
        }
    }

    @Override
    public Map<String, Object> totals(long s, long t) { return mapper.pointTotals(s, t); }
}
