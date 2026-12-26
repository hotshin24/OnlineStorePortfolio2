package com.shop.payment.deposit;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface DepositPayoutMapper {
    /** 계좌·인증·은행 거래 정보는 조회 대상에 넣지 않는다. */
    class Row extends Audited {
        public Long id;
        public long memberId;
        public String requestKey;
        public String status;
        public long amount;
        public LocalDateTime requestedAt;
        public LocalDateTime canceledAt;
        public LocalDateTime completedAt;
        public LocalDateTime failedAt;
    }
    Row findByKey(@Param("key") String key);
    Row find(@Param("id") long id);
    Row lock(@Param("id") long id);
    List<Row> search(@Param("memberId") Long memberId, @Param("beforeId") Long beforeId, @Param("size") int size);
    int insert(Row row);
    int cancel(Row row);
}
