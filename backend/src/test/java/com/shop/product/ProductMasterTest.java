package com.shop.product;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.service.ProductMasterService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 상품 마스터 관리자 API (상품 PC-353 A·PC-354 A, 구현 IM-481 A~IM-489 A).
 * 테스트 데이터: 브랜드 MW(1)·라인 MWS(2, 사용)·MWA(3, 개편 중지)·MWL(4, 사용 시작 전), 시즌 26FW(1, 운영 중)·27SS(4, 기획 중),
 * 컬러 초안 BG(7)·BY(8)(관리자 7 등록). 관리자 3은 브랜드 전체 범위·컬러 승인 권한, 관리자 7은 브랜드 1·2, 관리자 12는 브랜드 3.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class ProductMasterTest {

    static final List<String> TABLES = List.of("PRD_BRAND", "PRD_SEASON", "PRD_CATEGORY", "PRD_COLOR");
    static final Map<String, String> PK = Map.of("PRD_BRAND", "BRAND_ID", "PRD_SEASON", "SEASON_ID", "PRD_CATEGORY", "CATEGORY_ID", "PRD_COLOR", "COLOR_ID");
    static final long MD = 7, ROOT = 3, OTHER_MD = 12;

    @Autowired JdbcTemplate jdbc;
    @Autowired ProductMasterService masters;
    @Autowired org.springframework.transaction.PlatformTransactionManager tm;

    final Map<String, List<Map<String, Object>>> saved = new HashMap<>();
    final Map<String, List<String>> cols = new HashMap<>();
    long maxReserved, maxChange, maxHist;

    @BeforeEach
    void save() {
        for (String t : TABLES) {
            cols.put(t, jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?"
                    + " AND EXTRA NOT LIKE '%GENERATED%' ORDER BY ORDINAL_POSITION", String.class, t));
            saved.put(t, jdbc.queryForList("SELECT " + String.join(", ", cols.get(t)) + " FROM " + t));
        }
        maxReserved = max("RETIRED_KEY_ID", "SYS_RETIRED_KEY");
        maxChange = max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG");
        maxHist = max("STATUS_HIST_ID", "SYS_STATUS_HIST");
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_RETIRED_KEY WHERE RETIRED_KEY_ID > ?", maxReserved);
        jdbc.update("DELETE FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", maxChange);
        jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE STATUS_HIST_ID > ?", maxHist);
        for (String t : TABLES) {
            String pk = PK.get(t);
            List<Object> ids = saved.get(t).stream().map(r -> r.get(pk)).toList();
            if (!"PRD_SEASON".equals(t))
                jdbc.update("UPDATE " + t + " SET SUCCESSOR_" + t.substring(4) + "_ID = NULL WHERE " + pk + " NOT IN ("
                        + ids.stream().map(String::valueOf).collect(Collectors.joining(",")) + ")");
            jdbc.update("DELETE FROM " + t + " WHERE " + pk + " NOT IN (" + ids.stream().map(String::valueOf).collect(Collectors.joining(",")) + ") ORDER BY " + pk + " DESC");
            List<Object> present = jdbc.queryForList("SELECT " + pk + " FROM " + t, Object.class);
            for (Map<String, Object> r : saved.get(t)) {
                List<String> c = cols.get(t);
                if (!present.contains(r.get(pk))) {
                    jdbc.update("INSERT INTO " + t + " (" + String.join(", ", c) + ") VALUES (" + c.stream().map(x -> "?").collect(Collectors.joining(", ")) + ")",
                            c.stream().map(r::get).toArray());
                    continue;
                }
                List<String> set = c.stream().filter(x -> !x.equals(pk)).toList();
                List<Object> args = new ArrayList<>(set.stream().map(r::get).toList());
                args.add(r.get(pk));
                jdbc.update("UPDATE " + t + " SET " + set.stream().map(x -> x + " = ?").collect(Collectors.joining(", ")) + " WHERE " + pk + " = ?", args.toArray());
            }
        }
    }

    // ---------------------------------------------------------------- 브랜드·라인

    @Test
    @DisplayName("브랜드: 새 브랜드는 전체 범위만·라인은 상위 범위, 새 행은 사용 시작 전, 고시 기본값 채우면 개정 번호, 모두 채워야 열림, 라인이 있으면 상위 중지 409, 공개된 경로 키 409")
    void brandFlow() {
        code(() -> as(MD, () -> masters.createBrand(MD, body("brandCd", "QA", "brandTypeCd", "BRAND", "brandNm", "큐에이", "brandEnglishNm", "QA"))),
                ErrorCode.ADMIN_SCOPE_DENIED);
        long qa = as(ROOT, () -> masters.createBrand(ROOT, body("brandCd", "QA", "brandTypeCd", "BRAND", "brandNm", "큐에이", "brandEnglishNm", "QA")));
        assertThat(row("PRD_BRAND", "BRAND_ID", qa)).containsEntry("USE_YN", "N").containsEntry("BRAND_STOP_REASON_CD", "PREPARING");
        code(() -> as(OTHER_MD, () -> masters.createBrand(OTHER_MD, body("brandCd", "MWX", "brandTypeCd", "LINE", "parentBrandId", 1, "brandNm", "엑스", "brandEnglishNm", "X"))),
                ErrorCode.ADMIN_SCOPE_DENIED);
        long line = as(MD, () -> masters.createBrand(MD, body("brandCd", "MWX", "brandTypeCd", "LINE", "parentBrandId", 1, "brandNm", "엑스",
                "brandEnglishNm", "MW X", "brandSlugVal", "mw-x")));
        // 고시 기본값이 없으면 열 수 없음
        code(() -> as(MD, () -> { masters.resumeBrand(MD, line, body("expectUpdatedAt", null)); return 0; }), ErrorCode.MASTER_STATE_CONFLICT);
        as(MD, () -> { masters.updateBrand(MD, line, body("expectUpdatedAt", null, "qualityAssuranceStandardCn", "소비자분쟁해결기준",
                "afterServiceManagerNm", "고객센터", "afterServicePhoneNo", "1588-0000", "brandSlugVal", "mw-ex")); return 0; });
        Map<String, Object> b1 = row("PRD_BRAND", "BRAND_ID", line);
        assertThat(b1).containsEntry("NOTICE_DEFAULT_VER", 1).containsEntry("BRAND_SLUG_VAL", "mw-ex");
        assertThat(b1.get("NOTICE_DEFAULT_CHANGED_AT")).isNotNull();
        // 옛 수정 일시로 저장 409, 고시 하나를 바꾸면 개정 2와 데이터 변경 로그
        code(() -> as(MD, () -> { masters.updateBrand(MD, line, body("expectUpdatedAt", null, "brandNm", "엑스2")); return 0; }), ErrorCode.MASTER_CHANGED);
        as(MD, () -> { masters.updateBrand(MD, line, body("expectUpdatedAt", b1.get("UPDATED_AT").toString(), "afterServicePhoneNo", "1588-1111")); return 0; });
        assertThat(row("PRD_BRAND", "BRAND_ID", line)).containsEntry("NOTICE_DEFAULT_VER", 2);
        assertThat(changeLogs("PRD_BRAND", line)).anySatisfy(s -> assertThat(s).contains("AFTER_SERVICE_PHONE_NO"));
        as(MD, () -> { masters.resumeBrand(MD, line, expect("PRD_BRAND", "BRAND_ID", line)); return 0; });
        assertThat(row("PRD_BRAND", "BRAND_ID", line)).containsEntry("USE_YN", "Y").containsEntry("BRAND_STOP_REASON_CD", null);
        assertThat(changeLogs("PRD_BRAND", line)).anySatisfy(s -> assertThat(s).contains("USE_YN"));
        // 사용 중인 라인이 있으면 상위 중지 불가
        code(() -> as(ROOT, () -> { masters.stopBrand(ROOT, 1, merge(expect("PRD_BRAND", "BRAND_ID", 1), body("stopReasonCd", "TEMPORARY_HOLD"))); return 0; }),
                ErrorCode.MASTER_STATE_CONFLICT);
        // MW는 공개된 상품이 있어 경로 키를 바꿀 수 없음
        jdbc.update("UPDATE PRD_BRAND SET BRAND_SLUG_VAL = 'monowave' WHERE BRAND_ID = 1 AND BRAND_SLUG_VAL IS NULL");
        code(() -> as(MD, () -> { masters.updateBrand(MD, 1, merge(expect("PRD_BRAND", "BRAND_ID", 1), body("brandSlugVal", "mono-wave"))); return 0; }),
                ErrorCode.MASTER_STATE_CONFLICT);
    }

    @Test
    @DisplayName("브랜드 고시 기본값을 바꾸면 공개된 그 브랜드 상품마다 고시 표시 버전을 같은 트랜잭션에서 새로 (사유 SOURCE_VALUE_CHANGED, PC-199 A·PC-230 A)")
    void brandNoticeRefreshesDisplayVersion() {
        // 표시 버전 행을 손으로 되돌리기 어려워(진행 중 버전 UK·종료 CHECK) 본문을 한 트랜잭션에서 돌리고 되돌린다. 서비스 트랜잭션은 이 트랜잭션에 합류한다
        new org.springframework.transaction.support.TransactionTemplate(tm).executeWithoutResult(tx -> {
            long maxDh = max("STYLE_DISPLAY_CONTENT_HIST_ID", "PRD_STYLE_DISPLAY_CONTENT_HIST");
            int published = jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE WHERE BRAND_ID = 1 AND FIRST_DISPLAYED_AT IS NOT NULL", Integer.class);
            assertThat(published).isPositive();
            as(MD, () -> { masters.updateBrand(MD, 1, merge(expect("PRD_BRAND", "BRAND_ID", 1), body("afterServicePhoneNo", "1588-7777"))); return 0; });
            List<Map<String, Object>> added = jdbc.queryForList("SELECT h.DISPLAY_CHANGE_REASON_CD, s.BRAND_ID FROM PRD_STYLE_DISPLAY_CONTENT_HIST h JOIN PRD_STYLE s ON s.STYLE_ID = h.STYLE_ID"
                    + " WHERE h.STYLE_DISPLAY_CONTENT_HIST_ID > ?", maxDh);
            assertThat(added).isNotEmpty().allSatisfy(r -> assertThat(r).containsEntry("DISPLAY_CHANGE_REASON_CD", "SOURCE_VALUE_CHANGED").containsEntry("BRAND_ID", 1L));
            long after = max("STYLE_DISPLAY_CONTENT_HIST_ID", "PRD_STYLE_DISPLAY_CONTENT_HIST");
            as(MD, () -> { masters.updateBrand(MD, 1, merge(expect("PRD_BRAND", "BRAND_ID", 1), body("brandTaglineCn", "고시와 무관"))); return 0; });
            assertThat(max("STYLE_DISPLAY_CONTENT_HIST_ID", "PRD_STYLE_DISPLAY_CONTENT_HIST")).isEqualTo(after);   // 고시가 아닌 칸만 바꾸면 새 버전 없음
            tx.setRollbackOnly();
        });
    }

    // ---------------------------------------------------------------- 시즌

    @Test
    @DisplayName("시즌: 기획 중 계획 수정은 확정을 비우고 운영 중 수정은 다시 확정, 앞으로만 전이·상태 이력, 조기 마감은 상세 필수, 마감 뒤 계획 수정·사용 여부 409, 기획 취소")
    void seasonFlow() {
        long s = as(MD, () -> masters.createSeason(MD, body("seasonYearVal", 2028, "seasonTypeCd", "SS", "seasonNm", "2028 봄여름",
                "seasonStartDt", "2028-02-01", "seasonEndDt", "2028-07-31")));
        assertThat(row("PRD_SEASON", "SEASON_ID", s)).containsEntry("SEASON_CD", "28SS").containsEntry("SEASON_STATUS_CD", "PLANNING");
        code(() -> as(MD, () -> masters.transitSeason(MD, s, merge(expect("PRD_SEASON", "SEASON_ID", s), body("toStatusCd", "OPERATING")))),
                ErrorCode.MASTER_STATE_CONFLICT);   // 계획 확정 전
        as(MD, () -> { masters.confirmSeasonPlan(MD, s, expect("PRD_SEASON", "SEASON_ID", s)); return 0; });
        as(MD, () -> { masters.updateSeason(MD, s, merge(expect("PRD_SEASON", "SEASON_ID", s), body("seasonOffStartDt", "2028-06-20"))); return 0; });
        assertThat(row("PRD_SEASON", "SEASON_ID", s).get("SEASON_PLAN_CONFIRMED_AT")).isNull();   // 기획 중 수정은 확정을 비움
        as(MD, () -> { masters.confirmSeasonPlan(MD, s, expect("PRD_SEASON", "SEASON_ID", s)); return 0; });
        as(MD, () -> masters.transitSeason(MD, s, merge(expect("PRD_SEASON", "SEASON_ID", s), body("toStatusCd", "OPERATING"))));
        as(ROOT, () -> { masters.updateSeason(ROOT, s, merge(expect("PRD_SEASON", "SEASON_ID", s), body("seasonOffStartDt", "2028-06-13"))); return 0; });
        assertThat(row("PRD_SEASON", "SEASON_ID", s)).containsEntry("SEASON_PLAN_CONFIRMED_BY_ADMIN_USER_ID", ROOT);   // 운영 중 수정 = 다시 확정
        assertThat(changeLogs("PRD_SEASON", s)).anySatisfy(x -> assertThat(x).contains("SEASON_OFF_START_DT"));
        as(MD, () -> { masters.updateSeason(MD, s, merge(expect("PRD_SEASON", "SEASON_ID", s), body("useYn", "N"))); return 0; });
        code(() -> as(MD, () -> masters.transitSeason(MD, s, merge(expect("PRD_SEASON", "SEASON_ID", s), body("toStatusCd", "CLOSED", "endReasonCd", "PLANNED_CLOSE")))),
                ErrorCode.MASTER_STATE_CONFLICT);   // 마감 검토 중을 건너뜀
        as(MD, () -> masters.transitSeason(MD, s, merge(expect("PRD_SEASON", "SEASON_ID", s), body("toStatusCd", "CLOSING"))));
        code(() -> as(MD, () -> masters.transitSeason(MD, s, merge(expect("PRD_SEASON", "SEASON_ID", s), body("toStatusCd", "CLOSED", "endReasonCd", "EARLY_CLOSE")))),
                ErrorCode.INVALID_REQUEST);
        as(MD, () -> masters.transitSeason(MD, s, merge(expect("PRD_SEASON", "SEASON_ID", s),
                body("toStatusCd", "CLOSED", "endReasonCd", "EARLY_CLOSE", "endReasonCn", "판매 부진"))));
        assertThat(row("PRD_SEASON", "SEASON_ID", s)).containsEntry("USE_YN", "N").containsEntry("SEASON_END_REASON_CD", "EARLY_CLOSE");
        assertThat(jdbc.queryForList("SELECT CONCAT(BEFORE_STATUS_CD, '>', AFTER_STATUS_CD) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRD_SEASON' AND TARGET_ROW_ID = ?"
                + " ORDER BY STATUS_HIST_ID", String.class, s)).containsExactly("PLANNING>OPERATING", "OPERATING>CLOSING", "CLOSING>CLOSED");
        code(() -> as(MD, () -> { masters.updateSeason(MD, s, merge(expect("PRD_SEASON", "SEASON_ID", s), body("releasePlanCn", "늦은 메모"))); return 0; }),
                ErrorCode.MASTER_STATE_CONFLICT);
        code(() -> as(MD, () -> { masters.updateSeason(MD, s, merge(expect("PRD_SEASON", "SEASON_ID", s), body("useYn", "Y"))); return 0; }),
                ErrorCode.MASTER_STATE_CONFLICT);
        // 같은 약어는 다시 만들 수 없음(UK), 스타일이 없는 기획 중 시즌은 기획 취소
        long c = as(MD, () -> masters.createSeason(MD, body("seasonYearVal", 2028, "seasonTypeCd", "FW", "seasonNm", "2028 가을겨울",
                "seasonStartDt", "2028-08-01", "seasonEndDt", "2029-01-31")));
        as(MD, () -> masters.transitSeason(MD, c, merge(expect("PRD_SEASON", "SEASON_ID", c), body("toStatusCd", "CANCELED", "endReasonCd", "PLAN_CANCELED"))));
        assertThat(row("PRD_SEASON", "SEASON_ID", c)).containsEntry("SEASON_STATUS_CD", "CANCELED").containsEntry("USE_YN", "N");
    }

    // ---------------------------------------------------------------- 관리 분류

    @Test
    @DisplayName("관리 분류: 사용 중인 하위가 있으면 중지 409, 소분류 중지·재개, 상위가 중지면 재개 409, 소분류 전용 칸은 대·중분류 400, 검토 완료")
    void categoryFlow() {
        Map<String, Object> leaf = jdbc.queryForMap("SELECT CATEGORY_ID, PARENT_CATEGORY_PATH_KEY_VAL FROM PRD_CATEGORY WHERE CATEGORY_LEVEL_VAL = 3 AND USE_YN = 'Y'"
                + " ORDER BY CATEGORY_ID LIMIT 1");
        long leafId = ((Number) leaf.get("CATEGORY_ID")).longValue();
        long parentId = jdbc.queryForObject("SELECT CATEGORY_ID FROM PRD_CATEGORY WHERE CATEGORY_PATH_KEY_VAL = ?", Long.class, leaf.get("PARENT_CATEGORY_PATH_KEY_VAL"));
        code(() -> as(MD, () -> { masters.stopCategory(MD, parentId, merge(expect("PRD_CATEGORY", "CATEGORY_ID", parentId), body("stopReasonCd", "TEMPORARY_REVIEW"))); return 0; }),
                ErrorCode.MASTER_STATE_CONFLICT);
        code(() -> as(MD, () -> { masters.updateCategory(MD, parentId, merge(expect("PRD_CATEGORY", "CATEGORY_ID", parentId), body("defaultBoxSizeCd", "SMALL"))); return 0; }),
                ErrorCode.INVALID_REQUEST);
        as(MD, () -> { masters.stopCategory(MD, leafId, merge(expect("PRD_CATEGORY", "CATEGORY_ID", leafId), body("stopReasonCd", "TEMPORARY_REVIEW"))); return 0; });
        assertThat(row("PRD_CATEGORY", "CATEGORY_ID", leafId)).containsEntry("USE_YN", "N").containsEntry("CATEGORY_STOP_REASON_CD", "TEMPORARY_REVIEW");
        jdbc.update("UPDATE PRD_CATEGORY SET USE_YN = 'N', CATEGORY_STOP_REASON_CD = 'TEMPORARY_REVIEW' WHERE CATEGORY_ID = ?", parentId);
        code(() -> as(MD, () -> { masters.resumeCategory(MD, leafId, expect("PRD_CATEGORY", "CATEGORY_ID", leafId)); return 0; }), ErrorCode.MASTER_STATE_CONFLICT);
        jdbc.update("UPDATE PRD_CATEGORY SET USE_YN = 'Y', CATEGORY_STOP_REASON_CD = NULL WHERE CATEGORY_ID = ?", parentId);
        as(MD, () -> { masters.resumeCategory(MD, leafId, expect("PRD_CATEGORY", "CATEGORY_ID", leafId)); return 0; });
        assertThat(row("PRD_CATEGORY", "CATEGORY_ID", leafId)).containsEntry("USE_YN", "Y");
        as(MD, () -> { masters.updateCategory(MD, leafId, merge(expect("PRD_CATEGORY", "CATEGORY_ID", leafId),
                body("defaultBoxSizeCd", "MEDIUM", "sizeMeasurementPartJson", List.of("총장", "가슴단면")))); return 0; });
        as(MD, () -> { masters.reviewCategory(MD, leafId, merge(expect("PRD_CATEGORY", "CATEGORY_ID", leafId), body("nextReviewDueDt", "2027-06-30"))); return 0; });
        assertThat(row("PRD_CATEGORY", "CATEGORY_ID", leafId)).containsEntry("LAST_REVIEWED_BY_ADMIN_USER_ID", MD).containsEntry("DEFAULT_BOX_SIZE_CD", "MEDIUM");
        assertThat(masters.category(leafId).get("sizeMeasurementPartJson").toString()).contains("가슴단면");
    }

    // ---------------------------------------------------------------- 컬러

    @Test
    @DisplayName("컬러: 이름·별칭 겹침 400(대소문자·공백 무시), 자기 승인 409, 다른 관리자 승인, 첫 사용 전 코드 변경은 옛 코드 재사용 금지, 표준 개정, 중지·재개, 반려는 삭제")
    void colorFlow() {
        long wine = as(MD, () -> masters.createColor(MD, body("colorCd", "WI", "colorNm", "와인", "colorEnglishNm", "Wine", "colorFamilyCd", "RED",
                "colorSearchAliasJson", List.of("Wine Red"))));
        code(() -> as(MD, () -> masters.createColor(MD, body("colorCd", "WR", "colorNm", "와인 레드", "colorEnglishNm", "Wine Red", "colorFamilyCd", "RED",
                "colorSearchAliasJson", List.of(" wine red ")))), ErrorCode.COLOR_NAME_DUPLICATE);
        code(() -> as(MD, () -> masters.createColor(MD, body("colorCd", "BW", "colorNm", "블랙", "colorEnglishNm", "Black 2", "colorFamilyCd", "BLACK"))),
                ErrorCode.COLOR_NAME_DUPLICATE);   // 표준 이름
        code(() -> as(MD, () -> { masters.approveColor(MD, wine, expect("PRD_COLOR", "COLOR_ID", wine)); return 0; }), ErrorCode.MASTER_SELF_APPROVAL);
        as(MD, () -> { masters.updateColor(MD, wine, merge(expect("PRD_COLOR", "COLOR_ID", wine), body("colorCd", "WN"))); return 0; });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_RETIRED_KEY WHERE RETIRED_KEY_TYPE_CD = 'COLOR_CD' AND RETIRED_KEY_VAL = 'WI'", Integer.class)).isEqualTo(1);
        code(() -> as(MD, () -> masters.createColor(MD, body("colorCd", "WI", "colorNm", "와인2", "colorEnglishNm", "Wine 2", "colorFamilyCd", "RED"))),
                ErrorCode.MASTER_STATE_CONFLICT);
        as(ROOT, () -> { masters.approveColor(ROOT, wine, expect("PRD_COLOR", "COLOR_ID", wine)); return 0; });
        assertThat(row("PRD_COLOR", "COLOR_ID", wine)).containsEntry("USE_YN", "Y").containsEntry("COLOR_APPROVED_BY_ADMIN_USER_ID", ROOT)
                .containsEntry("COLOR_STOP_REASON_CD", null);
        as(MD, () -> { masters.updateColor(MD, wine, merge(expect("PRD_COLOR", "COLOR_ID", wine), body("colorHexVal", "#6D1F2B"))); return 0; });
        assertThat(row("PRD_COLOR", "COLOR_ID", wine)).containsEntry("COLOR_STANDARD_VER", 2);
        assertThat(changeLogs("PRD_COLOR", wine)).anySatisfy(x -> assertThat(x).contains("COLOR_HEX_VAL"));
        code(() -> as(MD, () -> { masters.stopColor(MD, wine, merge(expect("PRD_COLOR", "COLOR_ID", wine), body("stopReasonCd", "DUPLICATE_MERGED"))); return 0; }),
                ErrorCode.INVALID_REQUEST);
        as(MD, () -> { masters.stopColor(MD, wine, merge(expect("PRD_COLOR", "COLOR_ID", wine), body("stopReasonCd", "DUPLICATE_MERGED", "successorColorId", 3))); return 0; });
        assertThat(row("PRD_COLOR", "COLOR_ID", wine)).containsEntry("USE_YN", "N").containsEntry("SUCCESSOR_COLOR_ID", 3L);
        as(MD, () -> { masters.resumeColor(MD, wine, expect("PRD_COLOR", "COLOR_ID", wine)); return 0; });
        code(() -> as(MD, () -> { masters.resumeColor(MD, 8, expect("PRD_COLOR", "COLOR_ID", 8)); return 0; }), ErrorCode.MASTER_STATE_CONFLICT);   // 초안은 승인으로
        // 이미 쓴 컬러(BK)의 코드는 못 바꿈
        code(() -> as(MD, () -> { masters.updateColor(MD, 1, merge(expect("PRD_COLOR", "COLOR_ID", 1), body("colorCd", "BL"))); return 0; }), ErrorCode.MASTER_STATE_CONFLICT);
        // 반려: 초안 삭제, 코드는 재사용 금지
        as(ROOT, () -> masters.rejectColor(ROOT, 8, expect("PRD_COLOR", "COLOR_ID", 8)));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_COLOR WHERE COLOR_ID = 8", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT RETIREMENT_REASON_CD FROM SYS_RETIRED_KEY WHERE RETIRED_KEY_TYPE_CD = 'COLOR_CD' AND RETIRED_KEY_VAL = 'BY'",
                String.class)).isEqualTo("PRE_APPROVAL_DELETE");
    }

    @Test
    @DisplayName("관리자 10 고를 값·이름 (IM-641 A, IM-643 A): 마스터 컬럼 코드 그룹, 담당 관리자 후보, 브랜드 범위, 목록·상세의 관리자·등록자·후속 이름")
    void optionsAndNames() {
        ProductMasterService.Options o = masters.options(MD);
        assertThat(o.columns()).containsEntry("PRD_COLOR.COLOR_FAMILY_CD", "COLOR_FAMILY").containsEntry("PRD_SEASON.SEASON_STATUS_CD", "SEASON_STATUS");
        assertThat(o.codes().get("COLOR_FAMILY")).isNotEmpty();
        assertThat(o.admins()).anySatisfy(a -> assertThat(((Number) a.get("ADMIN_USER_ID")).longValue()).isEqualTo(MD));
        assertThat(o.scopeBrandIds()).isNotEmpty();
        long wine = as(MD, () -> masters.createColor(MD, body("colorCd", "WI", "colorNm", "와인", "colorEnglishNm", "Wine", "colorFamilyCd", "RED")));
        assertThat(masters.color(wine)).containsEntry("createdByAdminId", MD).containsKey("createdByAdminNm");
        assertThat(masters.colors(null, null, "WI")).anySatisfy(c -> assertThat(c).containsEntry("createdBy", String.valueOf(MD)).containsKey("createdByAdminNm"));
        assertThat(masters.brands(null)).anySatisfy(b -> assertThat(b).containsKey("responsibleAdminNm"));
        assertThat(masters.brands(null)).anySatisfy(b -> assertThat(b).containsEntry("parentBrandCd", "MW"));
    }

    // ---------------------------------------------------------------- 동시성 (IM-489 A)

    @Test
    @DisplayName("동시성 ① 같은 브랜드를 같은 화면 상태로 두 번 저장: 하나만 되고 하나는 409 MASTER_CHANGED")
    void concurrentUpdate() throws Exception {
        Map<String, Object> e = expect("PRD_BRAND", "BRAND_ID", 1);
        List<String> outs = race(() -> outcome(() -> as(MD, () -> { masters.updateBrand(MD, 1, merge(e, body("brandTaglineCn", "첫 저장"))); return 0; })),
                () -> outcome(() -> as(MD, () -> { masters.updateBrand(MD, 1, merge(e, body("brandTaglineCn", "둘째 저장"))); return 0; })));
        assertThat(outs).containsExactlyInAnyOrder("OK", "MASTER_CHANGED");
    }

    @Test
    @DisplayName("동시성 ② 라인 재개와 상위 브랜드 중지가 겹쳐도 '상위 중지 + 라인 사용'이 남지 않는다 (상위 FOR SHARE → 자기 행, 중지는 하위 잠금 읽기)")
    void concurrentResumeVersusStop() throws Exception {
        jdbc.update("UPDATE PRD_BRAND SET USE_YN = 'N', BRAND_STOP_REASON_CD = 'TEMPORARY_HOLD' WHERE BRAND_ID = 2");
        jdbc.update("UPDATE PRD_BRAND SET QUALITY_ASSURANCE_STANDARD_CN = '기준', AFTER_SERVICE_MANAGER_NM = '센터', AFTER_SERVICE_PHONE_NO = '1588-0000',"
                + " NOTICE_DEFAULT_CHANGED_AT = '2026-12-01 00:00:00' WHERE BRAND_ID = 4");
        Map<String, Object> e1 = expect("PRD_BRAND", "BRAND_ID", 1), e4 = expect("PRD_BRAND", "BRAND_ID", 4);
        List<String> outs = race(() -> outcome(() -> as(ROOT, () -> { masters.stopBrand(ROOT, 1, merge(e1, body("stopReasonCd", "TEMPORARY_HOLD"))); return 0; })),
                () -> outcome(() -> as(MD, () -> { masters.resumeBrand(MD, 4, e4); return 0; })));
        assertThat(outs).containsExactlyInAnyOrder("OK", "MASTER_STATE_CONFLICT");
        String parent = jdbc.queryForObject("SELECT USE_YN FROM PRD_BRAND WHERE BRAND_ID = 1", String.class);
        String child = jdbc.queryForObject("SELECT USE_YN FROM PRD_BRAND WHERE BRAND_ID = 4", String.class);
        assertThat(parent + child).isIn("YY", "NN");
    }

    // ---------------------------------------------------------------- 도우미

    private List<String> race(java.util.concurrent.Callable<String> a, java.util.concurrent.Callable<String> b) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        Future<String> fa = ex.submit(() -> { go.await(); return a.call(); });
        Future<String> fb = ex.submit(() -> { go.await(); return b.call(); });
        go.countDown();
        List<String> outs = List.of(fa.get(60, TimeUnit.SECONDS), fb.get(60, TimeUnit.SECONDS));
        ex.shutdown();
        return outs;
    }

    private Map<String, Object> row(String t, String pk, long id) {
        Map<String, Object> r = jdbc.queryForMap("SELECT * FROM " + t + " WHERE " + pk + " = ?", id);
        r.replaceAll((k, v) -> v instanceof java.sql.Date d ? d.toLocalDate() : v);
        return r;
    }

    private Map<String, Object> expect(String t, String pk, long id) {
        Object u = jdbc.queryForMap("SELECT UPDATED_AT FROM " + t + " WHERE " + pk + " = ?", id).get("UPDATED_AT");
        return body("expectUpdatedAt", u == null ? null : u.toString());
    }

    private List<String> changeLogs(String t, long id) {
        return jdbc.queryForList("SELECT CHANGED_COLUMN_JSON FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ? AND TARGET_TABLE_NM = ? AND TARGET_ROW_ID = ?",
                String.class, maxChange, t, id);
    }

    private long max(String col, String t) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + t, Long.class);
    }

    private static Map<String, Object> body(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static Map<String, Object> merge(Map<String, Object> a, Map<String, Object> b) {
        Map<String, Object> m = new LinkedHashMap<>(a);
        m.putAll(b);
        return m;
    }

    private static <T> T as(long admin, Supplier<T> work) {
        return ActorContext.callAs(Actor.admin(admin), work);
    }

    private static String outcome(Runnable r) {
        try {
            r.run();
            return "OK";
        } catch (BusinessException e) {
            return e.code().name();
        }
    }

    private static void code(Runnable r, ErrorCode expected) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(expected));
    }
}
