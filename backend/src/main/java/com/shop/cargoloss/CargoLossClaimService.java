package com.shop.cargoloss;

import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.importing.domain.CargoShipmentItemRow;
import com.shop.importing.mapper.CargoShipmentMapper;
import com.shop.importing.service.ExchangeRateService;
import com.shop.payable.service.SupplierRefundService;
import com.shop.sourcing.service.SourcingFiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 해외 운송에서 잃은 물건의 보험금, 관세 환급, 운송사 배상 청구 (WC-453 A, WC-456 A).
 * <p>지금 여는 것은 작성 → 승인 요청 → 승인 → 청구함 → 답 받음, 그리고 청구 전의 취소다. 돈이 움직이지 않는 단계다.
 * 입금과 "덜 받고 종결"은 손실·조정 원장을 쓰는 정산 서버 뒤에 연다. 그때까지 상품 내역의 adjustmentLedgerId는 비어 있다.
 * <ul>
 *   <li>요청한 사람은 승인하지 못한다. 요청한 뒤에는 고치지 못하고, 고치려면 돌려보내 다시 요청하고 다시 승인받는다.</li>
 *   <li>청구한 뒤의 취소는 돈을 포기하는 일이라 여기서 받지 않는다. 덜 받고 종결(다른 관리자의 승인)로만 끝낸다.</li>
 *   <li>같은 손실을 두 번 청구하지 못한다: 선적 행을 잠근 뒤 살아 있는 청구를 다시 읽고, 같은 선적 상품을 같은 유형으로 이미 청구했으면 거절한다.
 *       보험금과 관세 환급처럼 유형이 다르면 함께 청구할 수 있다. 화면은 같은 배의 다른 청구를 함께 보인다.</li>
 * </ul>
 * 잠금: 청구 번호의 이름 → 선적 → 청구.
 */
@Service
@Transactional
public class CargoLossClaimService {

    private static final String TABLE = "SCM_CARGO_LOSS_CLAIM";
    private static final Map<String, String> COUNTERPARTY = Map.of("INSURANCE", "CARGO_INSURER", "DUTY_REFUND", "CUSTOMS_BROKER", "CARRIER_COMPENSATION", "FORWARDER");
    private static final Set<String> STATUSES = Set.of("DRAFT", "SUBMITTED", "DECIDED", "PARTIALLY_RECEIVED", "RECEIVED", "OVER_RECEIVED", "CLOSED_SHORT", "CANCELED");
    private static final Set<String> EVIDENCE = Set.of("LOSS_REPORT", "INSURANCE_POLICY", "TRANSPORT_DOCUMENT", "CUSTOMS_DOCUMENT", "DECISION", "OTHER");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final CargoLossClaimMapper mapper;
    private final CargoShipmentMapper shipments;
    private final ExchangeRateService rates;
    private final SourcingFiles files;
    private final StatusHistory history;
    private final NamedLock names;
    private final Clock clock;

    public CargoLossClaimService(CargoLossClaimMapper mapper, CargoShipmentMapper shipments, ExchangeRateService rates, SourcingFiles files, StatusHistory history, NamedLock names, Clock clock) {
        this.mapper = mapper;
        this.shipments = shipments;
        this.rates = rates;
        this.files = files;
        this.history = history;
        this.names = names;
        this.clock = clock;
    }

    public record Item(Long cargoShipmentItemId, Integer lostQty, BigDecimal claimForeignAmt) {}

    /** claimDueBasis: 기한의 근거(약관 조항, 계약, 법령). 기간을 서버가 계산하지 않고 사람이 확인해 적는다 */
    public record Form(Long cargoShipmentId, String lossClaimTypeCd, Long counterpartyVendorId, LocalDate lossConfirmedDt, String currencyCd, LocalDate claimDueDt, String claimDueBasis, Long responsibleAdminUserId, List<Item> items) {}

