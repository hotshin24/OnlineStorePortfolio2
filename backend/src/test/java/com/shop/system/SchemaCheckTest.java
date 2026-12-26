package com.shop.system;

import com.shop.TestcontainersConfiguration;
import com.shop.system.schema.SchemaCheckService;
import com.shop.system.schema.SchemaComparison;
import com.shop.system.schema.SchemaComparison.Finding;
import com.shop.system.schema.SchemaStructure;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실제 DB의 구조 견주기 (검토-3 A). 다른 시험과 함께 쓰는 DB를 건드리지 않게 같은 MySQL 안에 따로 만든 DB에서 구조를 바꿔 본다.
 * 기준 파일은 이 시험이 찍는 "SCHEMA" 줄로 만든다: tools/audit/baseline.py <시험 결과 XML> <커밋>
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SchemaCheckTest {

    @Autowired MySQLContainer mysql;
    @Autowired SchemaCheckService service;
    private JdbcTemplate root;
    private Map<String, String> clean;

    @BeforeAll
    void separateDatabase() {
        db("root", mysql.getPassword(), "").execute("CREATE DATABASE schema_check CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
        root = db("root", mysql.getPassword(), "schema_check");
        Flyway.configure().dataSource(root.getDataSource()).locations("classpath:db/migration").load().migrate();
        clean = SchemaStructure.read(root);
        clean.forEach((k, v) -> System.out.println("SCHEMA\t" + k + "\t" + v));
    }

    @Test
    @DisplayName("같은 구조면 다른 것이 없고, 손으로 바꾼 칸·CHECK·인덱스·FK·프로시저·이벤트를 모두 찾는다")
    void findsManualChanges() {
        assertThat(SchemaComparison.of(clean, SchemaStructure.read(root)).findings()).isEmpty();
        for (String kind : List.of("TABLE ", "COLUMN ", "INDEX ", "FK ", "CHECK ", "PARTITION ", "ROUTINE ", "EVENT ", "FLYWAY ")) assertThat(clean.keySet()).as("기준에 " + kind).anyMatch(k -> k.startsWith(kind));
        root.execute("ALTER TABLE PAY_PAYMENT MODIFY PAYMENT_NO VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL");
        root.execute("ALTER TABLE PAY_PAYMENT ADD HAND_MADE_YN CHAR(1) NULL");
        root.execute("ALTER TABLE PAY_PAYMENT DROP CHECK CK_PAY_PAYMENT_PAYMENT_NO");
        root.execute("ALTER TABLE INV_STOCK ADD INDEX IX_HAND_MADE (NORMAL_QTY)");
        String fk = clean.keySet().stream().filter(k -> k.startsWith("FK DLV_WAYBILL.")).findFirst().orElseGet(() -> clean.keySet().stream().filter(k -> k.startsWith("FK ")).findFirst().orElseThrow());
        String[] at = fk.substring(3).split("\\.");
        root.execute("ALTER TABLE " + at[0] + " DROP FOREIGN KEY " + at[1]);
        String event = clean.keySet().stream().filter(k -> k.startsWith("EVENT ")).findFirst().orElseThrow().substring(6);
        root.execute("ALTER EVENT " + event + " DISABLE");
        root.execute("DROP PROCEDURE SYS_BATCH_RUN_PROGRESS");
        SchemaComparison c = SchemaComparison.of(clean, SchemaStructure.read(root));
        c.findings().forEach(System.out::println);
        assertThat(c.findings()).allMatch(f -> f.kind().equals("MISMATCH"));
        assertThat(c.findings()).extracting(f -> f.item() + " " + (f.table().isEmpty() ? f.column() : f.table() + "." + f.column()))
                .containsExactlyInAnyOrder("COLUMN PAY_PAYMENT.PAYMENT_NO", "COLUMN PAY_PAYMENT.HAND_MADE_YN", "CHECK PAY_PAYMENT.CK_PAY_PAYMENT_PAYMENT_NO", "INDEX INV_STOCK.IX_HAND_MADE", "FK " + fk.substring(3), "EVENT " + event, "ROUTINE SYS_BATCH_RUN_PROGRESS");
        assertThat(c.matched() + c.findings().size()).isEqualTo(c.examined());
    }

    @Test
    @DisplayName("구조만 볼 수 있는 계정에서는 보이지 않는 프로시저와 이벤트를 '없음'이나 '맞음'으로 적지 않는다")
    void hiddenIsNotMatched() {
        root.execute("CREATE USER 'schema_reader'@'%' IDENTIFIED BY 'Reader-1!'");
        root.execute("GRANT SELECT ON schema_check.* TO 'schema_reader'@'%'");
        try {
            Map<String, String> all = SchemaStructure.read(root), seen = SchemaStructure.read(db("schema_reader", "Reader-1!", "schema_check"));
            List<Finding> f = SchemaComparison.of(all, seen).findings();
            assertThat(f).isNotEmpty().allMatch(x -> x.kind().equals("NOT_CHECKED") && List.of("ROUTINE", "EVENT", "TRIGGER").contains(x.item()));
            System.out.println("READER 견주지 못한 것 " + f.size() + "개, 본 것 " + seen.size() + "개");
        } finally {
            root.execute("DROP USER 'schema_reader'@'%'");
        }
    }

    @Test
    @DisplayName("기준보다 새 마이그레이션이 들어간 DB면 다른 것을 결함으로 적지 않고 견주지 못함으로 적는다")
    void newerDatabase() {
        Map<String, String> old = new java.util.TreeMap<>(clean);
        String last = old.keySet().stream().filter(k -> k.startsWith("FLYWAY ")).reduce((a, b) -> b).orElseThrow();
        old.remove(last);
        old.put("COLUMN PAY_PAYMENT.PAYMENT_NO", "VARCHAR(1)");
        List<Finding> f = SchemaComparison.of(old, clean).findings();
        assertThat(f).hasSize(2).allMatch(x -> x.kind().equals("NOT_CHECKED"));
    }

    /** 기준 파일이 V 파일보다 낡아도 실패하지 않는다. 그때 서비스는 "견주지 못함"으로 답하고, 기준은 커밋한 쪽이 다시 만든다 */
    @Test
    @DisplayName("서버가 쓰는 DB를 저장된 기준과 견주고 기준 커밋을 함께 준다")
    void liveDatabase() {
        SchemaCheckService.Report r = service.check();
        assertThat(r.baselineCommit()).matches("[0-9a-f]{40}");
        assertThat(r.comparison().examined()).isGreaterThan(5_000);
        assertThat(r.comparison().matched()).isGreaterThan(5_000);
        System.out.println("LIVE 본 것 " + r.comparison().examined() + ", 맞음 " + r.comparison().matched() + ", 다른 것과 견주지 못한 것 " + r.comparison().findings());
    }

    private JdbcTemplate db(String user, String password, String name) {
        return new JdbcTemplate(new DriverManagerDataSource(mysql.getJdbcUrl().replaceFirst("/shop(?=\\?|$)", "/" + name), user, password));
    }
}
