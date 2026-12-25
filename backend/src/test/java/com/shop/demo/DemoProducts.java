package com.shop.demo;

import com.shop.ShopApplication;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.inventory.service.GradeStandardService;
import com.shop.inventory.service.OpeningStockService;
import com.shop.member.service.MemberGradeService;
import com.shop.notification.domain.TemplateAdminRow;
import com.shop.notification.service.NotificationTemplateService;
import com.shop.product.service.PriceChangeService;
import com.shop.product.service.StyleMediaService;
import com.shop.product.service.StyleRevisionService;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 관리자 08 검수 흐름 데모 (구현 IM-617 B): demoOrders 뒤 지금 DB에 한 번. 실제 서비스를 김하늘 MD(7)로 부른다.
 * <ul>
 *   <li>MW26FWKN101: 검수 대기 사진 2장 (새 착용 사진, 썸네일 교체본). 파일은 이미 있는 데모 사진을 다시 올린다.</li>
 *   <li>MW26FWJK104: 수정 검수 진행 중 (상품명, 1회 한도 2).</li>
 *   <li>(2026-12-20부터 판매 중지 데모 사례는 두지 않음: 사용자 "여기 있는거 다 올리라고..", 시안 상품을 모두 판매 중으로)</li>
 *   <li>관리자 09 (IM-631 A): MW26FWKN103 스타일 전체 특가 60% (스타일 한도 50% 초과, 결재 대기), MW26FWCT101 첫 컬러 특가 10% (결재 불필요, 예약).
 *       둘 다 내일 0시 시작·7일 뒤 종료. 같은 제목의 철회하지 않은 요청이 있으면 건너뛴다.</li>
 * </ul>
 * 승인·통과는 박서준(9) 같은 승인 권한자가 관리자 화면에서 한다. 단계마다 이미 했으면(검수 대기 사진·수정안이 있거나 판매 중지면) 건너뛴다.
 * 실행: {@code ./gradlew demoProducts} (.env 키 필요, SHOP_MEDIA_ROOT에 데모 사진이 있어야 함)
 */
public final class DemoProducts {

    static final java.time.ZoneId KST = java.time.ZoneId.of("Asia/Seoul");   // CI는 UTC라 자정 무렵 "내일"이 하루 어긋남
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
        long saleRv = jdbc.queryForObject("SELECT ROW_VER FROM PRD_STYLE_SALE_DETAIL WHERE STYLE_ID = ?", Long.class, jacket);
        if (revising != null && revising == 0) ActorContext.runAs(MD, () -> revisions.request(7, jacket, new StyleRevisionService.RevisionInput("Fitted Waist Tailored Wool Jacket", null,
                Map.of("PER_ORDER_LIMIT_QTY", 2), null, saleRv)));

        // 데모 세트 공개 (IM-906 A): 판매·공개 시작이 지난 세트를 공개 시작 배치로 첫 공개·판매 시작. 정기 배치가 꺼진 화면 테스트 DB에서도 보이게 여기서 한 번 돌린다
        ctx.getBean(com.shop.product.service.ProductDisplayBatchService.class).startDisplay();