    public String create(Form f) {
        LocalDateTime now = now();
        if (f.lossClaimTypeCd() == null || !COUNTERPARTY.containsKey(f.lossClaimTypeCd())) throw invalid("보험금, 관세 환급, 운송사 배상 가운데 고르세요.");
        if (f.cargoShipmentId() == null) throw invalid("물건을 잃은 선적을 고르세요.");
        String prefix = "LC" + now.format(DateTimeFormatter.ofPattern("yyMM")) + "-";
        names.lock(List.of("cargo-loss-no:" + prefix));
        CargoLossClaimRow c = new CargoLossClaimRow();
        c.cargoShipmentId = f.cargoShipmentId();
        c.lossClaimTypeCd = f.lossClaimTypeCd();
        c.lossClaimStatusCd = "DRAFT";
        fill(c, f, 0, now);
        String last = mapper.findLastNo(prefix);
        c.cargoLossClaimNo = prefix + "%04d".formatted(last == null ? 1 : Integer.parseInt(last.substring(last.length() - 4)) + 1);
        mapper.insert(c);
        history.record(TABLE, c.cargoLossClaimId, "LOSS_CLAIM_STATUS_CD", null, "DRAFT", null, now);
        return c.cargoLossClaimNo;
    }

    /** 승인을 요청하기 전에만 고친다. 선적과 유형은 바꾸지 않는다: 잘못 골랐으면 취소하고 새로 쓴다 */
    public void change(String no, long rowVer, Form f) {
        CargoLossClaimRow c = lock(no, rowVer, "DRAFT");
        requireNotRequested(c);
        fill(c, f, c.cargoLossClaimId, now());
        update(c);
    }

    private void fill(CargoLossClaimRow c, Form f, long selfId, LocalDateTime now) {
        LocalDate today = now.toLocalDate();
        var ship = shipments.lockCargoShipment(c.cargoShipmentId);   // 출항한 배만 등록되므로 출항 일시는 늘 있다
        if (ship == null) throw new BusinessException(ErrorCode.CARGO_SHIPMENT_NOT_FOUND, "선적이 없습니다.");
        if (f.counterpartyVendorId() == null || !COUNTERPARTY.get(c.lossClaimTypeCd).equals(shipments.findVendorType(f.counterpartyVendorId())))
            throw invalid("청구 상대가 틀렸습니다. 보험금은 화물 보험사, 관세 환급은 관세사, 운송사 배상은 포워더입니다.");
        if (f.lossConfirmedDt() == null || f.lossConfirmedDt().isAfter(today)) throw invalid("손실을 확인한 날은 오늘까지여야 합니다.");
        if (f.lossConfirmedDt().isBefore(ship.departedAt.toLocalDate())) throw invalid("손실을 확인한 날은 배가 떠난 날(" + ship.departedAt.toLocalDate() + ")부터여야 합니다.");
        if (f.claimDueDt() == null || f.claimDueDt().isBefore(f.lossConfirmedDt())) throw invalid("청구 기한은 손실을 확인한 날부터여야 합니다.");
        if (f.responsibleAdminUserId() == null || !mapper.canBeResponsible(f.responsibleAdminUserId())) throw invalid("담당자는 지금 쓰는 관리자 계정이어야 합니다.");
        c.currencyCd = f.currencyCd() == null ? "KRW" : f.currencyCd();
        if (!"KRW".equals(c.currencyCd) && !ExchangeRateService.CURRENCIES.contains(c.currencyCd)) throw invalid("통화는 KRW, USD, CNY, VND, EUR, JPY입니다.");
        if (f.items() == null || f.items().isEmpty()) throw invalid("잃은 상품을 적어 주세요.");
        Map<Long, CargoShipmentItemRow> on = new TreeMap<>();
        for (CargoShipmentItemRow i : shipments.lockItems(c.cargoShipmentId)) on.put(i.cargoShipmentItemId, i);
        ArrayNode items = JSON.createArrayNode();
        BigDecimal sum = BigDecimal.ZERO;
        for (Item i : f.items()) {
            CargoShipmentItemRow at = i.cargoShipmentItemId() == null ? null : on.remove(i.cargoShipmentItemId());
            if (at == null) throw invalid("이 배에 실은 상품이 아니거나 두 번 적었습니다: " + i.cargoShipmentItemId());
            String same = mapper.findLiveClaimNo(c.cargoShipmentId, c.lossClaimTypeCd, at.cargoShipmentItemId, selfId);
            if (same != null) throw new BusinessException(ErrorCode.CARGO_LOSS_CLAIM_STATE_CONFLICT, "이 상품은 같은 유형으로 이미 청구했습니다: " + same, Map.of("cargoLossClaimNo", same));
            if (i.lostQty() == null || i.lostQty() < 1 || i.lostQty() > at.shippedQty) throw new BusinessException(ErrorCode.CARGO_LOSS_CLAIM_INPUT_INVALID, "청구할 수 있는 수량은 실은 " + at.shippedQty + "개까지입니다.", Map.of("availableQty", at.shippedQty));
            BigDecimal amt = i.claimForeignAmt();
            if (amt == null || amt.signum() <= 0 || amt.stripTrailingZeros().scale() > ("KRW".equals(c.currencyCd) ? 0 : ExchangeRateService.digits(c.currencyCd)) || amt.compareTo(new BigDecimal("100000000000")) > 0) throw invalid("상품마다 청구할 금액을 바르게 적어 주세요.");
            items.addObject().put("cargoShipmentItemId", at.cargoShipmentItemId).put("lostQty", i.lostQty()).put("claimForeignAmt", amt).putNull("adjustmentLedgerId");
            sum = sum.add(amt);
        }
        c.counterpartyVendorId = f.counterpartyVendorId();
        c.lossConfirmedDt = f.lossConfirmedDt();
        c.claimDueDt = f.claimDueDt();
        c.claimDueBasisCn = text(f.claimDueBasis(), 167, "기한의 근거");
        c.responsibleAdminUserId = f.responsibleAdminUserId();
        c.lossItemJson = JSON.writeValueAsString(items);
        c.claimForeignAmt = sum;
        won(c, today);
    }

