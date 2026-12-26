package com.shop.scenario;

import com.shop.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 배송 사고 배상의 승인 흐름 (4번): 배달된 박스의 연착 사고 → 청구 → 증빙을 붙여 승인 요청 → 다른 관리자의 승인 → 사고에 저장. 모두 실제 서버에 HTTP로 부른다.
 * 금액 규칙 하나하나는 AccidentAndBasisTest(16번)가 본다. 여기서는 권한, 파일, 화면이 읽는 값이 이어지는지와, 고객의 돈과 재고가 끝까지 그대로인지를 본다.
 * 물류 담당(wh.ich)은 요청만, 최고 관리자(admin.root)만 승인 권한이 있다 (DC-281 A). 최고 관리자도 자기가 요청한 것은 승인하지 못한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("testdata")
@Import({com.shop.fixtures.DomainEvidenceConfiguration.class, TestcontainersConfiguration.class, Phase2Shop.Clocks.class})
@TestPropertySource(properties = "shop.admin.cookie-secure=false")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DirtiesContext
class AccidentApprovalScenarioTest extends Phase2Shop {

    // 근거: C34-041·C34-049 — 정상 증빙은 공용 정제 고정점 자료로 올리고 재조회 바이트를 비교한다.
    static final byte[] PDF = com.shop.fixtures.DomainEvidenceConfiguration.document();
    static final String LOWER = "CLAIM_AMOUNT_REDUCTION";