        // 관리자 09 가격 결재 데모 (IM-631 A)
        PriceChangeService prices = ctx.getBean(PriceChangeService.class);
        LocalDateTime start = LocalDate.now(KST).plusDays(1).atStartOfDay(), end = start.plusDays(7);
        if (!hasDemo(jdbc, "겨울 니트 특가 60% (데모)")) {
            // 한도 50%인 스타일을 70%로 올린 뒤(1번이 요청, 3번이 승인) 60%를 요청해 특별 할인으로 결재 대기 (STB-123). 승인은 9번처럼 다른 사람만 할 수 있다
            long knit3 = styleId(jdbc, "MW26FWKN103");
            var limits = ctx.getBean(com.shop.product.service.DiscountLimitService.class);
            Integer was = jdbc.queryForObject("SELECT DISCOUNT_LIMIT_RT FROM PRD_STYLE WHERE STYLE_ID = ?", Integer.class, knit3);
            if (was == null || was < 70) {
                var c = ActorContext.callAs(com.shop.common.actor.Actor.admin(1), () -> limits.change(1, true, knit3,
                        new com.shop.product.service.DiscountLimitService.ChangeInput(70, null, "SEASON_OFF", "겨울 니트 재고를 줄이려고 (데모)", was, null)));
                ActorContext.callAs(com.shop.common.actor.Actor.admin(3), () -> limits.approve(3, c.id(), "데모 승인"));
            }
            long amt = jdbc.queryForObject("SELECT LIST_PRICE_AMT FROM PRD_STYLE WHERE STYLE_ID = ?", Long.class, knit3) * 4 / 10 / 10 * 10;
            ActorContext.runAs(MD, () -> prices.create(7, new PriceChangeService.CreateInput("겨울 니트 특가 60% (데모)", "기준 한도를 넘는 특별 할인이라 결재 대기",
                    List.of(new PriceChangeService.Line("SALE_PRICE", knit3, null, null, BigDecimal.valueOf(amt), start, end, "MARKDOWN")), null)));
        }
        if (!hasDemo(jdbc, "코트 컬러 특가 10% (데모)")) {
            long coat = styleId(jdbc, "MW26FWCT101");
            Map<String, Object> c = jdbc.queryForMap("SELECT sc.STYLE_COLOR_ID, s.LIST_PRICE_AMT FROM PRD_STYLE_COLOR sc JOIN PRD_STYLE s ON s.STYLE_ID = sc.STYLE_ID"
                    + " WHERE sc.STYLE_ID = ? ORDER BY sc.SORT_SN, sc.STYLE_COLOR_ID LIMIT 1", coat);
            long ten = ((Number) c.get("LIST_PRICE_AMT")).longValue() * 9 / 10 / 10 * 10;
            ActorContext.runAs(MD, () -> prices.create(7, new PriceChangeService.CreateInput("코트 컬러 특가 10% (데모)", null,
                    List.of(new PriceChangeService.Line("SALE_PRICE", coat, ((Number) c.get("STYLE_COLOR_ID")).longValue(), null, BigDecimal.valueOf(ten),
                            start, end, "MARKDOWN")), null)));
        }
        // 관리자 10 (IM-644 A): 기준 검토 예정일이 지난 관리 분류 하나 (재킷 중분류). 검토 완료 API는 오늘 뒤 날짜만 받아 데모 값은 SQL로 넣는다
        jdbc.update("UPDATE PRD_CATEGORY SET NEXT_REVIEW_DUE_DT = ? WHERE CATEGORY_PATH_KEY_VAL = 'OUTER/JACKET' AND (NEXT_REVIEW_DUE_DT IS NULL OR NEXT_REVIEW_DUE_DT >= ?)"
                + " AND LAST_REVIEWED_AT IS NULL", LocalDate.now(KST).minusDays(14), LocalDate.now(KST));
        // 관리자 11 (IM-663 A): 이천 기초 재고 2건(그중 1건 정정)과 등급 없음 다음 버전 예약 1건. 같은 사유 문구의 원장·예약이 있으면 건너뜀
        long whIch = jdbc.queryForObject("SELECT ADMIN_USER_ID FROM SYS_ADMIN_USER WHERE LOGIN_ID = 'wh.ich'", Long.class);
        long superAdmin = jdbc.queryForObject("SELECT ADMIN_USER_ID FROM SYS_ADMIN_USER WHERE LOGIN_ID = 'admin.root'", Long.class);
        Integer openings = jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_REASON_CD = 'OPENING_STOCK' AND REASON_NOTE_CN = '데모 기초 재고'", Integer.class);
        if (openings == 0) {
            List<Long> skus = jdbc.queryForList("SELECT st.SKU_ID FROM INV_STOCK st WHERE st.WAREHOUSE_ID = 1 AND COALESCE(st.PHYSICAL_TOTAL_QTY, 0) = 0"
                    + " AND NOT EXISTS (SELECT 1 FROM INV_STOCK_LEDGER l WHERE l.STOCK_ID = st.STOCK_ID) ORDER BY st.SKU_ID LIMIT 2", Long.class);
            if (skus.size() == 2) {
                OpeningStockService opening = ctx.getBean(OpeningStockService.class);
                OpeningStockService.Saved saved = ActorContext.callAs(Actor.admin(whIch), () -> opening.register(1, List.of(
                        new OpeningStockService.Item(skus.get(0), 12, 0), new OpeningStockService.Item(skus.get(1), 8, 1)), LocalDate.now(KST), "데모 기초 재고"));
                ActorContext.callAs(Actor.admin(whIch), () -> opening.correct(saved.stockLedgerIds().get(1), 7, 1, "실물 다시 세어 정상 1장 줄임 (데모)"));
            }
        }
        Integer reserved = jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_GRADE_STANDARD WHERE STANDARD_GRADE_CD = 'NONE' AND USE_YN = 'Y' AND APPLY_START_DT > CURDATE()", Integer.class);
        if (reserved == 0) {
            GradeStandardService grades = ctx.getBean(GradeStandardService.class);
            Long current = jdbc.queryForObject("SELECT STOCK_GRADE_STANDARD_ID FROM INV_STOCK_GRADE_STANDARD WHERE STANDARD_GRADE_CD = 'NONE' AND USE_YN = 'Y'"
                    + " AND APPLY_START_DT <= CURDATE() AND (APPLY_END_DT IS NULL OR APPLY_END_DT >= CURDATE()) ORDER BY APPLY_START_DT DESC LIMIT 1", Long.class);
            ActorContext.callAs(Actor.admin(superAdmin), () -> grades.register(superAdmin, whIch, new GradeStandardService.Input(LocalDate.now(KST).plusDays(14), 3, null, 2, null,
                    "DEFAULT_QTY_CHANGE", "신상품 결품이 잦아 등급 없음 안전 재고를 2 → 3으로 (데모)", LocalDate.now(KST).plusMonths(6), current)));
        }
        // 관리자 12 (IM-682 A): 수동 등급 회원 1명 (WELCOME → GOLD, 6개월). 수동 등급 회원이 이미 있으면 건너뜀
        Integer manual = jdbc.queryForObject("SELECT COUNT(*) FROM MBR_MEMBER WHERE MANUAL_GRADE_YN = 'Y'", Integer.class);
        if (manual == 0) {
            MemberGradeService grades2 = ctx.getBean(MemberGradeService.class);
            MemberGradeService.State st = grades2.state("M7300000808");
            ActorContext.callAs(Actor.admin(superAdmin), () -> grades2.assign("M7300000808", "GOLD", LocalDate.now(KST).plusMonths(6),
                    "협찬 촬영 참여로 6개월 GOLD (데모)", new MemberGradeService.Seen(st.gradeAppliedAt(), st.manualGradeEndDt())));
        }
        // 관리자 14 (IM-721 A): 알림 템플릿 사례 3개. 작성은 김하늘(고객 응대, 알림 WRITE), 반려는 최고 관리자. 같은 바꾼 이유의 행이 있으면 건너뜀
        NotificationTemplateService templates = ctx.getBean(NotificationTemplateService.class);
        template(jdbc, templates, "DLV_SHIPPED", "LMS", "출고 안내 문구에 배송 조회 안내 한 줄 더함 (데모, 작성 중)", null, superAdmin,
                b -> b + "\n배송 조회는 주문 상세에서 할 수 있습니다.");
        template(jdbc, templates, "DLV_DELIVERED", "ALIMTALK", "배송 완료 안내 끝인사 고침 (데모, 검수 요청)", "REVIEW", superAdmin,
                b -> b + "\n이용해 주셔서 감사합니다.");
        template(jdbc, templates, "DLV_DELIVERED", "LMS", "배송 완료 LMS에 반품 안내 더함 (데모, 반려)", "REJECT", superAdmin,
                b -> b + "\n반품은 배송 완료 7일 안에 고객센터로 접수해 주세요.");
        System.out.println("데모 상품: 검수 대기 사진 2장(MW26FWKN101), 수정 검수 1건(MW26FWJK104), 가격 요청 2건(결재 대기·컬러 특가 예약), 검토 예정일 지난 분류 1건(OUTER/JACKET), 기초 재고 2건(1건 정정), 등급 없음 예약 1건, 수동 등급 회원 1명, 알림 템플릿 사례 3개(작성 중·검수 요청·반려)");
    }

    /** 알림 템플릿 데모 (IM-721 A): 지금 쓰는 버전을 복사해 새 버전을 만들고, 단계(REVIEW, REJECT)까지 진행 */
    static void template(JdbcTemplate jdbc, NotificationTemplateService svc, String type, String channel, String reason, String step, long superAdmin,
                         java.util.function.UnaryOperator<String> body) {
        Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_TEMPLATE WHERE CHANGE_REASON_CN = ?", Integer.class, reason);
        if (done != null && done > 0) return;
        Map<String, Object> src = jdbc.queryForMap("SELECT NOTIFICATION_TEMPLATE_ID, BODY_CN FROM SYS_NOTIFICATION_TEMPLATE WHERE NOTIFICATION_TYPE_CD = ?"
                + " AND NOTIFICATION_CHANNEL_CD = ? AND USE_START_AT IS NOT NULL AND USE_END_AT IS NULL", type, channel);
        long md = 7;
        TemplateAdminRow t = ActorContext.callAs(Actor.admin(md), () -> svc.create(md, new NotificationTemplateService.Draft(null, null,
                ((Number) src.get("NOTIFICATION_TEMPLATE_ID")).longValue(), null, body.apply((String) src.get("BODY_CN")), null, null, reason)));
        if (step == null) return;
        TemplateAdminRow r = ActorContext.callAs(Actor.admin(md), () -> svc.requestReview(t.notificationTemplateId,
                new NotificationTemplateService.Expect(t.templateApprovalStatusCd, t.getUpdatedAt())));
        if ("REJECT".equals(step))
            ActorContext.callAs(Actor.admin(superAdmin), () -> svc.reject(r.notificationTemplateId, superAdmin,
                    "반품 기한 문구는 법정 안내 문구와 같게 고쳐 주세요 (데모)", new NotificationTemplateService.Expect(r.templateApprovalStatusCd, r.getUpdatedAt())));
    }

    /** 철회하지 않은 같은 제목의 데모 요청이 있으면 다시 만들지 않음 */
    static boolean hasDemo(JdbcTemplate jdbc, String title) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_TITLE_NM = ? AND REVOKED_AT IS NULL", Integer.class, title);
        return n != null && n > 0;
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
