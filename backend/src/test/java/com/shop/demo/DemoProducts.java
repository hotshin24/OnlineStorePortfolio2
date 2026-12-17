package com.shop.demo;

import com.shop.ShopApplication;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.product.service.StyleLifecycleService;
import com.shop.product.service.StyleMediaService;
import com.shop.product.service.StyleRevisionService;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * 관리자 08 검수 흐름 데모 (구현 IM-617 B): demoOrders 뒤 지금 DB에 한 번. 실제 서비스를 김하늘 MD(7)로 부른다.
 * <ul>
 *   <li>MW26FWKN101: 검수 대기 사진 2장 (새 착용 사진, 썸네일 교체본). 파일은 이미 있는 데모 사진을 다시 올린다.</li>
 *   <li>MW26FWJK104: 수정 검수 진행 중 (상품명, 1회 한도 2).</li>
 *   <li>MW26FWOP101: 판매 중지 (재고 문제).</li>
 * </ul>
 * 승인·통과는 박서준(9) 같은 승인 권한자가 관리자 화면에서 한다. 단계마다 이미 했으면(검수 대기 사진·수정안이 있거나 판매 중지면) 건너뛴다.
 * 실행: {@code ./gradlew demoProducts} (.env 키 필요, SHOP_MEDIA_ROOT에 데모 사진이 있어야 함)
 */
public final class DemoProducts {

    static final Actor MD = Actor.admin(7);

    public static void main(String[] args) throws Exception {
        ConfigurableApplicationContext ctx = new SpringApplicationBuilder(ShopApplication.class)
                .properties("spring.config.location=classpath:/application.yml", "shop.batch.scheduling.enabled=false", "spring.main.banner-mode=off",
                        "server.port=0")
                .initializers(c -> c.getBeanFactory().registerSingleton("demoTestClassExclude", new DemoOrders.TestClassExclude()))
                .run(args);
        try {
            run(ctx);
        } finally {
            ctx.close();
        }
    }

    static void run(ConfigurableApplicationContext ctx) throws Exception {
        JdbcTemplate jdbc = ctx.getBean(JdbcTemplate.class);
        StyleMediaService media = ctx.getBean(StyleMediaService.class);
        StyleRevisionService revisions = ctx.getBean(StyleRevisionService.class);
        StyleLifecycleService lifecycle = ctx.getBean(StyleLifecycleService.class);
        Integer pending = jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE_MEDIA WHERE FILE_REVIEW_STATUS_CD = 'PENDING' AND DELETED_AT IS NULL", Integer.class);
        Integer revising = jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE WHERE REGISTRATION_STATUS_CD = 'MODIFICATION_REQUESTED'", Integer.class);
        // 단계마다 이미 했으면 건너뜀 (중간에 멈췄을 때 다시 돌릴 수 있게)
        Path root = Path.of(System.getenv().getOrDefault("SHOP_MEDIA_ROOT", "./build/media"));

        long knit = styleId(jdbc, "MW26FWKN101");
        Map<String, Object> thumb = jdbc.queryForMap("SELECT STYLE_MEDIA_ID, STYLE_COLOR_ID, MEDIA_URL FROM PRD_STYLE_MEDIA"
                + " WHERE STYLE_ID = ? AND MEDIA_TYPE_CD = 'THUMBNAIL' AND DELETED_AT IS NULL ORDER BY STYLE_COLOR_ID, SORT_SN LIMIT 1", knit);
        Map<String, Object> wearing = jdbc.queryForMap("SELECT STYLE_COLOR_ID, MEDIA_URL FROM PRD_STYLE_MEDIA"
                + " WHERE STYLE_ID = ? AND MEDIA_TYPE_CD = 'WEARING' AND DELETED_AT IS NULL ORDER BY STYLE_COLOR_ID, SORT_SN LIMIT 1", knit);
        long color = ((Number) thumb.get("STYLE_COLOR_ID")).longValue();
        if (pending != null && pending == 0) ActorContext.runAs(MD, () -> {
            upload(media, root, knit, (String) wearing.get("MEDIA_URL"), new StyleMediaService.MediaInput(((Number) wearing.get("STYLE_COLOR_ID")).longValue(),
                    "착용 사진 추가 (데모)", "WEARING", null, "베이지 멜란지 니트 착용 정면", 9, null, null, null, null, null, null, null, null, null, null, null, null));
            upload(media, root, knit, (String) thumb.get("MEDIA_URL"), new StyleMediaService.MediaInput(color, "썸네일 교체본 (데모)", "THUMBNAIL", null,
                    "베이지 멜란지 니트 썸네일", 1, null, null, null, null, null, null, ((Number) thumb.get("STYLE_MEDIA_ID")).longValue(),
                    null, null, null, null, null));
        });

        long jacket = styleId(jdbc, "MW26FWJK104");
        long saleRv = jdbc.queryForObject("SELECT ROW_VERSION_NO FROM PRD_STYLE_SALE_DETAIL WHERE STYLE_ID = ?", Long.class, jacket);
        if (revising != null && revising == 0) ActorContext.runAs(MD, () -> revisions.request(7, jacket, new StyleRevisionService.RevisionInput("Fitted Waist Tailored Wool Jacket", null,
                Map.of("PER_ORDER_LIMIT_QTY", 2), null, saleRv)));

        long dress = styleId(jdbc, "MW26FWOP101");
        String dressStatus = jdbc.queryForObject("SELECT SALE_STATUS_CD FROM PRD_STYLE WHERE STYLE_ID = ?", String.class, dress);
        if ("ON_SALE".equals(dressStatus)) ActorContext.runAs(MD, () -> lifecycle.changeStyle(dress, StyleLifecycleService.Action.SUSPEND, "STOCK_ISSUE", "부산 재고 수량 확인 중 (데모)"));
        System.out.println("데모 상품: 검수 대기 사진 2장(MW26FWKN101), 수정 검수 1건(MW26FWJK104), 판매 중지 1건(MW26FWOP101)");
    }

    static long styleId(JdbcTemplate jdbc, String styleNo) {
        return jdbc.queryForObject("SELECT STYLE_ID FROM PRD_STYLE WHERE STYLE_NO = ?", Long.class, styleNo);
    }

    static void upload(StyleMediaService media, Path root, long styleId, String url, StyleMediaService.MediaInput in) {
        try {
            byte[] bytes = Files.readAllBytes(root.resolve(url));
            String name = url.substring(url.lastIndexOf('/') + 1);
            media.upload(7, styleId, in, name, "image/webp", bytes);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("데모 사진을 읽지 못했습니다: " + root.resolve(url), e);
        }
    }
}
