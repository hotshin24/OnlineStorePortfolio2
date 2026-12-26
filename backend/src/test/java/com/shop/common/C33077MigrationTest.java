package com.shop.common;

import com.shop.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 시험 전용 표에서 실제 배포 SQL을 실행하고 마지막에 지운다. 기존 업무 행은 바꾸지 않는다. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class C33077MigrationTest {
    @Autowired JdbcTemplate jdbc;

    private String sql(String file) throws Exception {
        return new ClassPathResource("db/migration/" + file).getContentAsString(StandardCharsets.UTF_8);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 3})
    void cashReceiptUpgradePreservesRows(int count) throws Exception {
        jdbc.execute("CREATE TABLE C33077_CASH (CASH_RECEIPT_ID BIGINT PRIMARY KEY, ORIGINAL_CASH_RECEIPT_ID BIGINT NULL, TOTAL_AMT BIGINT NOT NULL, CASH_RECEIPT_PROCESS_STATUS_CD VARCHAR(20), CONSTRAINT CK_C33077_CASH_CASH_RECEIPT_PROCESS_STATUS_CD CHECK (CASH_RECEIPT_PROCESS_STATUS_CD IN ('REQUESTED','COMPLETED','FAILED')))");
        try {
            for (int i = 1; i <= count; i++) jdbc.update("INSERT INTO C33077_CASH VALUES (?, NULL, ?, 'COMPLETED')", i, i * 100);
            String migration = sql("V70__pay_issue.sql");
            int start = migration.indexOf("ALTER TABLE PAY_CASH_RECEIPT");
            int end = migration.indexOf("ALTER TABLE PAY_PAYMENT_REFUND_DETAIL", start);
            for (String statement : migration.substring(start, end).split(";")) {
                if (!statement.isBlank()) jdbc.execute(statement.replace("PAY_CASH_RECEIPT", "C33077_CASH"));
            }
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM C33077_CASH", Integer.class)).isEqualTo(count);
            assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(TOTAL_AMT), 0) FROM C33077_CASH", Long.class)).isEqualTo(100L * count * (count + 1) / 2);
            assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT ISSUE_REQUEST_NO) FROM C33077_CASH WHERE ISSUE_REQUEST_NO = CONCAT('CR-LEGACY-', CASH_RECEIPT_ID)", Integer.class)).isEqualTo(count);
            jdbc.execute("INSERT INTO C33077_CASH (CASH_RECEIPT_ID, TOTAL_AMT, CASH_RECEIPT_PROCESS_STATUS_CD, ISSUE_REQUEST_NO) VALUES (90, 1, 'COMPLETED', 'CR-PROBE')");
            assertThatThrownBy(() -> jdbc.execute("INSERT INTO C33077_CASH (CASH_RECEIPT_ID, TOTAL_AMT, CASH_RECEIPT_PROCESS_STATUS_CD, ISSUE_REQUEST_NO) VALUES (91, 1, 'COMPLETED', 'CR-PROBE')"));
            assertThatThrownBy(() -> jdbc.update("INSERT INTO C33077_CASH (CASH_RECEIPT_ID, TOTAL_AMT, CASH_RECEIPT_PROCESS_STATUS_CD, ISSUE_REQUEST_NO) VALUES (99, 1, 'COMPLETED', 'BAD')"));
            assertThatThrownBy(() -> jdbc.update("INSERT INTO C33077_CASH (CASH_RECEIPT_ID, TOTAL_AMT, CASH_RECEIPT_PROCESS_STATUS_CD) VALUES (100, 1, 'COMPLETED')"));
        } finally {
            jdbc.execute("DROP TABLE C33077_CASH");
        }
    }

    @Test
    void freebieDifferenceCanBeRecordedAndClosed() throws Exception {
        jdbc.execute("CREATE TABLE C33077_EXCEPTION (STOCK_ID BIGINT, FREEBIE_STOCK_ID BIGINT, SUPPLY_STOCK_ID BIGINT, STOCK_COMMITMENT_ID BIGINT, INBOUND_PLAN_ID BIGINT, STOCK_EXCEPTION_TYPE_CD VARCHAR(60), STOCK_EXCEPTION_STATUS_CD VARCHAR(20), FIRST_RECONCILIATION_RUN_ID BIGINT, LAST_RECONCILIATION_RUN_ID BIGINT, RECONCILIATION_BUCKET_CD VARCHAR(40), RECONCILIATION_DT DATE, FIRST_BOOK_QTY BIGINT, FIRST_COMPARED_QTY BIGINT, LAST_BOOK_QTY BIGINT, LAST_COMPARED_QTY BIGINT)");
        try {
            String original = sql("V8__inv.sql");
            for (String name : new String[]{"TARGET", "RECON_COLUMNS", "STATUS_TYPE"}) {
                String prefix = "CONSTRAINT CK_INV_STOCK_EXCEPTION_" + name + " CHECK";
                String constraint = original.lines().map(String::strip).filter(l -> l.startsWith(prefix)).findFirst().orElseThrow();
                constraint = constraint.substring(0, constraint.length() - 1).replace("INV_STOCK_EXCEPTION", "C33077_EXCEPTION");
                jdbc.execute("ALTER TABLE C33077_EXCEPTION ADD " + constraint);
            }
            for (String statement : sql("V345__inv_freebie_recon_constraints.sql").split(";")) {
                if (!statement.isBlank()) jdbc.execute(statement.replace("INV_STOCK_EXCEPTION", "C33077_EXCEPTION"));
            }
            jdbc.execute("INSERT INTO C33077_EXCEPTION (FREEBIE_STOCK_ID, STOCK_EXCEPTION_TYPE_CD, STOCK_EXCEPTION_STATUS_CD, FIRST_RECONCILIATION_RUN_ID, LAST_RECONCILIATION_RUN_ID, RECONCILIATION_BUCKET_CD, RECONCILIATION_DT, FIRST_BOOK_QTY, FIRST_COMPARED_QTY, LAST_BOOK_QTY, LAST_COMPARED_QTY) VALUES (1, 'INTERNAL_RECONCILIATION_FREEBIE', 'CHECKING', 1, 1, 'RESERVED', '2026-12-26', 2, 1, 2, 1)");
            assertThat(jdbc.update("UPDATE C33077_EXCEPTION SET STOCK_EXCEPTION_STATUS_CD = 'NO_ADJUSTMENT'")).isEqualTo(1);
            assertThatThrownBy(() -> jdbc.execute("UPDATE C33077_EXCEPTION SET FREEBIE_STOCK_ID = NULL, STOCK_ID = 1"));
            assertThatThrownBy(() -> jdbc.execute("UPDATE C33077_EXCEPTION SET FIRST_RECONCILIATION_RUN_ID = NULL"));
        } finally {
            jdbc.execute("DROP TABLE C33077_EXCEPTION");
        }
    }

    @Test
    void stockSliceUsesActualRowsAcrossLargeIdGaps() throws Exception {
        jdbc.execute("CREATE TABLE C33077_STOCK (STOCK_ID BIGINT PRIMARY KEY)");
        try {
            jdbc.execute("INSERT INTO C33077_STOCK VALUES (1), (2), (1000000001)");
            String xml = new ClassPathResource("mapper/batch/SumCheckMapper.xml").getContentAsString(StandardCharsets.UTF_8);
            String query = xml.substring(xml.indexOf("<select id=\"stockSliceLast\""));
            query = query.substring(query.indexOf('>') + 1, query.indexOf("</select>"))
                    .replace("&gt;", ">").replace("&lt;", "<").replace("INV_STOCK", "C33077_STOCK")
                    .replace("#{max}", "1000000001").replace("#{limit}", "2");
            assertThat(jdbc.queryForObject(query.replace("#{from}", "1"), Long.class)).isEqualTo(2L);
            assertThat(jdbc.queryForObject(query.replace("#{from}", "3"), Long.class)).isEqualTo(1_000_000_001L);
            assertThat(jdbc.queryForObject(query.replace("#{from}", "1000000002"), Long.class)).isNull();
        } finally {
            jdbc.execute("DROP TABLE C33077_STOCK");
        }
    }

    // 근거: inv_content.py 2-3 C — 모든 현재고의 예약·할당을 상태별 남은 확보 합계(없으면 0)와 견준다.
    @Test
    void commitmentAggregationKeepsStocksWithoutCommitmentsAndBothBuckets() throws Exception {
        jdbc.execute("CREATE TABLE C34046_STOCK (STOCK_ID BIGINT PRIMARY KEY, RESERVED_QTY BIGINT, ALLOCATED_QTY BIGINT)");
        try {
            jdbc.execute("CREATE TABLE C34046_COMMITMENT (STOCK_ID BIGINT, STOCK_COMMITMENT_STATUS_CD VARCHAR(40), REMAINING_COMMITTED_QTY BIGINT)");
            try {
                jdbc.execute("INSERT INTO C34046_STOCK VALUES (1, 5, 7), (2, 1, 2), (1000000001, 0, 0)");
                jdbc.execute("INSERT INTO C34046_COMMITMENT VALUES (1, 'RESERVED', 2), (1, 'RESERVED', 3), (1, 'ALLOCATED', 7), (1, 'CLOSED', 90), (2, 'INBOUND_PENDING', 40)");
                String xml = new ClassPathResource("mapper/inventory/ReconMapper.xml").getContentAsString(StandardCharsets.UTF_8);
                String query = xml.substring(xml.indexOf("<select id=\"commitmentDiffs\""));
                query = query.substring(query.indexOf('>') + 1, query.indexOf("</select>"))
                        .replace("INV_STOCK_COMMITMENT", "C34046_COMMITMENT").replace("INV_STOCK", "C34046_STOCK");
                assertThat(jdbc.query(query, (rs, row) -> rs.getLong("stockId") + ":" + rs.getString("bucketCd")
                        + ":" + rs.getLong("firstBookQty") + ":" + rs.getLong("firstComparedQty")))
                        .containsExactly("1:RESERVED:5:5", "1:ALLOCATED:7:7", "2:RESERVED:1:0", "2:ALLOCATED:2:0",
                                "1000000001:RESERVED:0:0", "1000000001:ALLOCATED:0:0");
            } finally {
                jdbc.execute("DROP TABLE C34046_COMMITMENT");
            }
        } finally {
            jdbc.execute("DROP TABLE C34046_STOCK");
        }
    }

    @Test
    void databaseLocksAreIndependentAndNamesFitMysqlLimit() throws Exception {
        var matcher = Pattern.compile("GET_LOCK\\((CONCAT\\(.*?\\)), 0\\)").matcher(sql("V346__batch_database_named_lock.sql"));
        assertThat(matcher.find()).isTrue();
        String expression = matcher.group(1).replace("p_job_cd", "'SYS_STAT_DAILY_AGGREGATE'");
        String a = jdbc.queryForObject("SELECT " + expression.replace("DATABASE()", "'C33077_A'"), String.class);
        String b = jdbc.queryForObject("SELECT " + expression.replace("DATABASE()", "'C33077_B'"), String.class);
        assertThat(a).hasSizeLessThanOrEqualTo(64).isNotEqualTo(b);
        try {
            assertThat(jdbc.queryForObject("SELECT GET_LOCK(?, 0)", Integer.class, a)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT IS_FREE_LOCK(?)", Integer.class, b)).isEqualTo(1);
        } finally {
            jdbc.queryForObject("SELECT RELEASE_LOCK(?)", Integer.class, a);
        }
    }
}
