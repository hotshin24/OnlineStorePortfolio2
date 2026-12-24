package com.shop.member.service;

import com.shop.member.mapper.MemberMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Objects;
import java.util.TreeSet;

/**
 * 회원 행 → 재고 행 잠금 순서 (구현 IM-970 B, IM-971 A, IM-972 A).
 * <p>주문 생성은 회원 행을 배타 잠금한 뒤 재고 행을 잠근다. 회원 FK가 있는 표(알림 발송 등)에 행을 넣으면 그 회원 행에 공유 잠금이 걸리므로,
 * 재고 행을 잡은 트랜잭션이 그 뒤에 알림을 넣으면 같은 회원의 주문 생성과 순환 대기(교착)가 생긴다.
 * 그래서 재고 행을 잡고 그 회원의 FK 행을 넣는 트랜잭션은 재고 행을 잡기 <b>전에</b> 이것으로 관련 회원 행을 공유 잠금한다.
 * 공유 잠금이라 같은 회원의 다른 결제·출고끼리는 서로 막지 않는다. 회원 상세보다 회원 행을 먼저 잡을 때도 쓴다 (배송지 등록).</p>
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class MemberLockSupport {

    private final MemberMapper mapper;

    public MemberLockSupport(MemberMapper mapper) {
        this.mapper = mapper;
    }

    /** 회원 행들을 회원 ID 순으로 공유 잠금한다. null(비회원)은 건너뛴다. 회원 FK가 있는 행(알림, 신고 등)을 넣기 전에, 다른 처리가 회원 뒤에 잡는 행보다 먼저 부른다 */
    public void lockShared(Collection<Long> memberIds) {
        TreeSet<Long> ids = new TreeSet<>();
        memberIds.stream().filter(Objects::nonNull).forEach(ids::add);
        if (!ids.isEmpty()) mapper.lockSharedBeforeStock(ids);
    }

    /** 재고 행을 잡기 전의 회원 잠금. 하는 일은 {@link #lockShared(Collection)}과 같다 */
    public void lockSharedBeforeStock(Collection<Long> memberIds) {
        lockShared(memberIds);
    }

    public void lockSharedBeforeStock(Long memberId) {
        lockShared(memberId);
    }

    /** 회원 행 하나를 공유 잠금한다. 회원 상세 등 회원에 딸린 행을 잠그기 전에 부른다 (회원 → 회원 상세 순서, 구현 IM-972 A) */
    public void lockShared(Long memberId) {
        if (memberId != null) mapper.lockSharedBeforeStock(java.util.List.of(memberId));
    }
}
