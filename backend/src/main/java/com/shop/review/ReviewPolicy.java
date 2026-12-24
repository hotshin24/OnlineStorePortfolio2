package com.shop.review;

import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeRows;
import com.shop.common.code.PolicyKey;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 상품평 정책값 (공통코드 REVIEW_POLICY). 숫자는 여기에 적지 않는다: PM-414, PM-415의 답이 오기 전이라 값이 없을 수 있다.
 * 값이 없거나 형식·범위가 틀리면 그 값을 쓰는 기능만 503 REVIEW_NOT_OPEN으로 닫힌다. PolicyKey에 넣으면 값이 없을 때 앱 전체가 뜨지 않아 따로 읽는다.
 * 값이 모두 정해져 시드가 오르면 PolicyKey로 옮긴다.
 */
@Component
public class ReviewPolicy {

    static final String GROUP = "REVIEW_POLICY";

    private final CodeCache cache;

    public ReviewPolicy(CodeCache cache) {
        this.cache = cache;
    }

    /** 쓰고 고칠 수 있는 마지막 시각. 경계(그날 끝까지인지)는 PM-414의 답에 따라 이 식만 고친다 */
    public LocalDateTime writableUntil(LocalDateTime deliveredAt) {
        return deliveredAt.plusDays(number("REVIEW_WRITE_PERIOD", "DAY"));
    }

    /** 이 시각 뒤에 배송 완료된 것만 아직 쓸 수 있다 (목록 조회의 범위) */
    public LocalDateTime deliveredAfter(LocalDateTime now) {
        return now.minusDays(number("REVIEW_WRITE_PERIOD", "DAY"));
    }

    public int bodyMin() {
        return number("REVIEW_MIN_BODY_LENGTH", "PIECE");
    }

    /** 자동 숨김 기준: 처리 전 신고를 한 서로 다른 회원 수 (PM-422 A의 조건) */
    public int reportHideMembers() {
        return number("REVIEW_REPORT_HIDE_CNT", "COUNT");
    }

    /** 작성자 삭제 뒤 글을 비우기까지의 날 (PM-123 A) */
    public int deletedRetentionDays() {
        return number("REVIEW_DELETED_MEDIA_RETENTION", "DAY");
    }

    private int number(String code, String unit) {
        CodeRows.Value v = cache.find(GROUP, code);
        if (v == null || v.attr1Val == null || !unit.equals(v.attr2Val) || !"INTEGER".equals(v.attr3Val)
                || PolicyKey.check(v.attr3Val, v.attr1Val, v.attr4Val, v.attr5Val) != null)
            throw new BusinessException(ErrorCode.REVIEW_NOT_OPEN, "상품평 기준값 " + code + "이 정해지지 않았습니다.");
        return Integer.parseInt(v.attr1Val);
    }
}