    @Test
    @Order(1)
    @DisplayName("청구 50,000원을 30,000원으로: 바로는 못 낮추고, 요청한 최고 관리자는 스스로 승인하지 못하며, 다른 관리자가 승인해야 바뀐다. 덜 받고 끝내기와 배상금 돌려주기도 같은 길로 간다. 고객의 돈과 재고는 그대로다")
    void approvedByAnother() throws Exception {
        Member m = join();
        Placed o = bought(m, 7, 1);
        long id = claimed(o, day(10, 10, 0), 50_000);
        assertThat(admin(WAREHOUSE, "PUT", at(id, "/claim"), Map.of("amount", 30_000, "rowVersion", ver(id)), 409).get("code").asString()).isEqualTo("ACCIDENT_APPROVAL_REQUIRED");

        long before = waiting(), mineBefore = listed("statusCd=PENDING&decidable=true").get("totalCnt").asLong();   // 시험 자료에 이미 기다리는 요청이 있을 수 있다
        // 증빙이 없거나 PDF·사진이 아니면 받지 않고, 요청도 남지 않는다
        ask(WAREHOUSE, id, body(id, LOWER, 30_000, null), List.of(), 400);
        ask(WAREHOUSE, id, body(id, LOWER, 30_000, null), List.of("<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8)), 400);
        assertThat(waiting()).isEqualTo(before);

        // 최고 관리자가 요청하면 스스로 승인하거나 반려하지 못하고, 거둘 수만 있다
        long own = ask(ROOT, id, body(id, LOWER, 30_000, null), List.of(PDF), 201).get("approvalRequestId").asLong();
        assertThat(decide(ROOT, own, "approve", 409).get("code").asString()).isEqualTo("ACCIDENT_STATE_CONFLICT");
        decide(ROOT, own, "reject", 409);
        assertThat(decide(WAREHOUSE, own, "approve", 403).get("code").asString()).isEqualTo("ADMIN_PERMISSION_DENIED");
        decide(WAREHOUSE, own, "withdraw", 409);
        assertThat(file(WAREHOUSE, own, 1).statusCode()).as("요청하지도 승인하지도 않는 사람의 증빙 열기").isEqualTo(403);
        ask(WAREHOUSE, id, body(id, LOWER, 20_000, null), List.of(PDF), 409);   // 기다리는 요청은 하나
        assertThat(decide(ROOT, own, "withdraw", 200).get("statusCd").asString()).isEqualTo("WITHDRAWN");
        amountIs(id, "COMPENSATION_CLAIMED", 50_000);

        // 물류 담당이 요청. 같은 키로 두 번 보내도 요청은 하나다
        Map<String, Object> once = body(id, LOWER, 30_000, null);
        byte[] png = png();
        long q = ask(WAREHOUSE, id, once, List.of(PDF, png), 201).get("approvalRequestId").asLong();
        assertThat(ask(WAREHOUSE, id, once, List.of(PDF, png), 201).get("approvalRequestId").asLong()).isEqualTo(q);
        assertThat(waiting()).isEqualTo(before + 1);
        JsonNode mine = listed("statusCd=PENDING&decidable=true");
        assertThat(mine.get("totalCnt").asLong()).isEqualTo(mineBefore + 1);
        assertThat(row(mine, q).get("STALE_YN").asString()).isEqualTo("N");
        assertThat(admin(WAREHOUSE, "GET", "/accident-approvals?statusCd=PENDING&decidable=true", null, 200).get("totalCnt").asLong()).as("승인할 수 있는 것").isZero();
        JsonNode d = admin(ROOT, "GET", "/accident-approvals/" + q, null, 200);
        assertThat(d.get("evidence")).hasSize(2);
        assertThat(d.at("/actions/APPROVE").isNull()).isTrue();
        assertThat(d.at("/actions/WITHDRAW").isNull()).isFalse();
        assertThat(d.toString()).as("파일 주소는 응답에 없다").doesNotContain("sha256").doesNotContain("accident-approvals/");

        // 근거: C34-049 — 정제된 증빙을 다시 읽어 같은 바이트인지 확인하고 접근 제한도 확인한다
        HttpResponse<byte[]> f = file(ROOT, q, 1);
        assertThat(f.statusCode()).isEqualTo(200);
        assertThat(f.body()).isEqualTo(PDF);
        assertThat(f.headers().firstValue("Content-Type")).hasValue("application/pdf");
        assertThat(f.headers().firstValue("Cache-Control").orElse("")).contains("no-store");
        assertThat(f.headers().firstValue("Content-Disposition").orElse("")).startsWith("attachment");
        // 근거: PM-412 A·PM-418 A — PNG도 저장 전에 정제 JPEG로 바뀌며 요청한 본인이 다시 읽는다.
        assertThat(file(WAREHOUSE, q, 2).body()).as("요청한 본인의 정제 사진").isEqualTo(new com.shop.common.photo.PhotoSanitizer().sanitize(png).jpeg());
        assertThat(file(ROOT, q, 3).statusCode()).isEqualTo(404);
        assertThat(file(null, q, 1).statusCode()).isEqualTo(401);
        String path = JSON.readTree(jdbc.queryForObject("SELECT EVIDENCE_JSON FROM DLV_ACCIDENT_APPROVAL_REQUEST WHERE ACCIDENT_APPROVAL_REQUEST_ID = ?", String.class, q)).get(0).get("path").asString();
        assertThat(bytes(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/media/" + path))).statusCode()).as("공개 사진 주소로 열리지 않음").isIn(401, 403, 404);

        amountIs(id, "COMPENSATION_CLAIMED", 50_000);   // 승인 전
        assertThat(decide(ROOT, q, "approve", 200).get("statusCd").asString()).isEqualTo("APPROVED");
        amountIs(id, "COMPENSATION_CLAIMED", 30_000);
        decide(ROOT, q, "approve", 409);   // 두 번 눌러도 한 번
        assertThat(history(id, "REDUCTION_APPROVED")).isEqualTo(1);
        assertThat(waiting()).isEqualTo(before);

        // 낮춘 30,000원을 다 받아도 처음 청구한 50,000원보다 적으므로 끝내려면 승인이 필요하다
        clock.set(day(11, 10, 0));
        admin(WAREHOUSE, "POST", at(id, "/decision"), Map.of("decisionCd", "APPROVED_FULL", "approvedAmt", 30_000, "at", now(), "rowVersion", ver(id)), 200);
        admin(WAREHOUSE, "PUT", at(id, "/received"), Map.of("totalAmt", 30_000, "at", now(), "rowVersion", ver(id)), 200);
        assertThat(admin(WAREHOUSE, "POST", at(id, "/close"), Map.of("reasonCd", "SETTLEMENT_CONFIRMED", "reasonDesc", "다 받음", "rowVersion", ver(id)), 409).get("code").asString()).isEqualTo("ACCIDENT_APPROVAL_REQUIRED");
        long end = ask(WAREHOUSE, id, body(id, "REDUCED_SETTLEMENT", 30_000, "SETTLEMENT_CONFIRMED"), List.of(PDF), 201).get("approvalRequestId").asLong();
        assertThat(decide(ROOT, end, "approve", 200).get("statusCd").asString()).isEqualTo("APPROVED");
        amountIs(id, "CLOSED", 30_000);

        // 끝난 뒤 배상금 일부를 돌려주기로 한다. 받은 금액은 그대로이고 돌려줄 합계만 는다
        Map<String, Object> back = body(id, "COMPENSATION_REPAYMENT", 10_000, null);
        back.put("recoveredDt", "2026-12-11");
        back.put("recoveredItemCondition", "포장 그대로");
        long repay = ask(WAREHOUSE, id, back, List.of(PDF), 201).get("approvalRequestId").asLong();
        assertThat(repaid(id)).isZero();
        assertThat(decide(ROOT, repay, "approve", 200).get("statusCd").asString()).isEqualTo("APPROVED");
        assertThat(repaid(id)).isEqualTo(10_000);
        assertThat(count("SELECT COMPENSATION_RECEIVED_AMT FROM DLV_WAYBILL_ACCIDENT WHERE WAYBILL_ACCIDENT_ID = ?", id)).isEqualTo(30_000);

        moneyIs(o, o.amount(), 0);
        stockIs(0, 0);
        statusIs(m, o, null, "DELIVERED");
    }

    @Test
    @Order(2)
    @DisplayName("요청한 뒤 청구액이 바뀌면: 목록에 표시되고, 승인을 눌러도 200에 INVALIDATED로 끝나 금액이 바뀌지 않는다. 다시 요청하면 승인된다. 반려는 까닭이 있어야 한다")
    void invalidated() throws Exception {
        Member m = join();
        Placed o = bought(m, 14, 1);
        long id = claimed(o, day(17, 10, 0), 50_000);
        long old = ask(WAREHOUSE, id, body(id, LOWER, 20_000, null), List.of(PDF), 201).get("approvalRequestId").asLong();
        admin(WAREHOUSE, "PUT", at(id, "/claim"), Map.of("amount", 60_000, "rowVersion", ver(id)), 200);   // 올리는 것은 승인이 필요 없다
        assertThat(row(listed("statusCd=PENDING"), old).get("STALE_YN").asString()).isEqualTo("Y");
        JsonNode r = decide(ROOT, old, "approve", 200);
        assertThat(r.get("statusCd").asString()).isEqualTo("INVALIDATED");
        assertThat(r.get("reason").asString()).isNotBlank();
        amountIs(id, "COMPENSATION_CLAIMED", 60_000);
        assertThat(history(id, "REDUCTION_APPROVED")).isZero();
        decide(ROOT, old, "approve", 409);

        long no = ask(WAREHOUSE, id, body(id, LOWER, 20_000, null), List.of(PDF), 201).get("approvalRequestId").asLong();
        admin(ROOT, "POST", "/accident-approvals/" + no + "/reject", Map.of("rowVersion", approvalVer(no)), 400);
        assertThat(decide(ROOT, no, "reject", 200).get("statusCd").asString()).isEqualTo("REJECTED");
        amountIs(id, "COMPENSATION_CLAIMED", 60_000);

        long again = ask(WAREHOUSE, id, body(id, LOWER, 40_000, null), List.of(PDF), 201).get("approvalRequestId").asLong();
        assertThat(decide(ROOT, again, "approve", 200).get("statusCd").asString()).isEqualTo("APPROVED");
        amountIs(id, "COMPENSATION_CLAIMED", 40_000);
        moneyIs(o, o.amount(), 0);
        stockIs(0, 0);
    }

    @Test
    @Order(3)
    @DisplayName("매일 검증과 재고 대사: 두 흐름을 마친 DB에 위반 0건")
    void dailyChecks() {
        clock.set(day(26, 2, 0));
        ok(confirmBatch.autoConfirm());
        assertThat(violations(LocalDate.of(2026, 12, 27))).isEmpty();
    }

    // ================================================================ 사고

    /** 배달된 박스를 연착으로 등록해 택배사에 알리고, 접수 확인 뒤 청구한다 */
    long claimed(Placed o, LocalDateTime when, long amount) {
        long box = jdbc.queryForObject("SELECT w.SHIPMENT_WAYBILL_ID FROM DLV_SHIPMENT_WAYBILL_ITEM w JOIN DLV_SHIPMENT_REQUEST_ITEM i ON i.SHIPMENT_REQUEST_ITEM_ID = w.SHIPMENT_REQUEST_ITEM_ID"
                + " WHERE i.ORDER_ITEM_ID = ?", Long.class, o.itemId());
        clock.set(when);
        Map<String, Object> b = new HashMap<>(Map.of("waybillId", box, "type", "DELAY", "detection", "CUSTOMER_REPORT", "detectedAt", now(), "description", "약속한 날보다 늦음", "pastChecked", false));
        b.put("responsibleAdminId", ADMIN_IDS.get(WAREHOUSE));
        b.put("nextFollowupAt", when.plusDays(1).toString());
        long id = admin(WAREHOUSE, "POST", "/accidents/shipment", b, 201).get("accidentId").asLong();
        admin(WAREHOUSE, "POST", at(id, "/notification"), Map.of("at", now(), "rowVersion", ver(id)), 200);
        admin(WAREHOUSE, "POST", at(id, "/acceptance"), Map.of("caseNo", "CASE-" + id, "at", now(), "rowVersion", ver(id)), 200);
        admin(WAREHOUSE, "POST", at(id, "/claim"), Map.of("amount", amount, "at", now(), "rowVersion", ver(id)), 200);
        amountIs(id, "COMPENSATION_CLAIMED", amount);
        return id;
    }

    static String at(long id, String work) { return "/accidents/shipment/" + id + work; }

    String now() { return LocalDateTime.now(clock).toString(); }

    long ver(long id) { return count("SELECT ROW_VER FROM DLV_WAYBILL_ACCIDENT WHERE WAYBILL_ACCIDENT_ID = ?", id); }

    void amountIs(long id, String status, long amount) {
        Map<String, Object> a = jdbc.queryForMap("SELECT ACCIDENT_STATUS_CD, COMPENSATION_CLAIM_AMT FROM DLV_WAYBILL_ACCIDENT WHERE WAYBILL_ACCIDENT_ID = ?", id);
        assertThat(a.get("ACCIDENT_STATUS_CD")).isEqualTo(status);
        assertThat(((Number) a.get("COMPENSATION_CLAIM_AMT")).longValue()).as("청구액").isEqualTo(amount);
    }

    long history(long id, String reason) {
        return count("SELECT COUNT(*) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'DLV_WAYBILL_ACCIDENT' AND TARGET_ROW_ID = ? AND STATUS_CHANGE_REASON_CD = ?", id, reason);
    }

    // ================================================================ 승인 요청

    Map<String, Object> body(long id, String type, long amount, String closeReason) {
        Map<String, Object> b = new HashMap<>(Map.of("typeCd", type, "amount", amount, "reason", "택배사와 합의함", "requestKey", UUID.randomUUID().toString(), "rowVersion", ver(id)));
        if (closeReason != null) b.put("closeReasonCd", closeReason);
        return b;
    }

    long waiting() { return admin(WAREHOUSE, "GET", "/accident-approvals/pending-count", null, 200).get("pendingCnt").asLong(); }

    JsonNode listed(String query) { return admin(ROOT, "GET", "/accident-approvals?size=100&" + query, null, 200); }

    static JsonNode row(JsonNode page, long q) {
        for (JsonNode r : page.get("items")) if (r.get("ACCIDENT_APPROVAL_REQUEST_ID").asLong() == q) return r;
        throw new AssertionError("목록에 요청이 없음 " + q);
    }

    long approvalVer(long q) { return admin(ROOT, "GET", "/accident-approvals/" + q, null, 200).at("/request/ROW_VER").asLong(); }

    long repaid(long id) { return admin(WAREHOUSE, "GET", at(id, ""), null, 200).at("/approvals/repaidAmt").asLong(); }

    JsonNode decide(String who, long q, String work, int status) {
        return admin(who, "POST", "/accident-approvals/" + q + "/" + work, Map.of("reason", "합의서를 확인함", "rowVersion", approvalVer(q)), status);
    }

    /** 화면처럼 요청 JSON과 파일을 한 번에 보낸다 */
    JsonNode ask(String who, long id, Map<String, Object> request, List<byte[]> files, int status) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        part(b, "name=\"request\"", "application/json", JSON.writeValueAsBytes(request));
        for (byte[] f : files) part(b, "name=\"files\"; filename=\"proof\"", "application/octet-stream", f);
        b.write("--b0--\r\n".getBytes(StandardCharsets.US_ASCII));
        return send(signed(who, HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/admin" + at(id, "/approval-requests")))
                .header("Content-Type", "multipart/form-data; boundary=b0").POST(HttpRequest.BodyPublishers.ofByteArray(b.toByteArray()))), status).body();
    }

    private static void part(ByteArrayOutputStream b, String name, String type, byte[] body) throws Exception {
        b.write(("--b0\r\nContent-Disposition: form-data; " + name + "\r\nContent-Type: " + type + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        b.write(body);
        b.write("\r\n".getBytes(StandardCharsets.US_ASCII));
    }

    /** who가 NULL이면 로그인하지 않고 연다 */
    HttpResponse<byte[]> file(String who, long q, int n) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/admin/accident-approvals/" + q + "/evidence/" + n));
        return bytes(who == null ? b : signed(who, b));
    }

    HttpResponse<byte[]> bytes(HttpRequest.Builder b) throws Exception { return http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray()); }

    HttpRequest.Builder signed(String who, HttpRequest.Builder b) {
        admin(who, "GET", "/accident-approvals/pending-count", null, 200);   // 로그인이 끝났으면 다시 한다
        AdminSession s = sessions.get(who);
        return b.header("Cookie", s.cookie()).header("X-CSRF-Token", s.csrf());
    }

    static byte[] png() throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", b);
        return b.toByteArray();
    }
}
