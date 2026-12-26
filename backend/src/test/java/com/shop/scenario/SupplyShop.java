package com.shop.scenario;

import com.shop.sourcing.service.SourcingDailyCheckService;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 매입 쪽 앞 자료의 도우미 (27번). 한 달 정산 시험(S-9)이 부른다: 협력사와 계좌 → 발주 → 입고와 검수(원가와 매입 확정) → 지급.
 * 모두 관리자 API로 만들고 SQL로 넣지 않는다. SQL은 역할을 주는 것과 결과를 읽는 것뿐이다.
 * 하는 사람: 생산 담당 md.kim, 발주 결재와 재무 담당 qa.park, 물류 wh.ich, 지급 승인 admin.root.
 */
abstract class SupplyShop extends PickupShop {

    static final String BUYER = MD, CLERK = APPROVER, BOSS = ROOT;
    static final byte[] PDF = com.shop.EvidencePdfTestConfiguration.document();
    /** 미리 정해 둔 합성 계좌. 실제 은행의 계좌가 아니다 */
    static final String DEMO_ACCOUNT = "00000000101234";

    /** 시험 자료에 처음부터 있는 다른 협력사의 매입(니트 2차 7장, 11-26)은 지급에 담기지 않아 1월이면 기한을 넘긴다. 이 한 줄만 뺀다 */
    /** 시험 자료에 처음부터 있던 것: 기한 지난 매입 한 줄, 승인 기록 없이 넣은 계좌 셋, 원장 없이 넣은 운영자재 구매 예정 하나 */
    static final java.util.Set<String> SEED_VIOLATIONS = java.util.Set.of("PAYABLE_LEGAL_OVERDUE[\"SCM_PURCHASE_LEDGER:6\"]",
            "ACCOUNT_PROOF[\"SCM_SUPPLIER_BANK_ACCOUNT:1\",\"SCM_SUPPLIER_BANK_ACCOUNT:3\",\"SCM_SUPPLIER_BANK_ACCOUNT:4\"]", "SUPPLY_PURCHASE_QTY[\"INV_INBOUND_PLAN:4\"]");

    @Autowired SourcingDailyCheckService sourcingCheck;
    @Autowired com.shop.common.upload.EvidenceDocumentSanitizer diagnosticDocuments;

    /** 매입 확정까지 끝난 입고. 금액은 원장과 원가 표에 남은 값 */
    record Received(String orderNo, String receiptNo, long ledgerId, long ledgerAmt, long costAmt) {}

    void grantSupplyRoles() {
        for (long[] r : new long[][]{{7, 140}, {9, 141}, {9, 142}})
            jdbc.update("INSERT INTO SYS_ADMIN_USER_ROLE (ADMIN_USER_ID, ADMIN_ROLE_ID, VALID_FROM_AT, GRANTED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (?, ?, '2026-10-01', 1, 'ADMIN', '1', '2026-10-01')", r[0], r[1]);
    }

    /** 거래를 시작한 국내 협력사와, 등록·확인·승인을 세 사람이 마친 계좌 */
    long supplier(String name) {
        String cd = "S" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        JsonNode s = admin(BUYER, "POST", "/suppliers", Map.of("vendor", Map.of("vendorCd", cd, "vendorNm", name),
                "terms", Map.of("sewing", true, "productionCountryCd", "KR", "paymentTermCd", "RECEIPT_BASED", "paymentDayCnt", 30, "defaultProductionMethodCd", "FOB", "companySizeCd", "SME"),
                "contacts", List.of(Map.of("name", "한빛담당", "phone", "01012345678"))), 201);
        long id = s.get("externalVendorId").asLong();
        admin(BUYER, "POST", "/suppliers/" + id + "/trade-status", Map.of("rowVer", ver(s), "tradeStatusCd", "ACTIVE", "reason", "검토를 마침"), 200);

        JsonNode a = admin(CLERK, "POST", "/supplier-bank-accounts", Map.of("supplierVendorId", id, "currencyCd", "KRW", "bankCd", "002", "accountNumber", DEMO_ACCOUNT, "accountHolderNm", "시험 예금주",
                "accountHolderDifferenceReasonCn", "법인 이름이 상호와 다름", "changeRequestedAt", now().minusDays(1).toString(), "changeReasonCn", "첫 거래의 계좌 안내 메일"), 201);
        long acc = a.get("supplierBankAccountId").asLong();   // 등록과 확인의 답에는 행 버전이 없다
        String at = "/supplier-bank-accounts/" + acc;
        admin(BUYER, "POST", at + "/verify", Map.of("rowVer", accountVer(acc), "verification", Map.of("heardAccountNumber", DEMO_ACCOUNT, "verificationMethodCd", "PHONE", "verificationContactSourceCd", "CONTRACT",
                "contactNo", "02-1234-5678", "contactConfirmedAt", now().minusDays(60).toString(), "verificationResultCn", "재무 팀장과 통화함")), 200);
        admin(BOSS, "POST", at + "/approve", Map.of("rowVer", accountVer(acc)), 200);
        return id;
    }

