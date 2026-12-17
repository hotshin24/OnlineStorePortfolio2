package com.shop.member.domain;

import com.shop.common.persistence.Audited;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 회원 수동 등급과 등급 변경 이력 (구현 IM-670 A~IM-676 A) */
public final class MemberGradeRows {

    private MemberGradeRows() {}

    /** 회원 행의 등급 칸 (잠금 조회) */
    public static class Current {
        public long memberId;
        public String memberNo;
        public String memberStatusCd;
        public long gradeId;
        public String gradeCd;
        public int gradeOrderSn;
        public LocalDateTime gradeAppliedAt;
        public String manualGradeYn;
        public LocalDate manualGradeEndDt;
        public String manualGradeReasonDesc;
    }

    /** 오늘 적용 중인 등급 버전과 1차 혜택 */
    public static class Grade {
        public long gradeId;
        public String gradeCd;
        public String gradeNm;
        public int gradeOrderSn;
        public BigDecimal discountRt;
        public BigDecimal pointAccumulationRt;
        public String freeShippingYn;
    }

    /** 회원 행 UPDATE */
    public static class Change extends Audited {
        public long memberId;
        public long gradeId;
        public LocalDateTime gradeAppliedAt;
        public String manualGradeYn;
        public LocalDate manualGradeEndDt;
        public String manualGradeReasonDesc;
    }

    /** 등급 변경 이력 1행 (MBR_MEMBER_GRADE_CHANGE_HIST) */
    public static class Hist extends Audited {
        public long memberId;
        public Long previousGradeId;
        public long newGradeId;
        public String changeReasonCd;
        public LocalDateTime changedAt;
        public String changeMemoDesc;

        public static Hist of(long memberId, Long previous, long next, String reason, LocalDateTime at, String memo) {
            Hist h = new Hist();
            h.memberId = memberId;
            h.previousGradeId = previous;
            h.newGradeId = next;
            h.changeReasonCd = reason;
            h.changedAt = at;
            h.changeMemoDesc = memo;
            return h;
        }
    }
}
