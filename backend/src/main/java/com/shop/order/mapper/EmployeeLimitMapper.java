package com.shop.order.mapper;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/** 임직원 자격과 한 해 할인 한도 (회원 C-312 A, C-313 A). 한도 행은 회원 행을 배타로 잡은 뒤에만 바꾼다 */
@Mapper
public interface EmployeeLimitMapper {

    class Eligibility {
        public String employeeYn;
        public LocalDate employeeReverificationDueDt;
        public String couponPointRestrictedYn;
        public long recentTwelveMonthPurchaseConfirmedAmt;
    }

    class Limit extends Audited {
        public long employeeAnnualDiscountLimitId;
        public long memberId;
        public int discountYearVal;
        public String limitStatusCd;
        public long baseDiscountLimitAmt;
        public long annualDiscountLimitAmt;
        public long reservedDiscountAmt;
        public long usedDiscountAmt;
        public long mergedUsedDiscountAmt;
        public Long mergedIntoDiscountLimitId;
        public LocalDateTime limitGrantedAt;
        /** 바꿀 금액. UPDATE의 인자로만 쓴다 */
        public long amt;
        public LocalDateTime at;

        /** 합친 계정은 한도를 넘을 수 있어 음수가 나온다 */
        public long left() { return annualDiscountLimitAmt - usedBefore(); }
        public long usedBefore() { return reservedDiscountAmt + usedDiscountAmt + mergedUsedDiscountAmt; }
    }

    /** 주문의 임직원 할인과 그 할인을 잡은 한도 */
    class OrderUse {
        public long memberId;
        public long limitId;
        public long discountAmt;
    }

    class ItemUse {
        public long memberId;
        public long limitId;
        public long discountAmt;
        public int orderQty;
        public int endedQty;
    }

    /** 자격 행이 없는 회원(1차에 가입)은 null */
    Eligibility findEligibility(@Param("memberId") long memberId);

    Limit findByYear(@Param("memberId") long memberId, @Param("year") int year);

    Limit find(@Param("id") long id);

    List<Limit> lock(@Param("ids") Collection<Long> ids);

    void insert(Limit row);

    /** 남은 한도 안에서만 잡는다. 0행이면 모자라거나 쓸 수 없는 상태다 */
    int reserve(Limit row);

    int confirm(Limit row);

    int release(Limit row);

    int restore(Limit row);

    /** 합쳐진 계정의 주문: 남는 행에 넘어온 금액도 함께 줄인다 */
    int reduceMerged(Limit row);

    /** 임직원 할인이 없는 주문이면 null */
    OrderUse findOrderUse(@Param("orderId") long orderId);

    ItemUse findItemUse(@Param("orderItemId") long orderItemId);

    List<ItemUse> findOrderItemUses(@Param("orderId") long orderId);
}