    /** 결재까지 끝난 발주. 단가는 부가세를 뺀 원화 */
    String purchaseOrder(long supplierId, String style, long sku, int qty, long unitPrice, LocalDate due) {
        Map<String, Object> terms = Map.of("inspectionMethodCn", "도착 뒤 10일 안에 전수 검사", "paymentMethodCn", "검수 완료 뒤 30일 안에 계좌 이체",
                "deductions", List.of(Map.of("key", "DEFECT", "content", "불량 1장당 단가")), "priceLinkageCd", "NOT_LINKED_AGREED", "priceLinkageReasonCn", "단기 발주", "issueMethodCd", "EMAIL", "signMethodCd", "SEAL");
        JsonNode o = admin(BUYER, "POST", "/purchase-orders", Map.of("supplierVendorId", supplierId, "styleNo", style, "productionMethodCd", "FOB", "manufacturingCountryCd", "KR", "dueDt", due.toString(),
                "deliveryWarehouseId", 1, "lines", List.of(Map.of("skuId", sku, "orderQty", qty, "unitPriceAmt", unitPrice)), "terms", terms), 201);
        String no = o.get("purchaseOrderNo").asString(), at = "/purchase-orders/" + no;
        o = upload(BUYER, at + "/document", "file");
        o = admin(BUYER, "POST", at + "/submit", Map.of("rowVer", ver(o)), 200);
        o = admin(CLERK, "POST", at + "/confirm", Map.of("rowVer", ver(o)), 200);
        assertThat(o.get("purchaseOrderStatusCd").asString()).isEqualTo("CONFIRMED");
        return no;
    }

    /** 한 줄짜리 발주가 지금 도착해 모두 정상으로 검수된다. 검수가 끝나면 원가와 매입이 확정된다 */
    Received receive(String orderNo, int qty, String manufacturedYm) {
        long plan = jdbc.queryForObject("SELECT p.INBOUND_PLAN_ID FROM INV_INBOUND_PLAN p JOIN SCM_PURCHASE_ORDER_LINE l ON l.PURCHASE_ORDER_LINE_ID = p.PURCHASE_ORDER_LINE_ID"
                + " JOIN SCM_PURCHASE_ORDER o ON o.PURCHASE_ORDER_ID = l.PURCHASE_ORDER_ID WHERE o.PURCHASE_ORDER_NO = ?", Long.class, orderNo);
        JsonNode r = admin(WAREHOUSE, "POST", "/receipts", Map.of("warehouseId", 1, "inboundPlanIds", List.of(plan)), 201);
        String no = r.get("receiptNo").asString(), at = "/receipts/" + no;
        r = admin(WAREHOUSE, "POST", at + "/arrive", Map.of("rowVer", ver(r), "arrivedAt", now().minusMinutes(30).toString(), "arrivedBoxCnt", 1), 200);
        long line = r.get("lines").get(0).get("receiptLineId").asLong();
        r = admin(WAREHOUSE, "PUT", at + "/count", Map.of("rowVer", ver(r), "lines", List.of(Map.of("receiptLineId", line, "countedQty", qty))), 200);
        r = upload(WAREHOUSE, at + "/complete?rowVer=" + ver(r) + "&certificateIssuedAt=" + now().minusMinutes(10), "certificate");
        assertThat(r.get("applied").asBoolean()).isTrue();

        JsonNode i = admin(WAREHOUSE, "POST", at + "/inspections", Map.of(), 201);
        String iat = "/receipt-inspections/" + i.get("inspectionNo").asString();
        i = admin(WAREHOUSE, "PUT", iat, Map.of("rowVer", ver(i), "lines", List.of(Map.of("inboundPlanId", plan, "manufacturedYm", manufacturedYm, "normalQty", qty, "defectiveQty", 0))), 200);
        assertThat(admin(WAREHOUSE, "POST", iat + "/complete", Map.of("rowVer", ver(i)), 200).get("applied").asBoolean()).isTrue();
        upload(WAREHOUSE, at + "/inspection-notice?notifiedAt=" + now(), "file");   // 하도급 납품은 검수 결과를 10일 안에 알려야 한다. 빠뜨리면 매일 확인의 NOTICE_OVERDUE가 찾는다

        Map<String, Object> l = jdbc.queryForMap("SELECT PURCHASE_LEDGER_ID, KRW_AMT FROM SCM_PURCHASE_LEDGER WHERE RECEIPT_LINE_ID = ?", line);
        Map<String, Object> c = jdbc.queryForMap("SELECT COST_STATUS_CD, TOTAL_COST_AMT FROM SCM_RECEIPT_COST WHERE RECEIPT_LINE_ID = ?", line);
        assertThat(c.get("COST_STATUS_CD")).isEqualTo("CONFIRMED");
        return new Received(orderNo, no, num(l.get("PURCHASE_LEDGER_ID")), num(l.get("KRW_AMT")), num(c.get("TOTAL_COST_AMT")));
    }