    /** 청구액의 원화. 청구한 날의 환율로 다시 센다 */
    private void won(CargoLossClaimRow c, LocalDate dt) {
        boolean krw = "KRW".equals(c.currencyCd);
        c.claimExchangeRateVal = krw ? null : rates.base(c.currencyCd, dt).perUnit();
        c.claimKrwAmt = krw ? c.claimForeignAmt : ExchangeRateService.krw(c.claimForeignAmt, c.claimExchangeRateVal);
    }

    /** 증빙은 더하기만 한다. 끝난 청구에는 더하지 않는다 */
    public int addEvidence(long me, String no, long rowVer, String kind, byte[] pdf) {
        if (kind == null || !EVIDENCE.contains(kind)) throw invalid("증빙의 종류를 고르세요.");
        CargoLossClaimRow c = lock(no, rowVer, "DRAFT", "SUBMITTED", "DECIDED");
        if ("DRAFT".equals(c.lossClaimStatusCd)) requireNotRequested(c);   // 승인자가 본 것과 달라지지 않게
        SourcingFiles.Stored s = files.putPdf("cargo-loss-claims", pdf);
        ArrayNode all = evidence(c.evidenceJson);
        all.addObject().put("kind", kind).put("fileRef", s.path()).put("sha256", HexFormat.of().formatHex(s.sha256())).put("uploadedBy", me).put("uploadedAt", now().truncatedTo(ChronoUnit.SECONDS).toString());
        c.evidenceJson = JSON.writeValueAsString(all);
        update(c);
        return all.size();
    }

    public void request(long me, String no, long rowVer) {
        CargoLossClaimRow c = lock(no, rowVer, "DRAFT");
        requireNotRequested(c);
        if (evidence(c.evidenceJson).isEmpty()) throw conflict("증빙을 하나 이상 올린 뒤에 요청하세요.");
        c.requestedByAdminUserId = me;
        c.requestedAt = now();
        update(c);
        note(c, "승인 요청 (관리자 " + me + ")");
    }

    /** 요청자가 거두거나 승인자가 돌려보낸다. 다시 고칠 수 있고, 요청과 승인을 처음부터 다시 받는다 */
    public void sendBack(long me, String no, long rowVer, String reason, boolean own) {
        String why = text(reason, 140, "돌려보내는 까닭");
        CargoLossClaimRow c = lock(no, rowVer, "DRAFT");
        if (c.requestedAt == null) throw conflict("승인을 요청하지 않은 청구입니다.");
        if (own && c.requestedByAdminUserId != me) throw conflict("요청한 사람만 거둘 수 있습니다.");
        c.requestedByAdminUserId = c.approvedByAdminUserId = null;
        c.requestedAt = c.approvedAt = null;
        update(c);
        note(c, (own ? "요청 거둠" : "반려") + " (관리자 " + me + "): " + why);
    }

