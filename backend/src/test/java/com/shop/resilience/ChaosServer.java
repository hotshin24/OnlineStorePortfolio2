package com.shop.resilience;

import com.shop.ShopApplication;
import com.shop.ai.model.AiModelClient;
import com.shop.ai.model.anthropic.AnthropicModelClient;
import com.shop.payment.pg.PgClient;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

/**
 * 장애 시험용 서버 (구현 IM-1072). 실제 앱을 그대로 띄우고 바깥 연결 두 개만 바꾼다: 모델은 실제 SDK 연결부를 가짜 서버 주소로, 결제사는 {@link HttpPgClient}로.
 * 유료 호출 스위치를 켜지 않는다. 키도 가짜 글자다. DB는 장애 시험 DB만 받는다. 켜는 법: tools/resilience/chaos.sh
 */
public final class ChaosServer {

    private static final String MODEL_URL = "CHAOS_MODEL_URL", PG_URL = "CHAOS_PG_URL";

    private ChaosServer() {}

    public static void main(String[] args) {
        Loopback.requireChaosDb(System.getenv("MYSQL_HOST"), System.getenv("MYSQL_PORT"));
        if (System.getenv("SHOP_AI_ANTHROPIC_API_KEY") != null) throw new IllegalStateException("실제 모델 키가 있는 환경에서는 켜지 않습니다");
        ConfigurableApplicationContext ctx = new SpringApplicationBuilder(ShopApplication.class, Outside.class)
                .initializers(c -> c.getBeanFactory().registerSingleton("chaosTestClassExclude", new NoTestClasses())).run(withOurs(args));
        List<PgClient> pg = List.copyOf(ctx.getBeansOfType(PgClient.class).values());
        if (pg.size() != 1 || !(pg.getFirst() instanceof HttpPgClient) || !ctx.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class).isEmpty()) {
            ctx.close();
            throw new IllegalStateException("시험 설정이 먹지 않음: 결제사 " + pg + ", 정기 배치가 켜졌는지 확인");
        }
        Probe.start(ctx, System.getenv("CHAOS_PROBE"));
    }

    /** 명령줄 값으로 준다. builder.properties()는 가장 약한 기본값이라 application.yml에 진다 (12-24 첫 시험에서 앱 안의 가짜 결제사와 정기 배치가 켜졌던 까닭) */
    static String[] withOurs(String... args) {
        return Stream.concat(Stream.of("--spring.config.location=classpath:/application.yml", "--spring.main.banner-mode=off", "--server.address=127.0.0.1",
                "--shop.batch.scheduling.enabled=false", "--shop.payment.pg.client=outside", "--shop.ai.model.mode=OFF"), Stream.of(args)).toArray(String[]::new);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Outside {
        @Bean AiModelClient chaosModel() { return AnthropicModelClient.create("not-a-real-key", Loopback.require(System.getenv(MODEL_URL)).toString()); }

        /** 10초: 실제 결제사와 정한 값이 없어 시험에서 고른 값 */
        @Bean PgClient chaosPg() { return new HttpPgClient(System.getenv(PG_URL), Duration.ofSeconds(10)); }
    }

    /** 다른 시험의 고정 시계나 컨테이너 설정이 끼지 않게 시험 폴더의 클래스는 찾지 않는다 */
    static final class NoTestClasses extends TypeExcludeFilter {
        @Override public boolean match(MetadataReader r, MetadataReaderFactory f) throws IOException { return r.getResource().getURL().toString().contains("/classes/java/test/"); }

        @Override public boolean equals(Object o) { return o instanceof NoTestClasses; }

        @Override public int hashCode() { return NoTestClasses.class.hashCode(); }
    }
}
