package com.shop.admin;

import com.shop.TestcontainersConfiguration;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import java.time.LocalDateTime;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;

/** 변경 전 SQL과 동일 자료를 비교한다. 실제 회원 원장은 쓰지 않는다. */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class C42026ConsentEquivalenceDbTest {
    @Autowired JdbcTemplate jdbc;
    record Choice(int id, int member, String item, String agreed, LocalDateTime at) {}
    private List<Map<String,Object>> run(String resource, String statement, String fixtures,
                                         LocalDateTime from, LocalDateTime to) throws Exception {
        var config = new Configuration();
        try (var in = getClass().getClassLoader().getResourceAsStream(resource)) {
            new XMLMapperBuilder(in, config, resource, config.getSqlFragments()).parse();
        }
        var params = Map.of("from", from, "to", to);
        var bound = config.getMappedStatement(statement).getBoundSql(params);
        String sql = bound.getSql().trim();
        Object[] args = bound.getParameterMappings().stream().map(p -> params.get(p.getProperty())).toArray();
        return jdbc.queryForList("WITH " + fixtures + ", " + sql.substring(5), args);
    }
    @Test void seededHistoriesMatchBeforeSqlAcrossPastAndFutureBoundaries() throws Exception {
        String[] items = {"ADVERTISING_SMS", "ADVERTISING_EMAIL", "NIGHT_ADVERTISING"};
        String[] statuses = {"ACTIVE", "DORMANT", "WITHDRAWAL_PENDING", "SUSPENDED", "WITHDRAWN"};
        var random = new Random(42026);
        var choices = new ArrayList<Choice>();
        StringJoiner members = new StringJoiner(" UNION ALL ");
        for (int member=1; member<=40; member++) {
            members.add("SELECT " + member + " MEMBER_ID, '" + statuses[member % 5]
                + "' MEMBER_STATUS_CD, '" + (member % 7 == 0 ? "Y" : "N") + "' TEST_ACCOUNT_YN");
            for (String item : items) {
                int count = random.nextInt(8); // 동의 행이 없는 회원도 포함
                for (int n=0; n<count; n++) choices.add(new Choice(choices.size()+1, member, item,
                    random.nextBoolean() ? "Y" : "N", LocalDateTime.of(2026,12,24,0,0)
                    .plusHours(random.nextInt(120)))); // 같은 시각, 최초 N, 종료 이후 변경
            }
        }
        StringJoiner history = new StringJoiner(" UNION ALL ");
        for (Choice c : choices) {
            Choice latest = choices.stream().filter(x -> x.member()==c.member() && x.item().equals(c.item()))
                .max(Comparator.comparing(Choice::at).thenComparingInt(Choice::id)).orElseThrow();
            history.add("SELECT " + c.id() + " CONSENT_ID, " + c.member() + " MEMBER_ID, '" + c.item()
                + "' CONSENT_ITEM_CD, '" + c.agreed() + "' AGREED_YN, '"
                + (latest.id()==c.id() && !statuses[c.member()%5].equals("WITHDRAWN") ? "Y" : "N")
                + "' CURRENT_YN, CAST('" + c.at().toString().replace('T',' ') + "' AS DATETIME(6)) CONSENT_CHANGED_AT");
        }
        String fixtures = "MBR_MEMBER AS (" + members + "), MBR_CONSENT AS (" + history + ")";
        for (int day=24; day<=29; day++) {
            var from = LocalDateTime.of(2026,12,day,0,0);
            var before = run("regression/C42026BeforeMapper.xml", "C42026Before.consents", fixtures, from, from.plusDays(1));
            var after = run("mapper/admin/AdminDashboardMapper.xml", "com.shop.admin.dashboard.AdminDashboardMapper.consents", fixtures, from, from.plusDays(1));
            assertThat(normalize(after)).as("12월 %s일 전후 동등성", day).isEqualTo(normalize(before));
        }
    }
    private Map<String,List<Long>> normalize(List<Map<String,Object>> rows) {
        var result = new TreeMap<String,List<Long>>();
        for (var r : rows) result.put((String) r.get("itemCd"), List.of(
            ((Number)r.get("agreedCnt")).longValue(), ((Number)r.get("todayAgreedCnt")).longValue(),
            ((Number)r.get("todayRevokedCnt")).longValue()));
        return result;
    }
}