    public void approve(long me, String no, long rowVer) {
        CargoLossClaimRow c = lock(no, rowVer, "DRAFT");
        if (c.requestedAt == null) throw conflict("승인을 요청하지 않은 청구입니다.");
        if (c.approvedAt != null) throw conflict("이미 승인한 청구입니다.");
        if (c.requestedByAdminUserId == me) throw conflict("요청한 사람은 승인할 수 없습니다.");
        c.approvedByAdminUserId = me;
        c.approvedAt = now();
        update(c);
        note(c, "승인 (관리자 " + me + ")");
    }

    /** 상대에게 낸 것을 적는다. 이 서버가 실제로 보내지는 않는다 */
    public void submit(String no, long rowVer, LocalDate submittedDt, String counterpartyClaimNo) {
        CargoLossClaimRow c = lock(no, rowVer, "DRAFT");
        LocalDateTime now = now();
        if (c.approvedAt == null) throw conflict("승인을 받은 뒤에 청구할 수 있습니다.");
        if (submittedDt == null || submittedDt.isAfter(now.toLocalDate()) || submittedDt.isBefore(c.approvedAt.toLocalDate())) throw invalid("청구한 날은 승인한 날부터 오늘까지여야 합니다.");
        c.submittedDt = submittedDt;
        c.counterpartyClaimNo = counterpartyClaimNo == null || counterpartyClaimNo.isBlank() ? null : text(counterpartyClaimNo, 50, "상대의 접수 번호");
        won(c, submittedDt);
        move(c, "SUBMITTED", submittedDt.isAfter(c.claimDueDt) ? "기한(" + c.claimDueDt + ")을 넘겨 청구" : null, now);
    }

    /** 상대의 답. 청구액보다 적으면 까닭이 있어야 한다. 돈을 받기 전에 답이 바뀌면 다시 적고 앞의 답은 이력에 남는다 */
    public void decide(String no, long rowVer, BigDecimal acceptedAmt, LocalDate decidedDt, String reason, String counterpartyClaimNo) {
        CargoLossClaimRow c = lock(no, rowVer, "SUBMITTED", "DECIDED");
        LocalDateTime now = now();
        if (decidedDt == null || decidedDt.isBefore(c.submittedDt) || decidedDt.isAfter(now.toLocalDate())) throw invalid("답을 받은 날은 청구한 날부터 오늘까지여야 합니다.");
        if (acceptedAmt == null || acceptedAmt.signum() < 0 || acceptedAmt.stripTrailingZeros().scale() > ("KRW".equals(c.currencyCd) ? 0 : ExchangeRateService.digits(c.currencyCd))) throw invalid("인정한 금액이 틀렸습니다.");
        if (acceptedAmt.compareTo(c.claimForeignAmt) < 0 && (reason == null || reason.isBlank())) throw invalid("청구액보다 적게 인정한 까닭을 적어 주세요.");
        if (acceptedAmt.compareTo(c.claimForeignAmt) > 0) {   // 상대가 더 인정한 것이면 증빙을 더하고 올린다 (확정_운송손실청구.md 2장)
            boolean answered = false;
            for (JsonNode n : evidence(c.evidenceJson)) answered |= "DECISION".equals(n.get("kind").asString());
            if (!answered || reason == null || reason.isBlank()) throw invalid("청구액보다 많이 인정받았으면 까닭과 상대의 답(증빙)이 모두 있어야 합니다. 금액의 자릿수도 확인하세요.");
        }
        String before = c.acceptedForeignAmt == null ? null : "앞의 답 " + c.acceptedForeignAmt.stripTrailingZeros().toPlainString() + " (" + c.decidedDt + ")";
        c.acceptedForeignAmt = acceptedAmt;
        c.decidedDt = decidedDt;
        c.decisionReasonCn = reason == null || reason.isBlank() ? null : text(reason, 334, "인정과 거절 사유");
        if (counterpartyClaimNo != null && !counterpartyClaimNo.isBlank()) c.counterpartyClaimNo = text(counterpartyClaimNo, 50, "상대의 접수 번호");
        move(c, "DECIDED", before, now);
    }

