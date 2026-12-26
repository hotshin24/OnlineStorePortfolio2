package com.shop.settlement;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 정산 달의 상태를 바꾸는 곳. UPDATE마다 앞 상태와 행 버전을 조건으로 건다 */
@Mapper
public interface SettlementClosingMapper {

    /** 정산 달을 모두 연월 순서로 잠근다. 앞뒤 달을 함께 보아야 하고, 매출 인식과 조정이 넣는 동안에는 기다린다 */
    List<Month> lockMonths();

    int preClose(Change c);

    Reopening lockReopening(@Param("id") long id);

    int requestReopening(Change c);

    int decideReopening(Change c);

    boolean sameJournal(@Param("id") long id, @Param("settlementClosingId") long settlementClosingId);

    int approveReopening(Change c);

    int reopen(Change c);

    int finishReopening(Change c);

    class Reopening {
        public long closingReopeningId, requestedByAdminUserId, rowVer;
        public int beforeClosingVersionNo;
        public String beforeClosingStatusCd, beforeAccountingPolicyVer, closingReopeningStatusCd, requestReasonCn;
    }

    int close(Change c);

    int cancelClose(Change c);

    int handOver(Change c);

    int finalizeMonth(Change c);

    /** 구매 확정 뒤 받지 못한 것으로 확정해 환불했는데 매출은 그대로인 것 (WC-469 대기). first와 next는 환불 요청을 만든 때 */
    UnbookedRefund findUnbookedMissingRefunds(@Param("ym") String ym, @Param("next") LocalDate next);

    /** 회계 시스템 계정 번호를 아직 모르는 전기 자료 줄 */
    int countUnmappedAccounts(@Param("closingId") long closingId);

    class Month { public int closingVersionNo; public String accountingPolicyVer; public long settlementClosingId, rowVer; public String closingYm, settlementClosingStatusCd; public Long preClosedByAdminUserId; public LocalDateTime handedOverAt; }

    class UnbookedRefund { public int cnt; public long amt; }

    class Change extends Audited {
        public long reopeningId, reopeningVer;
        public long settlementClosingId, rowVer;
        public Long adminUserId;
        public int openDifferenceCnt;
        public String noteCn, accountingPolicyVer, decisionCd;
        public LocalDateTime at;
    }
}
