package com.shop.common;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.mysql.MySQLContainer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 복원 확인 도구(tools/restore_check/snap.py)가 같은 것은 같다고, 일부러 바꾼 것은 모두 다르다고 하는지. V42~V44를 끊었다 다시 올린 DB로 본다. */
class RestoreCheckToolTest {

    private final Path work = Path.of("build/restore-check").toAbsolutePath();
    private MySQLContainer db;
    private String out;

    @Test
    @DisplayName("V41 → V44와 끊었다 다시 올린 것은 통과하고, 바꾼 자료와 구조는 모두 찾는다")
    void findsEveryChange() throws Exception {
        Files.createDirectories(work);
        try (MySQLContainer c = new MySQLContainer("mysql:8.4").withDatabaseName("shop").withConfigurationOverride("mysql-conf").withEnv("TZ", "Asia/Seoul")) {
            db = c;
            c.start();
            sql("mysql", "SET GLOBAL event_scheduler = OFF; SET GLOBAL log_bin_trust_function_creators = ON; CREATE USER 'shop_app'@'%' IDENTIFIED BY 'x';");
            sql("mysql", "CREATE DATABASE base");
            migrate("base", "41", false);
            db.copyFileToContainer(org.testcontainers.utility.MountableFile.forClasspathResource("db/testdata/afterMigrate.sql"), "/tmp/testdata.sql");
            sh("mysql -uroot -p$MYSQL_ROOT_PASSWORD base < /tmp/testdata.sql");
            snap("base");

            copy("base", "once");
            snap("once");
            check(0, "base", "once");              // 백업의 사본은 원본과 같다
            migrate("once", "44", true);
            snap("once");
            check(0, "base", "once", "--v42-44");  // 바뀌어야 할 것이 모두, 그것만
            check(1, "base", "once");              // 표시 없이 견주면 다르다고 한다

            // 끊었다 다시 올리기: V42는 옛 프로시저를 지운 뒤, V44는 재고 원장만 바뀐 뒤
            copy("base", "redo");
            sql("redo", "DROP PROCEDURE PRD_SALES_CALC; DROP PROCEDURE PRD_SALES_AGGREGATE_RUN");
            snap("redo");
            check(1, "base", "redo");
            assertThat(out).contains("PRD_SALES_CALC", "PRD_SALES_AGGREGATE_RUN");
            sql("redo", "CREATE PROCEDURE IF NOT EXISTS PRD_SALES_CALC() DO 0; CREATE PROCEDURE IF NOT EXISTS PRD_SALES_AGGREGATE_RUN() DO 0");
            migrate("redo", "43", true);
            String v44 = Files.readString(Path.of("../db/migration/V44__inv_transfer_arrival_hold.sql"));
            sql("redo", v44.substring(v44.indexOf("ALTER TABLE INV_STOCK_LEDGER"), v44.indexOf("ALTER TABLE INV_INBOUND_PLAN")));
            snap("redo");
            check(1, "base", "redo", "--v42-44");  // 원장만 바뀐 중간 상태
            assertThat(out).contains("그대로임: constraint:INV_INBOUND_PLAN.CK_INV_INBOUND_PLAN_COMMITTED_QTY").doesNotContain("그대로임: constraint:INV_STOCK_LEDGER");
            migrate("redo", "44", true);
            snap("redo");
            check(0, "once", "redo", "--redo");

            // 일부러 바꾼 것. 찾지 못하면 이 도구의 "통과"를 믿을 수 없다
            Map<String, String> wrong = new LinkedHashMap<>();
            wrong.put("SET @a = (SELECT MIN(STOCK_ID) FROM INV_STOCK), @b = (SELECT MAX(STOCK_ID) FROM INV_STOCK); UPDATE INV_STOCK SET REORDER_POINT_QTY = REORDER_POINT_QTY + IF(STOCK_ID = @a, 1, -1) WHERE STOCK_ID IN (@a, @b) ", "자료 INV_STOCK");  // 합은 그대로
            wrong.put("UPDATE MBR_GRADE SET GRADE_DESC = CONCAT(COALESCE(GRADE_DESC, ''), ' ') LIMIT 1", "자료 MBR_GRADE");
            wrong.put("UPDATE SYS_BATCH_JOB SET CREATED_AT = CREATED_AT + INTERVAL 1 MICROSECOND LIMIT 1", "자료 SYS_BATCH_JOB");                 // 받아들이는 표가 아님
            wrong.put("UPDATE SYS_NOTIFICATION_TEMPLATE SET UPDATED_AT = NULL WHERE UPDATED_BY = 'FLYWAY:V43' LIMIT 1", "자료 SYS_NOTIFICATION_TEMPLATE");  // 시각이 아니라 비움
            wrong.put("SET FOREIGN_KEY_CHECKS = 0; DELETE FROM SYS_CODE WHERE CODE_ID = 104654", "자료 SYS_CODE");
            wrong.put("ALTER TABLE INV_STOCK_LEDGER ALTER CHECK CK_INV_STOCK_LEDGER_DIRECTION NOT ENFORCED", "CK_INV_STOCK_LEDGER_DIRECTION");
            wrong.put("ALTER TABLE INV_STOCK_LEDGER ADD INDEX IX_TMP (CREATED_AT)", "IX_TMP");
            wrong.put("ALTER TABLE MBR_GRADE COMMENT 'x'", "table MBR_GRADE");
            wrong.put("ALTER EVENT EV_PARTITION_MAINTENANCE DISABLE", "event EV_PARTITION_MAINTENANCE");
            wrong.put("DROP PROCEDURE PRD_SALES_CALC; CREATE PROCEDURE PRD_SALES_CALC(IN p_from DATE, IN p_to DATE, IN p_until DATETIME(6), IN p_emit TINYINT) DO 0", "PRD_SALES_CALC");
            wrong.put("REVOKE INSERT ON INV_STOCK_LEDGER FROM 'shop_app'@'%'", "INV_STOCK_LEDGER INSERT");
            wrong.put("UPDATE flyway_schema_history SET success = 0 WHERE version = '44'", "Flyway");
            List<String> missed = new ArrayList<>();
            int i = 0;
            for (var e : wrong.entrySet()) {
                String name = "bad" + ++i;
                copy("redo", name);
                if (e.getKey().startsWith("REVOKE")) sql(name, "GRANT INSERT ON INV_STOCK_LEDGER TO 'shop_app'@'%'");   // 권한은 백업에 들어 있지 않다
                snap(name);
                Files.copy(Path.of(file(name)), Path.of(file(name + "_before")));
                sql(name, e.getKey());
                snap(name);
                int code = tool("diff", file(name + "_before"), file(name), "--redo");
                if (code != 1 || !out.contains(e.getValue())) missed.add(e.getKey() + " → " + code + "\n" + out);
                sql("mysql", "DROP DATABASE " + name);
            }
            assertThat(missed).isEmpty();
            assertThat(tool("snap", db.getContainerId(), "no_such_db", file("none"))).isEqualTo(2);   // 읽지 못하면 통과가 아니다
        }
    }