    /** 청구하기 전에만 취소한다 */
    public void cancel(String no, long rowVer, String reason) {
        String why = text(reason, 167, "취소 사유");
        CargoLossClaimRow c = lock(no, rowVer, "DRAFT");
        LocalDateTime now = now();
        c.closedAt = now;
        c.closeReasonCn = why;
        move(c, "CANCELED", why, now);
    }

    // ---------------------------------------------------------------- 조회

    /** dueWithinDays: 아직 내지 않은 청구 가운데 기한이 이 날수 안에 오거나 지난 것 */
    @Transactional(readOnly = true)
    public Map<String, Object> list(String status, String type, Long shipmentId, Integer dueWithinDays, List<Long> brands, int page, int size) {
        if (page < 1 || size < 1 || size > 100 || status != null && !STATUSES.contains(status) || type != null && !COUNTERPARTY.containsKey(type) || dueWithinDays != null && (dueWithinDays < 0 || dueWithinDays > 365)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "조회 조건이 틀렸습니다.");
        LocalDate until = dueWithinDays == null ? null : now().toLocalDate().plusDays(dueWithinDays);
        return Map.of("page", page, "size", size, "totalCnt", mapper.count(null, status, type, shipmentId, until, brands), "items", mapper.find(null, status, type, shipmentId, until, brands, size, (long) (page - 1) * size).stream().map(m -> {
            Map<String, Object> o = CamelRows.one(m);
            o.keySet().removeAll(Set.of("lossItem", "evidence", "evidenceJson"));   // CamelRows가 _JSON 칸은 풀어서 Json을 뺀 이름으로 준다. 파일 경로는 내보내지 않는다
            o.remove("requestedByAdminUserId");
            return o;
        }).toList());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(String no, long me, boolean canWrite, boolean canApprove) {
        List<Map<String, Object>> found = mapper.find(no, null, null, null, null, null, 1, 0);
        if (found.isEmpty()) throw notFound();
        Map<String, Object> o = CamelRows.one(found.getFirst());
        String st = (String) o.get("lossClaimStatusCd");
        Object by = o.remove("requestedByAdminUserId");
        boolean draft = "DRAFT".equals(st), requested = by != null, approved = o.get("approvedAt") != null, mine = by != null && ((Number) by).longValue() == me;
        List<Map<String, Object>> items = new java.util.ArrayList<>(), ev = new java.util.ArrayList<>();
        Map<Long, Map<String, Object>> qtys = new TreeMap<>();
        for (Map<String, Object> q : mapper.findItemQtys(((Number) o.get("cargoShipmentId")).longValue())) qtys.put(((Number) q.get("CARGO_SHIPMENT_ITEM_ID")).longValue(), q);
        for (JsonNode n : (JsonNode) o.remove("lossItem")) {
            Map<String, Object> q = qtys.getOrDefault(n.get("cargoShipmentItemId").asLong(), Map.of()), x = new LinkedHashMap<>();
            x.put("cargoShipmentItemId", n.get("cargoShipmentItemId").asLong());
            x.put("lostQty", n.get("lostQty").asInt());
            x.put("claimForeignAmt", new BigDecimal(n.get("claimForeignAmt").asString()));
            x.put("shippedQty", q.get("SHIPPED_QTY"));   // 승인하는 사람이 잃었다는 수량과 견주게
            x.put("planReceivedQty", q.get("RECEIVED_QTY"));
            items.add(x);
        }
        Object e = o.remove("evidence");
        o.remove("evidenceJson");   // 증빙이 아직 없을 때
        int sn = 0;
        for (JsonNode n : evidence(e == null ? null : e.toString())) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("sn", ++sn);
            x.put("kind", n.get("kind").asString());
            x.put("uploadedAt", n.get("uploadedAt").asString());
            ev.add(x);
        }
        o.put("items", items);
        o.put("evidences", ev);
        o.put("otherClaims", mapper.find(null, null, null, ((Number) o.get("cargoShipmentId")).longValue(), null, null, 100, 0).stream().filter(m -> !no.equals(m.get("CARGO_LOSS_CLAIM_NO"))).map(m -> {
            Map<String, Object> x = CamelRows.one(m);
            x.keySet().retainAll(Set.of("cargoLossClaimNo", "lossClaimTypeCd", "lossClaimStatusCd", "currencyCd", "claimForeignAmt", "acceptedForeignAmt", "receivedForeignAmt", "receivedKrwAmt"));
            return x;
        }).toList());
        o.put("requestedByMe", mine);
        o.put("actions", Map.of("change", canWrite && draft && !requested, "addEvidence", canWrite && (draft ? !requested : Set.of("SUBMITTED", "DECIDED").contains(st)), "request", canWrite && draft && !requested && !ev.isEmpty(),
                "withdraw", canWrite && draft && mine, "reject", canApprove && draft && requested, "approve", canApprove && draft && requested && !approved && !mine, "submit", canWrite && draft && approved,
                "decide", canWrite && Set.of("SUBMITTED", "DECIDED").contains(st), "cancel", canWrite && draft));
        return o;
    }

