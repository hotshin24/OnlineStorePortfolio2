package com.shop.settlement;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.settlement.SettlementViews.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 월 정산 마감과 대사 차이의 조회, 차이 건의 맡기와 해결. 넣은 행은 시험마다 되돌린다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@Transactional
class SettlementQueryTest {

    static final List<String> ALL = List.of("SCM_SETTLEMENT_CLOSING:READ", "SCM_SETTLEMENT_CLOSING:WRITE", "SCM_SETTLEMENT_CLOSING:APPROVE", "SCM_SETTLEMENT_RECONCILIATION:WRITE");

    @Autowired SettlementQueryService service;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    long closingId, sept, oct;

    @BeforeEach
    void rows() {
        jdbc.update("INSERT INTO SCM_SETTLEMENT_MONTHLY_CLOSING (CLOSING_YM, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('203110', 'SYSTEM', 'TEST')");
        closingId = last();
        sept = difference(run("2031-09-01", "2031-09-30"), "SEPT", 1000);
        oct = difference(run("2031-10-01", "2031-10-31"), "OCT", -52000);
    }

    long last() { return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class); }

    long run(String from, String to) {
        jdbc.update("INSERT INTO SCM_SETTLEMENT_RECONCILIATION_RUN (RECONCILIATION_KIND_CD, PERIOD_START_DT, PERIOD_END_DT, SETTLEMENT_RUN_STATUS_CD, STARTED_AT, FINISHED_AT, EXECUTED_BY_ADMIN_USER_ID,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('PG_FEE', ?, ?, 'COMPLETED', NOW(6), NOW(6), 1, 'SYSTEM', 'TEST')", from, to);
        return last();
    }

    long difference(long run, String key, long amt) {
        jdbc.update("INSERT INTO SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE (SETTLEMENT_RUN_ID, LAST_SETTLEMENT_RUN_ID, DIFFERENCE_TYPE_CD, DIFFERENCE_AMT, OUR_AMT, COUNTERPART_AMT, TARGET_TABLE_NM, TARGET_ROW_ID,"
                + " DIFFERENCE_KEY_VAL, FIRST_DETECTED_AT, LAST_DETECTED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, ?, 'AMOUNT_MISMATCH', ?, ?, 0, 'PAY_PAYMENT', 1, ?, NOW(6), NOW(6), 'SYSTEM', 'TEST')", run, run, amt, amt, "TEST:" + key);
        return last();
    }

    void cost(long sku, String status) {
        boolean known = !"UNKNOWN".equals(status);
        jdbc.update("INSERT INTO SCM_SETTLEMENT_ITEM_MONTHLY_COST (COST_YM, SKU_ID, COST_BASIS_STATUS_CD, AVERAGE_UNIT_COST_AMT, OPENING_AMT, INBOUND_QTY, INBOUND_AMT, SOLD_QTY, COST_OF_GOODS_SOLD_AMT,"
                        + " OTHER_OUT_AMT, CLOSING_QTY, CLOSING_AMT, CALCULATED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('203110', ?, ?, ?, ?, 10, 200000, 6, ?, ?, 4, ?, NOW(6), 'SYSTEM', 'TEST')",
                sku, status, known ? 20000 : null, known ? 0 : null, known ? 120000 : null, known ? 0 : null, known ? 80000 : null);
    }

    static Map<String, String> levels(ClosingDetail d) { return d.checks().stream().collect(Collectors.toMap(Check::checkCd, Check::levelCd)); }

    <T> T as(long admin, java.util.function.Supplier<T> work) { return ActorContext.callAs(Actor.admin(admin), work::get); }

    @Test
    @DisplayName("모르는 원가는 0원이 아니라 빈 값이고 마감을 막음. 승인된 추정은 알리기만 함")
    void unknownCost() {
        cost(1, "UNKNOWN");
        cost(2, "CONFIRMED");
        cost(3, "ESTIMATED");
        ClosingDetail d = service.closing("2031-10", ALL);
        assertThat(d.unknownCostItemCnt()).isEqualTo(1);
        assertThat(d.estimatedCostItemCnt()).isEqualTo(1);
        assertThat(levels(d)).containsEntry("UNKNOWN_COST", "CLOSE").containsEntry("ESTIMATED_COST", "NOTE");
        ItemCostPage p = service.itemCosts("2031-10", null, 1, 50);
        assertThat(p.totalCnt()).isEqualTo(3);
        ItemCost unknown = p.items().getFirst();   // 모르는 것이 맨 위
        assertThat(unknown.costBasisStatusCd).isEqualTo("UNKNOWN");
        assertThat(unknown.averageUnitCostAmt).isNull();
        assertThat(unknown.costOfGoodsSoldAmt).isNull();
        assertThat(unknown.closingAmt).isNull();
        assertThat(unknown.itemNo).isEqualTo(jdbc.queryForObject("SELECT SKU_NO FROM PRD_SKU WHERE SKU_ID = 1", String.class));
        assertThat(service.itemCosts("2031-10", "CONFIRMED", 1, 50).items()).singleElement().satisfies(c -> assertThat(c.closingAmt).isEqualTo(80000L));
        assertThat(service.itemCosts("2031-10", null, 2, 2).items()).hasSize(1);
    }

    @Test
    @DisplayName("그 달 생산 입고에 확정 원가가 없으면 막음. 원가 행이 아예 없어도 막음")
    void provisionalReceipt() {
        assertThat(levels(service.closing("2031-10", ALL))).containsEntry("PROVISIONAL_RECEIPT", "OK");
        jdbc.update("UPDATE INV_STOCK_LEDGER SET BUSINESS_DT = '2031-10-05', CREATED_AT = '2031-10-05 10:00:00' WHERE STOCK_LEDGER_REASON_CD = 'PRODUCTION_INBOUND' AND INBOUND_PLAN_ID = 6 AND REVERSED_STOCK_LEDGER_ID IS NULL ORDER BY STOCK_LEDGER_ID LIMIT 1");
        ClosingDetail d = service.closing("2031-10", ALL);
        assertThat(d.provisionalReceiptCnt()).isEqualTo(1);
        assertThat(levels(d)).containsEntry("PROVISIONAL_RECEIPT", "CLOSE");
    }

    @Test
    @DisplayName("그 달의 차이만 세고 앞선 달의 것은 따로 알림. 집계를 만들지 않은 달은 차변과 대변이 같다고 하지 않음")
    void monthOfDifference() {
        ClosingDetail d = service.closing("2031-10", ALL);
        assertThat(d.openDifferenceCnt()).isEqualTo(1);
        assertThat(d.openDifferenceAmt()).isEqualTo(52000);
        assertThat(levels(d)).containsEntry("OPEN_DIFFERENCE", "MEMO").containsEntry("OLDER_OPEN_DIFFERENCE", "NOTE").containsEntry("JOURNAL_BALANCE", "CLOSE").containsEntry("INVENTORY_CLOSING", "CLOSE");
        assertThat(service.closings("2031").items()).singleElement().satisfies(r -> {
            assertThat(r.closingYm()).isEqualTo("2031-10");
            assertThat(r.openDifferenceCnt()).isEqualTo(1);
            assertThat(r.blockCnt()).isPositive();
        });
        assertThat(service.closings("2032").items()).isEmpty();
        assertThat(service.closings(null).years()).contains("2031");
    }

    @Test
    @DisplayName("차변과 대변이 다르면 다른 금액과 함께 막음")
    void journalBalance() {
        journal("DEBIT", 1, 100000);
        journal("CREDIT", 1, 99000);
        ClosingDetail d = service.closing("2031-10", ALL);
        assertThat(d.checks()).filteredOn(c -> c.checkCd().equals("JOURNAL_BALANCE")).singleElement()
                .satisfies(c -> assertThat(c.levelCd() + c.messageCn()).startsWith("CLOSE").contains("1,000원"));
        journal("CREDIT", 2, 1000);
        assertThat(levels(service.closing("2031-10", ALL))).containsEntry("JOURNAL_BALANCE", "OK");
        assertThat(d.journals()).allSatisfy(j -> assertThat(j.accountNm).isNotEqualTo(j.accountCd));   // 공통코드의 이름
    }

    void journal(String side, int sn, long amt) {
        String account = jdbc.queryForObject("SELECT CODE_CD FROM SYS_CODE WHERE CODE_GROUP_ID = 1809 ORDER BY SORT_SN, CODE_ID LIMIT 1 OFFSET " + (sn - 1), String.class);   // 같은 계정, 같은 쪽은 한 줄이다
        String source = jdbc.queryForObject("SELECT c.CODE_CD FROM SYS_CODE c JOIN SYS_CODE_GROUP_COLUMN g ON g.CODE_GROUP_ID = c.CODE_GROUP_ID"
                + " WHERE g.TABLE_NM = 'SCM_SETTLEMENT_JOURNAL_SUMMARY' AND g.COLUMN_NM = 'JOURNAL_SOURCE_CD' ORDER BY c.CODE_ID LIMIT 1", String.class);
        jdbc.update("INSERT INTO SCM_SETTLEMENT_JOURNAL_SUMMARY (SETTLEMENT_CLOSING_ID, ACCOUNT_CD, DEBIT_CREDIT_CD, JOURNAL_LINE_SN, EXTERNAL_ACCOUNT_NO, JOURNAL_AMT, JOURNAL_SOURCE_CD, CALCULATED_AT,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, ?, ?, '1000', ?, ?, NOW(6), 'SYSTEM', 'TEST')", closingId, account, side, "DEBIT".equals(side) ? sn : 100 + sn, amt, source);
    }

    @Test
    @DisplayName("권한이 없는 단추는 열쇠가 없고, 열지 않은 달은 404, 잘못 쓴 달은 400")
    void actionsAndMissing() {
        assertThat(service.closing("2031-10", List.of("SCM_SETTLEMENT_CLOSING:READ")).actions()).isEmpty();
        assertThat(service.closing("2031-10", List.of("SCM_SETTLEMENT_CLOSING:WRITE")).actions()).containsOnlyKeys("preClose");
        assertThat(service.closing("2031-10", ALL).actions()).containsOnlyKeys("preClose", "close", "handOver", "cancelClose", "finalize")
                .satisfies(m -> assertThat(m.entrySet().stream().filter(e -> e.getValue() == null).map(java.util.Map.Entry::getKey).toList()).as("미마감인 달은 가마감만").containsExactly("preClose"));
        assertCode(() -> service.closing("2031-11", ALL), ErrorCode.SETTLEMENT_NOT_FOUND);
        assertCode(() -> service.closing("203110", ALL), ErrorCode.SETTLEMENT_INVALID);
        assertCode(() -> service.closings("20a1"), ErrorCode.SETTLEMENT_INVALID);
    }

    @Test
    @DisplayName("화면이 받는 모양: 장부 표시와 가짜 업체 표시가 맨 위에 있고, 차이 건의 칸은 펼쳐져 나감")
    void jsonShape() {
        JsonNode d = json.valueToTree(service.difference(oct, 1, ALL));
        assertThat(d.get("dataSourceCd").asString()).isEqualTo("DB");
        assertThat(d.get("fakeVendorYn").asString()).isEqualTo("Y");   // 시험 서버의 결제사는 가짜
        assertThat(d.get("reconciliationDifferenceId").asLong()).isEqualTo(oct);
        assertThat(d.get("targetText").asString()).startsWith("결제 ");
        assertThat(d.has("difference")).isFalse();
        assertThat(d.get("resolutionCds").toString()).doesNotContain("LOSS_POSTED");
        assertThat(d.get("actions").get("assign").isNull()).isTrue();   // 지금 할 수 있음
        assertThat(d.get("actions").get("resolve").isNull()).isFalse();
        assertThat(json.valueToTree(service.closings("2031")).get("fakeVendorYn").asString()).isEqualTo("Y");
    }

    @Test
    @DisplayName("차이 건: 맡은 사람만 해결하고, 대사가 금액을 고친 뒤에는 옛 화면으로 해결하지 못함")
    void assignAndResolve() {
        assertCode(() -> resolve(1, 0), ErrorCode.SETTLEMENT_STATE);   // 맡기 전
        as(1, () -> { service.assign(oct, 1, 0); return null; });
        assertThat(service.difference(oct, 1, ALL).difference().differenceStatusCd).isEqualTo("IN_PROGRESS");
        assertCode(() -> resolve(3, 1), ErrorCode.SETTLEMENT_STATE);   // 남의 것
        jdbc.update("UPDATE SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE SET DIFFERENCE_AMT = -60000, ROW_VER = ROW_VER + 1 WHERE RECONCILIATION_DIFFERENCE_ID = ?", oct);
        assertThatThrownBy(() -> resolve(1, 1)).isInstanceOf(RowVersionConflictException.class);
        assertCode(() -> as(1, () -> { service.resolve(oct, 1, "LOSS_POSTED", "손실로", 2); return null; }), ErrorCode.SETTLEMENT_INVALID);
        assertCode(() -> as(1, () -> { service.resolve(oct, 1, "ACCEPTED", " ", 2); return null; }), ErrorCode.SETTLEMENT_INVALID);
        resolve(1, 2);
        Map<String, Object> r = jdbc.queryForMap("SELECT DIFFERENCE_STATUS_CD, DIFFERENCE_RESOLUTION_CD, RESOLVED_AT, UPDATED_BY, ROW_VER FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE"
                + " WHERE RECONCILIATION_DIFFERENCE_ID = ?", oct);
        assertThat(r).containsEntry("DIFFERENCE_STATUS_CD", "RESOLVED").containsEntry("DIFFERENCE_RESOLUTION_CD", "ACCEPTED").containsEntry("UPDATED_BY", "1").containsEntry("ROW_VER", 3L);
        assertThat(r.get("RESOLVED_AT")).isNotNull();
        assertCode(() -> as(1, () -> { service.assign(oct, 1, 3); return null; }), ErrorCode.SETTLEMENT_STATE);   // 끝난 것
        assertThat(service.closing("2031-10", ALL).openDifferenceCnt()).isZero();
    }

    void resolve(long admin, long rowVer) { as(admin, () -> { service.resolve(oct, admin, "ACCEPTED", "수수료 반올림", rowVer); return null; }); }

    @Test
    @DisplayName("차이 건 목록: 기간, 상태, 내 것, 되풀이 조건")
    void differenceSearch() {
        java.time.LocalDate from = java.time.LocalDate.of(2031, 9, 1), to = java.time.LocalDate.of(2031, 9, 30);
        assertThat(ids(new DifferenceSearch("PG_FEE", "AMOUNT_MISMATCH", "UNSOLVED", from, to, null, false))).containsExactly(sept);
        assertThat(ids(new DifferenceSearch(null, null, "RESOLVED", from, to.plusMonths(1), null, false))).isEmpty();
        assertThat(ids(new DifferenceSearch(null, null, "ALL", from, to.plusMonths(1), 1L, false))).isEmpty();
        assertThat(ids(new DifferenceSearch(null, null, "ALL", from, to.plusMonths(1), null, true))).isEmpty();
        assertThat(ids(new DifferenceSearch(null, null, "ALL", from, to.plusMonths(1), null, false))).containsExactlyInAnyOrder(sept, oct);
        assertCode(() -> service.differences(new DifferenceSearch(null, null, "X", null, null, null, false), 1, 50), ErrorCode.SETTLEMENT_INVALID);
    }

    List<Long> ids(DifferenceSearch q) { return service.differences(q, 1, 50).items().stream().map(d -> d.reconciliationDifferenceId).toList(); }

    static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable c, ErrorCode code) {
        assertThatThrownBy(c).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}
