package com.shop.demo;

import com.shop.ShopApplication;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.service.AdminSessionService;
import com.shop.ai.agent.AiCatalog;
import com.shop.ai.engine.AiCallPermits;
import com.shop.ai.engine.AiEngineLimits;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiSubjects;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiToolGate;
import com.shop.common.actor.ActorContext;
import com.shop.member.service.MemberGuard;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;

/**
 * AI 업무 도구의 실제 DB 결과를 그대로 뽑는다 (4번 세션, 격리 DB shop-vc 전용). 모델을 거치지 않고 권한 관문까지는 거친다.
 * 원본은 tools/ai_vc/java이고 toolcheck.sh가 시험용 코드 복사본에만 넣는다. 인자: 부를 목록 JSON, 결과 JSON Lines 파일
 */
public class VcToolDump {
    public static void main(String[] a) throws Exception {
        if (!System.getenv("SHOP_AI_MODEL_MODE").equals("FAKE") || System.getenv("SHOP_AI_ANTHROPIC_API_KEY") != null) throw new IllegalStateException("가짜 모델 환경에서만");
        JsonMapper json = JsonMapper.builder().build();
        ConfigurableApplicationContext ctx = new SpringApplicationBuilder(ShopApplication.class)
                .properties("spring.config.location=classpath:/application.yml", "shop.batch.scheduling.enabled=false", "spring.main.banner-mode=off", "server.port=0")
                .initializers(c -> c.getBeanFactory().registerSingleton("demoTestClassExclude", new DemoOrders.TestClassExclude())).run();
        try {
            JdbcTemplate db = ctx.getBean(JdbcTemplate.class);
            Clock clock = ctx.getBean(Clock.class);
            AdminAuthorization authz = ctx.getBean(AdminAuthorization.class);
            AiToolGate gate = new AiToolGate(new AiCallPermits(AiEngineLimits.initial(), ctx.getBean(PlatformTransactionManager.class)), authz,
                    new AiSubjects(ctx.getBean(AdminSessionService.class), ctx.getBean(MemberGuard.class), clock), clock);
            var agents = ctx.getBean(AiCatalog.class).definitions("FAKE");
            Map<String, AiSubject.Admin> who = new LinkedHashMap<>();
            List<String> out = new ArrayList<>();
            for (var c : json.readTree(Files.readString(Path.of(a[0])))) {
                AiSubject.Admin s = who.computeIfAbsent(c.path("who").asString(), id -> login(db, id));
                Map<String, AiTool> tools = AiToolGate.index(agents.get(c.path("agent").asString()).tools());
                @SuppressWarnings("unchecked") Map<String, Object> args = json.convertValue(c.path("args"), Map.class);
                long t = System.nanoTime();
                AiToolGate.Outcome o = ActorContext.callAs(s.actor(), () -> {
                    try { return gate.call(s, tools, c.path("tool").asString(), args); } catch (InterruptedException e) { throw new IllegalStateException(e); }
                });
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", c.path("id").asString());
                m.put("denial", o.denial() == null ? null : o.denial().name());
                m.put("totalCnt", o.totalCnt());
                m.put("truncated", o.truncated());
                m.put("conditions", o.conditions());
                m.put("summary", o.summary());
                m.put("rows", o.rows());
                m.put("ms", (System.nanoTime() - t) / 1_000_000);
                out.add(json.writeValueAsString(m));
            }
            Files.write(Path.of(a[1]), out);
        } finally {
            ctx.close();
        }
    }

    /** 이 실행만 쓰는 관리자 세션. 로그인 화면을 거치지 않으므로 격리 DB에서만 쓴다 */
    private static AiSubject.Admin login(JdbcTemplate db, String loginId) {
        long id = db.queryForObject("SELECT ADMIN_USER_ID FROM SYS_ADMIN_USER WHERE LOGIN_ID = ?", Long.class, loginId);
        db.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, UNHEX(SHA2(UUID(), 256)), NOW(6), NOW(6) + INTERVAL 1 HOUR, NOW(6), NOW(6), '127.0.0.1', 'ADMIN', ?)", id, String.valueOf(id));
        return new AiSubject.Admin(id, db.queryForObject("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = ?", Long.class, id));
    }
}