    /** 증빙 PDF. 받을 때의 지문과 다르면 주지 않는다 */
    @Transactional(readOnly = true)
    public byte[] evidenceFile(String no, int sn) {
        List<Map<String, Object>> found = mapper.find(no, null, null, null, null, null, 1, 0);
        if (found.isEmpty()) throw notFound();
        Object e = found.getFirst().get("EVIDENCE_JSON");
        ArrayNode all = evidence(e == null ? null : e.toString());
        if (sn < 1 || sn > all.size()) throw invalid("없는 증빙입니다.");
        return SupplierRefundService.checked(files.read(all.get(sn - 1).get("fileRef").asString()), all.get(sn - 1).get("sha256").asString());
    }

    /** 작성 화면에서 고를 것: 청구 상대, 담당자 */
    @Transactional(readOnly = true)
    public Map<String, Object> options() { return Map.of("counterparties", CamelRows.all(mapper.findCounterparties()), "admins", CamelRows.all(mapper.findResponsibles())); }

    /** 담당 브랜드를 확인할 선적 번호 */
    @Transactional(readOnly = true)
    public long shipmentOf(String no) {
        Long id = mapper.findShipmentId(no);
        if (id == null) throw notFound();
        return id;
    }

    // ---------------------------------------------------------------- 도우미

    /** 선적 → 청구 순서로 잠근다 */
    private CargoLossClaimRow lock(String no, long rowVer, String... allowed) {
        shipments.lockCargoShipment(shipmentOf(no));
        CargoLossClaimRow c = mapper.lock(no);
        if (c.rowVer != rowVer) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 사람이 먼저 고쳤습니다. 다시 열어 주세요.");
        if (!List.of(allowed).contains(c.lossClaimStatusCd)) throw conflict("지금 상태에서는 할 수 없습니다.");
        return c;
    }

    private void update(CargoLossClaimRow c) {
        if (mapper.update(c) != 1) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 사람이 먼저 고쳤습니다. 다시 열어 주세요.");
    }

    private void move(CargoLossClaimRow c, String to, String reason, LocalDateTime now) {
        String from = c.lossClaimStatusCd;
        c.lossClaimStatusCd = to;
        update(c);
        history.record(TABLE, c.cargoLossClaimId, "LOSS_CLAIM_STATUS_CD", from, to, reason, now);
    }

    /** 상태는 그대로이고 누가 무엇을 했는지만 */
    private void note(CargoLossClaimRow c, String what) { history.record(TABLE, c.cargoLossClaimId, "LOSS_CLAIM_STATUS_CD", c.lossClaimStatusCd, c.lossClaimStatusCd, what, now()); }

    private static void requireNotRequested(CargoLossClaimRow c) { if (c.requestedAt != null) throw conflict("승인을 요청한 청구는 돌려보낸 뒤에 고칠 수 있습니다."); }

    private static ArrayNode evidence(String json) { return json == null ? JSON.createArrayNode() : (ArrayNode) JSON.readTree(json); }

    private static String text(String s, int max, String what) {
        String v = s == null ? "" : s.strip();
        if (v.isEmpty() || v.length() > max) throw invalid(what + "은(는) 1~" + max + "자입니다.");
        return v;
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    private static BusinessException notFound() { return new BusinessException(ErrorCode.CARGO_LOSS_CLAIM_NOT_FOUND, "운송 손실 청구가 없습니다."); }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.CARGO_LOSS_CLAIM_INPUT_INVALID, m); }

    private static BusinessException conflict(String m) { return new BusinessException(ErrorCode.CARGO_LOSS_CLAIM_STATE_CONFLICT, m); }
}