    /** 세금계산서를 받아 지급을 요청한 데까지. 지급 번호를 돌려준다 */
    String requestPayment(long supplierId, List<Long> ledgerIds, long supply, LocalDate agreed, LocalDate billed) {
        JsonNode p = admin(CLERK, "POST", "/supplier-payments", Map.of("supplierVendorId", supplierId, "supplierPaymentTypeCd", "MONTHLY", "agreedPaymentDt", agreed.toString(),
                "purchaseLedgerIds", ledgerIds, "seenSupplyAmt", supply), 201);
        String no = p.get("supplierPaymentNo").asString(), at = "/supplier-payments/" + no;
        p = admin(CLERK, "POST", at + "/supplier-confirmation", Map.of("rowVer", ver(p), "evidence", Map.of("evidenceTypeCd", "TAX_INVOICE",
                "evidenceNo", UUID.randomUUID().toString().replace("-", "").substring(0, 24), "evidenceIssuedDt", billed.toString(), "vatAmt", supply / 10)), 200);
        admin(CLERK, "POST", at + "/request", Map.of("rowVer", ver(p)), 200);
        return no;
    }

    /** 요청하지 않은 사람이 승인하고, 은행에서 보낸 뒤 나간 것을 확인한다. 실제 송금은 없다 */
    JsonNode approveAndPay(String paymentNo) {
        String at = "/supplier-payments/" + paymentNo;
        JsonNode p = admin(BOSS, "GET", at, null, 200);
        p = admin(BOSS, "POST", at + "/approve", Map.of("rowVer", ver(p)), 200);
        p = admin(BOSS, "POST", at + "/transfer", Map.of("rowVer", ver(p)), 200);
        return upload(BOSS, at + "/transfer/paid?rowVer=" + ver(p) + "&checkedAtBank=true", "bankProof");
    }

    /** 발주와 매입의 매일 확인에서 걸린 규칙 */
    List<String> supplyViolations() {
        var run = sourcingCheck.dailyCheck();
        ok(run);
        List<String> found = new ArrayList<>();
        JsonNode checks = JSON.readTree(jdbc.queryForObject("SELECT RESULT_SUMMARY_JSON FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", String.class, run.batchRunId)).get("checks");
        assertThat(checks).isNotEmpty();
        checks.forEach(c -> { if (c.get("violations").asLong() > 0 && !SEED_VIOLATIONS.contains(c.get("rule").asString() + c.get("rows"))) found.add(c.toString()); });
        return found;
    }

    java.time.LocalDateTime now() { return java.time.LocalDateTime.ofInstant(clock.instant(), KST); }

    long accountVer(long id) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_SUPPLIER_BANK_ACCOUNT WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", Long.class, id); }

    static long ver(JsonNode v) { return v.get("rowVer").asLong(); }

    static long num(Object v) { return ((Number) v).longValue(); }

    /** PDF 한 개를 올린다 */
    JsonNode upload(String loginId, String path, String part) {
        AdminSession s = sessions.get(loginId);
        if (s == null || !clock.instant().isBefore(s.until())) sessions.put(loginId, s = login(loginId));
        String b = "----" + UUID.randomUUID();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(("--" + b + "\r\nContent-Disposition: form-data; name=\"" + part + "\"; filename=\"a.pdf\"\r\nContent-Type: application/pdf\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.writeBytes(PDF);
        out.writeBytes(("\r\n--" + b + "--\r\n").getBytes(StandardCharsets.UTF_8));
        // C34-053: 정상 PDF의 기존 200 기대값을 유지하고, 실패 원인 관측만 추가한다. 재시도하지 않는다.
        long started = System.nanoTime();
        try {
            return send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/admin" + path)).header("Content-Type", "multipart/form-data; boundary=" + b).header("Cookie", s.cookie())
                    .header("X-CSRF-Token", s.csrf()).POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())), 200).body();
        } catch (AssertionError | RuntimeException failure) {
            org.slf4j.LoggerFactory.getLogger(SupplyShop.class).warn(
                    "PDF_DIAG upload_failed elapsed_ms={} fixture_sha256={}",
                    (System.nanoTime() - started) / 1_000_000,
                    com.shop.EvidencePdfTestConfiguration.fingerprint(PDF));
            try { com.shop.EvidencePdfTestConfiguration.diagnoseFailure(diagnosticDocuments); }
            catch (RuntimeException | LinkageError diagnosticFailure) {
                failure.addSuppressed(diagnosticFailure);
            }
            throw failure;
        }
    }
}
