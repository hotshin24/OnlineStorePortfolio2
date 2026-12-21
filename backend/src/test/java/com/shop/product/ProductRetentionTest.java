package com.shop.product;

import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchRunRow;
import com.shop.product.media.MediaStorage;
import com.shop.product.service.ProductRetentionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 보관 정리: 상품 표시 내용 이력·삭제한 사진 PRD_RETENTION_PURGE (구현 IM-746 A~IM-748 B)와 상태 이력 SYS_RETENTION_PURGE (SY-73 A, SY-74 A) */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, ProductRetentionTest.Beans.class})
class ProductRetentionTest {

    static final LocalDateTime NOW = LocalDateTime.of(2028, 3, 1, 4, 35);   // 테스트 데이터의 보존 일시보다 한참 뒤
    static final List<String> TABLES = List.of("PRD_STYLE_DISPLAY_CONTENT_HIST", "PRD_STYLE_MEDIA", "PRD_SET_COMPONENT", "SYS_STATUS_HIST", "SYS_RETIRED_KEY", "SYS_BATCH_RUN", "SYS_BATCH_JOB");

    /** 지운 경로를 적고, 정한 경로에서 실패하는 저장소 */
    static class RecordingStorage implements MediaStorage {
        final List<String> deleted = new ArrayList<>();
        String failOn;
        @Override public Stored put(String path, byte[] bytes) { return new Stored(path, null); }
        @Override public void delete(String path) {
            if (path.equals(failOn)) throw new IllegalStateException("저장소 연결 끊김");
            deleted.add(path);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Beans {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(NOW.atZone(kst).toInstant(), kst);
        }

        @Bean
        @Primary
        RecordingStorage recordingStorage() {
            return new RecordingStorage();
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired RecordingStorage storage;
    @Autowired ProductRetentionService retention;

    @BeforeEach
    void copy() {
        for (String t : TABLES) {
            jdbc.execute("DROP TABLE IF EXISTS ZZ_" + t);
            jdbc.execute("CREATE TABLE ZZ_" + t + " AS SELECT * FROM " + t);
        }
        storage.deleted.clear();
        storage.failOn = null;
        // 테스트 데이터 행은 비켜 둔다: 이 테스트가 만드는 행만 기한이 지나게
        jdbc.update("UPDATE PRD_STYLE_DISPLAY_CONTENT_HIST SET RETAIN_UNTIL_AT = '2099-01-01' WHERE RETAIN_UNTIL_AT IS NOT NULL");
        jdbc.update("UPDATE PRD_STYLE_MEDIA SET FILE_RETAIN_UNTIL_AT = '2099-01-01' WHERE FILE_RETAIN_UNTIL_AT IS NOT NULL");
    }

    @AfterEach
    void restore() {
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) c -> {
            try (var s = c.createStatement()) {
                s.execute("SET FOREIGN_KEY_CHECKS = 0");
                try {
                    for (String t : TABLES) {
                        String cols;
                        try (var rs = s.executeQuery("SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION) FROM information_schema.COLUMNS"
                                + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = '" + t + "' AND EXTRA NOT IN ('VIRTUAL GENERATED', 'STORED GENERATED')")) {
                            rs.next();
                            cols = rs.getString(1);
                        }
                        s.execute("DELETE FROM " + t);
                        s.execute("INSERT INTO " + t + " (" + cols + ") SELECT " + cols + " FROM ZZ_" + t);
                        s.execute("DROP TABLE ZZ_" + t);
                    }
                } finally {
                    s.execute("SET FOREIGN_KEY_CHECKS = 1");
                }
            }
            return null;
        });
    }

    private String run(String status) {
        jdbc.update("DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'PRD_RETENTION_PURGE'");
        BatchRunRow r = retention.purge();
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", r.batchRunId);
        assertThat(row.get("BATCH_RUN_STATUS_CD")).as(String.valueOf(row.get("ERROR_SUMMARY_CN"))).isEqualTo(status);
        return String.valueOf(row.get("RESULT_SUMMARY_JSON"));
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    /** 있는 사진 행을 본떠 새 행을 만든다 */
    private long media(String url, String deletedAt, String retain, Long replaces, Long source) {
        jdbc.update("INSERT INTO PRD_STYLE_MEDIA (STYLE_ID, MEDIA_KIND_CD, MEDIA_TITLE_NM, MEDIA_TYPE_CD, MEDIA_URL,"
                + " REPLACED_STYLE_MEDIA_ID, SOURCE_STYLE_MEDIA_ID, DERIVATIVE_TYPE_CD, FILE_RETAIN_UNTIL_AT, CREATED_BY_TYPE_CD, CREATED_BY, DELETED_BY_TYPE_CD, DELETED_BY, DELETED_AT)"
                + " SELECT STYLE_ID, MEDIA_KIND_CD, 'test', 'DETAIL', ?, ?, ?, ?, ?, 'SYSTEM', 'test', ?, ?, ?"
                + " FROM PRD_STYLE_MEDIA WHERE MEDIA_KIND_CD = 'IMAGE' ORDER BY STYLE_MEDIA_ID LIMIT 1",
                url, replaces, source, source == null ? null : "CROP", retain, deletedAt == null ? null : "ADMIN", deletedAt == null ? null : "7", deletedAt);
        return jdbc.queryForObject("SELECT MAX(STYLE_MEDIA_ID) FROM PRD_STYLE_MEDIA", Long.class);
    }

    private boolean exists(long mediaId) {
        return count("SELECT COUNT(*) FROM PRD_STYLE_MEDIA WHERE STYLE_MEDIA_ID = ?", mediaId) == 1;
    }

    static final String DEL = "2027-08-01 00:00:00", PAST = "2028-03-01 04:34:59", EDGE = "2028-03-01 04:35:00";

    @Test
    @DisplayName("사진: 기한 지난 삭제 행만 파일과 함께, 교체본의 교체 대상·세트 미리보기는 비움, 편집본이 가리키는 원본은 남김, 함께 쓰는 파일은 둠 (IM-747 A, IM-748 B)")
    void media() {
        long v1 = media("t/v1.webp", DEL, PAST, null, null);
        long v2 = media("t/v2.webp", DEL, PAST, v1, null);
        long v3 = media("t/v3.webp", null, null, v2, null);                 // 지금 쓰는 사진
        long origin = media("t/origin.webp", DEL, PAST, null, null);
        long crop = media("t/crop.webp", null, null, null, origin);          // 살아 있는 편집본
        long origin2 = media("t/origin2.webp", DEL, PAST, null, null);
        long crop2 = media("t/crop2.webp", DEL, PAST, null, origin2);        // 둘 다 기한이 지나면 편집본부터
        long edge = media("t/edge.webp", DEL, EDGE, null, null);
        long stopped = media("t/live.webp", null, PAST, null, null);         // 삭제 표시가 없으면 보존 일시가 지나도 남김
        long shared = media("t/v3.webp", DEL, PAST, null, null);             // v3과 같은 파일
        jdbc.update("UPDATE PRD_SET_COMPONENT SET COMPONENT_PREVIEW_STYLE_MEDIA_ID = ? ORDER BY SET_SKU_ID, COMPONENT_SKU_ID LIMIT 1", v1);

        String s = run("SUCCEEDED");
        assertThat(List.of(v1, v2, origin2, crop2, shared)).noneMatch(this::exists);
        assertThat(List.of(v3, origin, crop, edge, stopped)).allMatch(this::exists);
        assertThat(storage.deleted).containsExactlyInAnyOrder("t/v1.webp", "t/v2.webp", "t/origin2.webp", "t/crop2.webp");
        assertThat(count("SELECT COUNT(*) FROM PRD_STYLE_MEDIA WHERE STYLE_MEDIA_ID = ? AND REPLACED_STYLE_MEDIA_ID IS NULL AND UPDATED_BY = 'PRD_RETENTION_PURGE'", v3)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM PRD_SET_COMPONENT WHERE COMPONENT_PREVIEW_STYLE_MEDIA_ID = ?", v1)).isZero();
        assertThat(s).contains("\"media\": 5").contains("\"kept_media\": 1");
    }

    @Test
    @DisplayName("사진: 파일 삭제가 실패한 행만 남기고 나머지는 지움, 다음 실행이 이어서 지움 (IM-747 A)")
    void mediaStorageFailure() {
        long a = media("t/a.webp", DEL, PAST, null, null), b = media("t/b.webp", DEL, PAST, null, null), c = media("t/c.webp", DEL, PAST, b, null);
        storage.failOn = "t/b.webp";
        run("PARTIALLY_FAILED");
        assertThat(exists(a) || exists(c)).isFalse();
        assertThat(exists(b)).isTrue();
        storage.failOn = null;
        run("SUCCEEDED");
        assertThat(exists(b)).isFalse();
    }

    @Test
    @DisplayName("표시 내용 이력: 보존 일시가 지난 행과 그 행 대상 상태 이력을 지움, 보존을 늘린 앞 버전이 가리키는 다음 버전과 지금 표시 중인 행은 남김 (PC-204 A, SY-75 A)")
    void displayHists() {
        List<Long> chain = jdbc.queryForList("SELECT a.STYLE_DISPLAY_CONTENT_HIST_ID FROM PRD_STYLE_DISPLAY_CONTENT_HIST a WHERE a.REPLACED_BY_STYLE_DISPLAY_CONTENT_HIST_ID IS NOT NULL ORDER BY 1", Long.class);
        assertThat(chain).isNotEmpty();
        long v1 = chain.getFirst();
        long v2 = jdbc.queryForObject("SELECT REPLACED_BY_STYLE_DISPLAY_CONTENT_HIST_ID FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_DISPLAY_CONTENT_HIST_ID = ?", Long.class, v1);
        int open = count("SELECT COUNT(*) FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE DISPLAY_END_AT IS NULL");
        jdbc.update("UPDATE PRD_STYLE_DISPLAY_CONTENT_HIST SET DISPLAY_END_AT = DISPLAY_START_AT + INTERVAL 1 DAY, DISPLAY_END_REASON_CD = COALESCE(DISPLAY_END_REASON_CD, 'UNPUBLISHED'),"
                + " RETAIN_UNTIL_AT = ? WHERE STYLE_DISPLAY_CONTENT_HIST_ID = ?", PAST, v2);
        jdbc.update("INSERT INTO SYS_STATUS_HIST (TARGET_TABLE_NM, TARGET_ROW_ID, STATUS_COLUMN_NM, AFTER_STATUS_CD, CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES ('PRD_STYLE_DISPLAY_CONTENT_HIST', ?, 'X', 'Y', NOW(6), 'SYSTEM', 'test')", v2);
        assertThat(run("SUCCEEDED")).contains("\"kept_display_hists\": 1");   // v1의 보존은 아직 남았다
        assertThat(count("SELECT COUNT(*) FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_DISPLAY_CONTENT_HIST_ID = ?", v2)).isEqualTo(1);

        jdbc.update("UPDATE PRD_STYLE_DISPLAY_CONTENT_HIST SET RETAIN_UNTIL_AT = ? WHERE STYLE_DISPLAY_CONTENT_HIST_ID = ?", PAST, v1);
        assertThat(run("SUCCEEDED")).contains("\"display_hists\": 2").doesNotContain("kept");
        assertThat(count("SELECT COUNT(*) FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_DISPLAY_CONTENT_HIST_ID IN (?, ?)", v1, v2)).isZero();
        assertThat(count("SELECT COUNT(*) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRD_STYLE_DISPLAY_CONTENT_HIST'")).isZero();
        assertThat(count("SELECT COUNT(*) FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE DISPLAY_END_AT IS NULL")).isBetween(open - 1, open);
    }

    @Test
    @DisplayName("상태 이력: 탈퇴 확정 3년·승인 전 스타일 삭제 1년이 된 날은 남기고 다음 날 지움, 다른 회원·스타일 이력은 그대로 (SY-73 A, SY-74 A)")
    void statusHists() {
        long w = jdbc.queryForObject("SELECT MIN(MEMBER_ID) FROM MBR_MEMBER WHERE MEMBER_STATUS_CD = 'WITHDRAWN'", Long.class);
        Map<String, Object> saved = jdbc.queryForMap("SELECT WITHDRAWAL_REQUESTED_AT, WITHDRAWAL_SCHEDULED_AT, WITHDRAWN_AT FROM MBR_MEMBER WHERE MEMBER_ID = ?", w);
        String withdraw = "UPDATE MBR_MEMBER SET WITHDRAWAL_REQUESTED_AT = CURDATE() - INTERVAL 4 YEAR, WITHDRAWAL_SCHEDULED_AT = CURDATE() - INTERVAL 4 YEAR + INTERVAL 7 DAY, WITHDRAWN_AT = ";
        String sql = "INSERT INTO SYS_STATUS_HIST (TARGET_TABLE_NM, TARGET_ROW_ID, STATUS_COLUMN_NM, AFTER_STATUS_CD, CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, 'X', 'Y', NOW(6), 'SYSTEM', 'test')";
        jdbc.update(sql, "MBR_MEMBER", w);
        jdbc.update(sql, "MBR_MEMBER", 1);
        for (long id : new long[]{990001, 990002}) {
            jdbc.update(sql, "PRD_STYLE", id);
            jdbc.update("INSERT INTO SYS_RETIRED_KEY (RETIRED_KEY_TYPE_CD, RETIRED_KEY_VAL, SOURCE_TABLE_NM, SOURCE_ROW_ID, RETIREMENT_REASON_CD, SOURCE_CREATED_AT, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                    + " VALUES ('STYLE_NO', ?, 'PRD_STYLE', ?, 'PRE_APPROVAL_DELETE', NOW(6), 'SYSTEM', 'test', CURDATE() - INTERVAL 1 YEAR - INTERVAL ? SECOND)", "ZZ" + id, id, id == 990001 ? 1 : 0);
        }
        int others = count("SELECT COUNT(*) FROM SYS_STATUS_HIST") - 2;
        try {
            jdbc.update(withdraw + "CURDATE() - INTERVAL 3 YEAR WHERE MEMBER_ID = ?", w);
            jdbc.execute("CALL SYS_RETENTION_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
            assertThat(summary()).contains("\"memberStatusHists\": 0").contains("\"deletedStyleStatusHists\": 1");
            jdbc.update("DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'SYS_RETENTION_PURGE'");
            jdbc.update(withdraw + "CURDATE() - INTERVAL 3 YEAR - INTERVAL 1 SECOND WHERE MEMBER_ID = ?", w);
            jdbc.execute("CALL SYS_RETENTION_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
            assertThat(summary()).contains("\"memberStatusHists\": 1").contains("\"deletedStyleStatusHists\": 0");
            assertThat(count("SELECT COUNT(*) FROM SYS_STATUS_HIST")).isEqualTo(others);
            assertThat(count("SELECT COUNT(*) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRD_STYLE' AND TARGET_ROW_ID = 990002")).isEqualTo(1);
        } finally {
            jdbc.update("UPDATE MBR_MEMBER SET WITHDRAWAL_REQUESTED_AT = ?, WITHDRAWAL_SCHEDULED_AT = ?, WITHDRAWN_AT = ? WHERE MEMBER_ID = ?",
                    saved.get("WITHDRAWAL_REQUESTED_AT"), saved.get("WITHDRAWAL_SCHEDULED_AT"), saved.get("WITHDRAWN_AT"), w);
        }
    }

    private String summary() {
        Map<String, Object> r = jdbc.queryForMap("SELECT r.* FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'SYS_RETENTION_PURGE' ORDER BY r.BATCH_RUN_ID DESC LIMIT 1");
        assertThat(r.get("BATCH_RUN_STATUS_CD")).as(String.valueOf(r.get("ERROR_SUMMARY_CN"))).isEqualTo("SUCCEEDED");
        return String.valueOf(r.get("RESULT_SUMMARY_JSON"));
    }
}
