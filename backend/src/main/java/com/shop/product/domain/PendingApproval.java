package com.shop.product.domain;

import java.time.LocalDateTime;

/** 결재 대기 요청과 결재 기한 후보 3개 (PC-63 A, PC-185 A, PC-277 A). 기한은 셋 중 가장 이른 값 */
public class PendingApproval {
    public Long priceChangeRequestId;
    public Long requestedByAdminUserId;
    /** 철회되지 않은 가격 행의 가장 이른 적용 시작 */
    public LocalDateTime firstApplyStartAt;
    /** 대기 중 종료 변경 행의 가장 이른 반영 마감 */
    public LocalDateTime firstEndChangeDeadlineAt;
    /** 이 요청이 종료를 바꾸는 스타일 전체 판매가 행(연장 대상)의 지금 적용 종료 */
    public LocalDateTime firstExtendedEndAt;

    public LocalDateTime dueAt() {
        LocalDateTime d = null;
        for (LocalDateTime t : new LocalDateTime[]{firstApplyStartAt, firstEndChangeDeadlineAt, firstExtendedEndAt})
            if (t != null && (d == null || t.isBefore(d))) d = t;
        return d;
    }
}
