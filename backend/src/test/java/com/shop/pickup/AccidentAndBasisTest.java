package com.shop.pickup;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.code.CodeCache;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.courier.domain.AccidentKind;
import com.shop.courier.service.AccidentQueryService;
import com.shop.courier.service.AccidentService;
import com.shop.courier.service.AccidentService.Register;
import com.shop.courier.service.AccidentService.Result;
import com.shop.courier.service.CourierRateService;
import com.shop.courier.service.RemoteAreaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.shop.courier.domain.AccidentKind.PICKUP;
import static com.shop.courier.domain.AccidentKind.SHIPMENT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 배송 사고(등록부터 청구, 청구 없이 끝내기)와 운임표·도서산간 기준 (배송 DC-237 A~DC-243 A, DC-252 A~DC-256 A).
 * 테스트 데이터의 박스를 쓴다. 이 시험만의 DB라 행을 지우지 않고, 시험마다 다른 박스나 조건을 쓴다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PickupFlowTest.Clocks.class})
class AccidentAndBasisTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long ADMIN = 7, OTHER = 9;

    @Autowired JdbcTemplate jdbc;
    @Autowired PickupFlowTest.MovableClock clock;
    @Autowired CodeCache codes;
    @Autowired AccidentService accidents;
    @Autowired AccidentQueryService queries;
    @Autowired CourierRateService rates;
    @Autowired RemoteAreaService areas;
    @Autowired PlatformTransactionManager tm;

    @BeforeEach
    void open() {
        clock.set(NOW);
        // V57(정책값 3개)이 아직 합쳐지지 않았으면 시험에서만 넣는다
        for (String[] v : new String[][]{{"990001", "ACCIDENT_NOTICE_PERIOD", "14"}, {"990002", "COMPENSATION_DUE_PERIOD", "30"}, {"990003", "COURIER_LIABILITY_PERIOD", "12"}})
            jdbc.update("""
                    INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ATTR1_VAL, CREATED_BY_TYPE_CD, CREATED_BY)
                    SELECT ?, g.CODE_GROUP_ID, g.CODE_GROUP_CD, ?, '시험', 'Test', '시험', 900, ?, 'SYSTEM', 'TEST' FROM SYS_CODE_GROUP g
                     WHERE g.CODE_GROUP_CD = 'DELIVERY_POLICY' AND NOT EXISTS (SELECT 1 FROM SYS_CODE c WHERE c.CODE_GROUP_CD = 'DELIVERY_POLICY' AND c.CODE_CD = ?)""", Long.valueOf(v[0]), v[1], v[2], v[1]);
        codes.reload();
    }

    private static <T> T admin(long id, Callable<T> c) {
        return ActorContext.callAs(Actor.admin(id), () -> {
            try {
                return c.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static <T> T admin(Callable<T> c) { return admin(ADMIN, c); }

    private static void fails(ErrorCode code, Callable<?> c) {
        assertThatThrownBy(() -> admin(c)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).as(e.getMessage()).isEqualTo(code));
    }

    private Result register(AccidentKind k, long box, String type) {
        return admin(() -> accidents.register(k, box, new Register(type, "CUSTOMER_REPORT", NOW.minusDays(1), "시험 사고", ADMIN, NOW.plusDays(1), null, true)));
    }

    private Map<String, Object> row(AccidentKind k, long id) { return jdbc.queryForMap("SELECT * FROM " + k.getTable() + " WHERE " + k.getIdColumn() + " = ?", id); }

    /** 둘을 함께 시작해 성공한 수를 센다. 진 쪽은 우리 오류여야 한다 */
    private int race(Callable<?> a, Callable<?> b) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> f = new ArrayList<>();
            for (Callable<?> c : List.of(a, b)) f.add(pool.submit(() -> {
                go.await();
                try {
                    admin(c);
                    return true;
                } catch (BusinessException | RowVersionConflictException e) {
                    return false;
                }
            }));
            go.countDown();
            return (f.get(0).get() ? 1 : 0) + (f.get(1).get() ? 1 : 0);
        } finally {
            pool.shutdownNow();
        }
    }

    // ---------------------------------------------------------------- 사고

    @Test
    @DisplayName("출고 박스의 일부 분실: 등록 → 상품 잇기 → 통지 → 접수 확인 → 청구 → 서류 → 보완. 기한은 등록할 때 계산하고 단계마다 이력이 남는다")
    void shipmentPartialLoss() {
        Result r = register(SHIPMENT, 4, "PARTIAL_LOSS");
        long id = r.accidentId();
        assertThat(row(SHIPMENT, id)).containsEntry("ACCIDENT_STATUS_CD", "RECEIVED").containsEntry("DEADLINE_BASE_DT", java.sql.Date.valueOf("2026-11-22"))
                .containsEntry("COURIER_NOTICE_DEADLINE_DT", java.sql.Date.valueOf("2026-12-06")).containsEntry("LIABILITY_EXPIRY_DT", java.sql.Date.valueOf("2027-11-22"));
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.register(SHIPMENT, 4, new Register("PARTIAL_LOSS", "CUSTOMER_REPORT", NOW.minusDays(1), null, null, null, null, true)));
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.register(SHIPMENT, 4, new Register("TOTAL_LOSS", "CUSTOMER_REPORT", NOW.minusDays(1), null, null, null, null, true)));
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.accepted(SHIPMENT, id, "CJ-1", NOW, 0));   // 통지 전
        // 미수령을 확정하지 않은 상품은 이을 수 없다
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.link(SHIPMENT, id, List.of(8L), 0));
        Result n = admin(() -> accidents.notifyCourier(SHIPMENT, id, NOW.minusHours(3), 0));
        Result c = admin(() -> accidents.accepted(SHIPMENT, id, " CJ-ACC-1 ", NOW.minusHours(2), n.rowVersion()));
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.claim(SHIPMENT, id, 10_000, NOW, null, c.rowVersion()));   // 상품을 잇지 않음
        jdbc.update("""
                UPDATE DLV_SHIPMENT_WAYBILL_ITEM SET CONFIRMED_SHORTAGE_QTY = 1, SHORTAGE_CAUSE_CD = 'COURIER_PARTIAL_LOSS', SHORTAGE_DAMAGE_CONFIRMED_AT = ?, SHORTAGE_DAMAGE_CONFIRMED_BY_ADMIN_USER_ID = 7,
                       SHORTAGE_DAMAGE_CONFIRMATION_BASIS_CN = '시험' WHERE SHIPMENT_WAYBILL_ID = 4 AND SHIPMENT_REQUEST_ITEM_ID = 8""", NOW);
        Result l = admin(() -> accidents.link(SHIPMENT, id, List.of(8L), c.rowVersion()));
        assertThat(jdbc.queryForObject("SELECT WAYBILL_ACCIDENT_ID FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_WAYBILL_ID = 4 AND SHIPMENT_REQUEST_ITEM_ID = 8", Long.class)).isEqualTo(id);
        long limit = queries.detail(SHIPMENT, id).remainingLimitAmt();
        assertThat(limit).isEqualTo(500_000);
        fails(ErrorCode.ACCIDENT_INPUT_INVALID, () -> accidents.claim(SHIPMENT, id, limit + 1, NOW, null, l.rowVersion()));
        Result m = admin(() -> accidents.claim(SHIPMENT, id, 68_000, NOW.minusHours(1), "FREIGHT_OFFSET", l.rowVersion()));
        assertThatThrownBy(() -> admin(() -> accidents.proofSubmitted(SHIPMENT, id, NOW, l.rowVersion()))).isInstanceOf(RowVersionConflictException.class);
        Result p = admin(() -> accidents.proofSubmitted(SHIPMENT, id, NOW, m.rowVersion()));
        assertThat(row(SHIPMENT, id)).containsEntry("COMPENSATION_DUE_DT", java.sql.Date.valueOf("2027-01-05"));
        clock.set(NOW.plusDays(2));
        Result q = admin(() -> accidents.supplementRequested(SHIPMENT, id, NOW.plusDays(1), LocalDate.of(2026, 12, 12), p.rowVersion()));
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.supplementRequested(SHIPMENT, id, NOW.plusDays(2), null, q.rowVersion()));
        admin(() -> accidents.supplementSubmitted(SHIPMENT, id, NOW.plusDays(2), q.rowVersion()));
        assertThat(jdbc.queryForList("SELECT AFTER_STATUS_CD FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'DLV_WAYBILL_ACCIDENT' AND TARGET_ROW_ID = ? ORDER BY STATUS_HIST_ID", String.class, id))
                .containsExactly("RECEIVED", "COURIER_NOTIFIED", "COURIER_ACCEPTED", "COMPENSATION_CLAIMED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_DATA_CHANGE_LOG WHERE TARGET_TABLE_NM = 'DLV_WAYBILL_ACCIDENT' AND TARGET_ROW_ID = ?", Integer.class, id)).isEqualTo(1);
        AccidentQueryService.Detail d = queries.detail(SHIPMENT, id);
        assertThat(d.closeReasons()).containsExactlyInAnyOrder("CLAIM_WITHDRAWN", "NO_LOSS", "DUPLICATE_CASE");
        assertThat(d.actions().get("EDIT")).isNull();
        assertThat(d.actions().get("CLAIM")).isNotNull();
    }

    @Test
    @DisplayName("배상을 받은 박스에 새 사고: 지난 사고를 확인해야 등록되고, 같은 유형의 배상 청구는 막힌다. 한도에서 앞 사고의 승인액을 뺀다")
    void pastAccident() {
        fails(ErrorCode.ACCIDENT_CONFIRM_REQUIRED, () -> accidents.register(SHIPMENT, 1, new Register("PARTIAL_LOSS", "CUSTOMER_REPORT", NOW.minusDays(1), null, null, null, null, false)));
        Result r = register(SHIPMENT, 1, "PARTIAL_LOSS");
        AccidentQueryService.Detail d = queries.detail(SHIPMENT, r.accidentId());
        assertThat(d.pastAccidents()).extracting(a -> a.accidentId).contains(2L);
        assertThat(d.remainingLimitAmt()).as("50만 원에서 승인 8만 원을 뺀다").isEqualTo(420_000);
        // 유형을 훼손으로 바꾸려 하면 열린 훼손 사고와 겹친다
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.changeType(SHIPMENT, r.accidentId(), "DAMAGE", null, 0));
        Result c = admin(() -> accidents.close(SHIPMENT, r.accidentId(), "NO_LOSS", "다시 세어 보니 모두 있음", 0));
        assertThat(row(SHIPMENT, r.accidentId())).containsEntry("ACCIDENT_STATUS_CD", "CLOSED").containsEntry("NEXT_FOLLOWUP_AT", null);
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.notifyCourier(SHIPMENT, r.accidentId(), NOW, c.rowVersion()));
        assertThat(queries.detail(SHIPMENT, r.accidentId()).closeReasons()).isEmpty();
    }

    @Test
    @DisplayName("회수 박스 분실: 도착 예정일이 기준이고, 분실로 확정하지 않은 상품은 잇지 못한다. 도착한 박스는 전부 분실로 등록할 수 없다")
    void pickupTotalLoss() {
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.register(PICKUP, 1, new Register("TOTAL_LOSS", "COURIER_NOTICE", NOW.minusDays(1), null, null, null, null, true)));
        Integer open = jdbc.queryForObject("SELECT COUNT(*) FROM DLV_PICKUP_WAYBILL_ACCIDENT WHERE PICKUP_WAYBILL_ID = 3 AND ACCIDENT_STATUS_CD <> 'CLOSED'", Integer.class);
        if (open == 0) {
            Result r = register(PICKUP, 3, "TOTAL_LOSS");
            assertThat(row(PICKUP, r.accidentId())).containsEntry("DEADLINE_BASE_DT", java.sql.Date.valueOf("2026-11-27")).containsEntry("COURIER_NOTICE_DEADLINE_DT", null);
        } else {
            fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.register(PICKUP, 3, new Register("TOTAL_LOSS", "COURIER_NOTICE", NOW.minusDays(1), null, null, null, null, true)));
        }
    }

    @Test
    @DisplayName("같은 박스에 같은 사고를 동시에 등록하면 하나만 남고, 같은 사고를 동시에 통지하면 하나만 성공한다")
    void accidentRaces() throws Exception {
        Callable<Result> reg = () -> accidents.register(SHIPMENT, 3, new Register("MISDELIVERY", "INTERNAL_CHECK", NOW.minusDays(1), null, null, null, null, true));
        assertThat(race(reg, reg)).isEqualTo(1);
        long id = jdbc.queryForObject("SELECT WAYBILL_ACCIDENT_ID FROM DLV_WAYBILL_ACCIDENT WHERE SHIPMENT_WAYBILL_ID = 3", Long.class);
        assertThat(race(() -> accidents.notifyCourier(SHIPMENT, id, NOW, 0), () -> accidents.notifyCourier(SHIPMENT, id, NOW, 0))).isEqualTo(1);
        assertThat(row(SHIPMENT, id)).containsEntry("ROW_VER", 1L).containsEntry("DEADLINE_BASE_DT", null);
    }

    @Test
    @DisplayName("사고 목록: 담당 창고만, 조건마다 SQL이 돈다")
    void accidentList() {
        for (AccidentKind k : AccidentKind.values()) {
            assertThat(queries.list(k, new AccidentQueryService.Search(null, null, null, null, null, false, false, null, null, null), null).items()).isNotNull();
            assertThat(queries.list(k, new AccidentQueryService.Search("561234567801", "CJ", "RECEIVED", "DELAY", 7L, true, true, 3, 1, 20), List.of(1L)).items()).isEmpty();
            assertThat(queries.list(k, new AccidentQueryService.Search(null, null, null, null, null, false, false, null, null, null), List.of()).totalCnt()).isZero();
        }
        assertThat(queries.box(SHIPMENT, 1).lines()).isNotEmpty().allSatisfy(l -> {
            assertThat(l.orderNo).isNotNull();
            if (!l.targetTypeCd.equals("ORDER_FREEBIE")) assertThat(l.itemNm).isNotNull();
        });
    }

    // ---------------------------------------------------------------- 운임표

    private static CourierRateService.Input rate(String box, int min, Integer max, long base, String start, String end, Long prev, String reason) {
        return new CourierRateService.Input("CJ-T-1", "PICKUP", "STANDARD", box, "NONE", min, max, base, 0, null, false, LocalDate.parse(start), end == null ? null : LocalDate.parse(end),
                prev, reason, reason.equals("INITIAL") ? null : "시험 정정", "DOC-1");
    }

    private CourierRateService.Applied applied(String box, Integer gram, String day) {
        return new TransactionTemplate(tm).execute(t -> rates.apply("PICKUP", "STANDARD", box, "NONE", gram, LocalDate.parse(day)).orElse(null));
    }

    private long ver(String table, String key, long id) { return jdbc.queryForObject("SELECT ROW_VER FROM " + table + " WHERE " + key + " = ?", Long.class, id); }
    private long rateVer(long id) { return ver("DLV_COURIER_RATE", "COURIER_RATE_ID", id); }

    @Test
    @DisplayName("운임표: 다른 관리자가 확인해야 쓰이고, 쓴 단가는 고치지 못해 입력 정정으로 바꾼다. 무게 5,000g은 0~5,000 구간이다")
    void rateLifecycle() {
        long a = admin(() -> rates.create(rate("LARGE", 0, 5000, 2050, "2026-12-01", null, null, "INITIAL"), ADMIN));
        long b = admin(() -> rates.create(rate("LARGE", 5000, null, 4000, "2026-12-01", null, null, "INITIAL"), ADMIN));
        fails(ErrorCode.COURIER_BASIS_CONFLICT, () -> rates.create(rate("LARGE", 4999, 6000, 1, "2027-01-01", null, null, "INITIAL"), ADMIN));
        assertThat(applied("LARGE", 5000, "2026-12-06")).as("확인 전에는 쓰지 않는다").isNull();
        fails(ErrorCode.COURIER_BASIS_SELF_VERIFY, () -> { rates.verify(a, 0, ADMIN); return null; });
        admin(OTHER, () -> { rates.verify(a, 0, OTHER); return null; });
        admin(OTHER, () -> { rates.verify(b, 0, OTHER); return null; });
        assertThat(applied("LARGE", 5000, "2026-12-06").baseFreightAmt()).isEqualTo(2050);
        assertThat(applied("LARGE", 5001, "2026-12-06").baseFreightAmt()).isEqualTo(4000);
        assertThat(applied("LARGE", null, "2026-12-06")).as("무게를 모르면 하나로 정해지지 않아 비운다").isNull();
        fails(ErrorCode.COURIER_BASIS_CONFLICT, () -> { rates.update(a, rate("LARGE", 0, 5000, 2500, "2026-12-01", null, null, "INITIAL"), rateVer(a), ADMIN); return null; });

        long fix = admin(() -> rates.create(rate("LARGE", 0, 5000, 2500, "2026-12-01", null, a, "INPUT_CORRECTION"), ADMIN));
        assertThat(applied("LARGE", 1000, "2026-12-06").baseFreightAmt()).as("정정이 확인되기 전에는 원래 단가").isEqualTo(2050);
        admin(OTHER, () -> { rates.verify(fix, 0, OTHER); return null; });
        assertThat(applied("LARGE", 1000, "2026-12-06").courierRateId()).isEqualTo(fix);
        fails(ErrorCode.COURIER_BASIS_CONFLICT, () -> rates.create(rate("LARGE", 0, 5000, 2600, "2026-12-01", null, a, "INPUT_CORRECTION"), ADMIN));
        fails(ErrorCode.COURIER_BASIS_CONFLICT, () -> { rates.delete(a, rateVer(a)); return null; });

        admin(OTHER, () -> { rates.shorten(b, LocalDate.of(2026, 12, 31), rateVer(b), OTHER); return null; });
        assertThat(applied("LARGE", 6000, "2027-01-01")).isNull();
        assertThat(rates.gaps(LocalDate.of(2027, 1, 1))).anySatisfy(g -> assertThat(g).isEqualTo(new CourierRateService.Gap("PICKUP", "STANDARD", "LARGE", "NONE", 5000, null)));
        assertThat(rates.list("PICKUP", "LARGE", "NONE", LocalDate.of(2026, 12, 6), false, 1, 10).totalCnt()).isEqualTo(3);
    }

    @Test
    @DisplayName("겹치는 단가나 지역을 두 사람이 동시에 넣으면 하나만 들어간다")
    void basisRaces() throws Exception {
        assertThat(race(() -> rates.create(rate("EXTRA_LARGE", 0, null, 1000, "2026-12-01", null, null, "INITIAL"), ADMIN),
                () -> rates.create(rate("EXTRA_LARGE", 3000, null, 2000, "2026-12-15", null, null, "INITIAL"), ADMIN))).isEqualTo(1);
        assertThat(race(() -> areas.create(area("40200", null, "ISLAND_MOUNTAIN", "2026-12-01"), ADMIN), () -> areas.create(area("40200", null, "ISLAND_MOUNTAIN", "2026-12-20"), ADMIN))).isEqualTo(1);
    }

    // ---------------------------------------------------------------- 도서산간

    private static RemoteAreaService.Input area(String postal, String dong, String kind, String start) {
        return new RemoteAreaService.Input(postal, dong, kind, "시험 지역", LocalDate.parse(start), null, true, true, null, 3, 3, false, "COURIER_NOTICE", "CJ-2026-12", "시험 값", LocalDate.of(2026, 11, 30));
    }

    @Test
    @DisplayName("도서산간 기준: 확인 필요는 조건을 비우고 확인하지 못한다. 쓰는 기준은 종료일만 앞당긴다")
    void areaLifecycle() {
        long id = admin(() -> areas.create(new RemoteAreaService.Input("59100", null, null, "시험 섬", LocalDate.of(2026, 12, 1), null, null, null, null, null, null, null,
                "UNVERIFIED", null, "택배사 답을 기다림", LocalDate.of(2026, 11, 30)), ADMIN));
        fails(ErrorCode.COURIER_BASIS_CONFLICT, () -> { areas.verify(id, 0, OTHER); return null; });
        admin(() -> { areas.update(id, area("59100", null, "ISLAND_MOUNTAIN", "2026-12-01"), 0, ADMIN); return null; });
        fails(ErrorCode.COURIER_BASIS_SELF_VERIFY, () -> { areas.verify(id, 1, ADMIN); return null; });
        admin(OTHER, () -> { areas.verify(id, 1, OTHER); return null; });
        fails(ErrorCode.COURIER_BASIS_CONFLICT, () -> { areas.update(id, area("59100", null, "JEJU", "2026-12-01"), 2, ADMIN); return null; });
        fails(ErrorCode.COURIER_BASIS_CONFLICT, () -> areas.create(area("59100", null, "JEJU", "2026-12-10"), ADMIN));
        admin(() -> areas.create(area("59100", "4613010100", "NONE", "2026-12-01"), ADMIN));   // 법정동 예외는 따로
        fails(ErrorCode.COURIER_BASIS_INVALID, () -> areas.create(area("59101", null, "NONE", "2026-12-01"), ADMIN));
        admin(OTHER, () -> { areas.shorten(id, LocalDate.of(2026, 12, 31), 2, OTHER); return null; });
        admin(() -> areas.create(area("59100", null, "JEJU", "2027-01-01"), ADMIN));
        assertThat(areas.list("59100", null, null, LocalDate.of(2026, 12, 6), false, 1, 10).totalCnt()).isEqualTo(2);
    }
}