    private String file(String name) { return work.resolve(name + ".json").toString(); }

    private void check(int want, String a, String b, String... mode) throws Exception {
        List<String> args = new ArrayList<>(List.of("diff", file(a), file(b)));
        args.addAll(List.of(mode));
        run(want, args.toArray(String[]::new));
    }

    private void snap(String name) throws Exception { run(0, "snap", db.getContainerId(), name, file(name)); }

    private void run(int want, String... args) throws Exception {
        int code = tool(args);
        assertThat(code).as(String.join(" ", args) + "\n" + out).isEqualTo(want);
    }

    private int tool(String... args) throws Exception {
        List<String> cmd = new ArrayList<>(List.of("python3", Path.of("../tools/restore_check/snap.py").toAbsolutePath().toString()));
        cmd.addAll(List.of(args));
        ProcessBuilder p = new ProcessBuilder(cmd).redirectErrorStream(true);
        p.environment().put("MYSQL_PWD", db.getPassword());
        long t = System.nanoTime();
        Process r = p.start();
        out = new String(r.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        int code = r.waitFor();
        System.out.println("[견주기] " + args[0] + " " + Path.of(args[args.length > 2 ? 2 : 1]).getFileName() + " → " + code + " (" + (System.nanoTime() - t) / 1_000_000 + "ms)\n" + out);
        return code;
    }

    private void migrate(String name, String target, boolean callback) {
        Flyway.configure().dataSource("jdbc:mysql://" + db.getHost() + ":" + db.getMappedPort(3306) + "/" + name + "?characterEncoding=UTF-8&connectionTimeZone=Asia/Seoul&allowPublicKeyRetrieval=true&useSSL=false", "root", db.getPassword())
                .locations(callback ? new String[]{"classpath:db/migration", "classpath:db/callback"} : new String[]{"classpath:db/migration"})
                .placeholders(Map.of("appUser", "shop_app")).target(target).load().migrate();
    }

    /** 백업해서 다른 이름으로 되살린다 */
    private void copy(String from, String to) throws Exception {
        sql("mysql", "CREATE DATABASE " + to);
        sh("mysqldump -uroot -p$MYSQL_ROOT_PASSWORD --single-transaction --routines --events --triggers --hex-blob --set-gtid-purged=OFF " + from + " > /tmp/d.sql && mysql -uroot -p$MYSQL_ROOT_PASSWORD " + to + " < /tmp/d.sql");
    }

    private void sql(String name, String text) throws Exception {
        db.copyFileToContainer(org.testcontainers.images.builder.Transferable.of(text), "/tmp/q.sql");
        sh("mysql -uroot -p$MYSQL_ROOT_PASSWORD --default-character-set=utf8mb4 " + name + " < /tmp/q.sql");
    }

    private void sh(String cmd) throws Exception {
        var r = db.execInContainer("bash", "-c", "set -e; " + cmd);
        assertThat(r.getExitCode()).as(cmd + "\n" + r.getStderr()).isZero();
    }
}
