package com.shop.courier.service;

import com.shop.common.code.CodeCache;
import com.shop.common.history.DataChangeLog;
import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.courier.domain.AccidentKind;
import com.shop.courier.domain.AccidentRow;
import com.shop.courier.domain.AccidentRow.Box;
import com.shop.courier.domain.AccidentRow.BoxLine;
import com.shop.courier.mapper.AccidentMapper;
import com.shop.delivery.DeliveryPolicy;
import com.shop.pickup.rule.AccidentRules;
import com.shop.pickup.rule.AccidentRules.CloseReason;
import com.shop.pickup.rule.AccidentRules.Deadlines;
import com.shop.pickup.rule.AccidentRules.Periods;
import com.shop.pickup.rule.AccidentRules.State;
import com.shop.pickup.rule.AccidentRules.Type;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 배송 사고: 등록, 상품 잇기, 택배사 통지, 접수 확인, 배상 청구, 서류 제출과 보완, 청구 없이 끝내기 (배송 DC-207~DC-218, DC-237 A~DC-243 A).
 * 출고와 회수가 같은 규칙을 쓴다. 잠금은 운송장 → 운송장 상품 → 그 박스의 사고(번호 순)다.
 * 배상 결정, 이의, 받은 금액은 누가 확정하는지(AD-57)가 정해지면 더한다.
 */
@Service
public class AccidentService {

    /** @param recoveredDt 오배송을 되찾아 원래 받을 곳에 도착한 날. 오배송에만, 모르면 비움 */
    public record Register(String type, String detection, LocalDateTime detectedAt, String description, Long responsibleAdminId, LocalDateTime nextFollowupAt,
                           LocalDate recoveredDt, boolean pastChecked) {}
    public record Result(long accidentId, String statusCd, long rowVersion) {}

    static final Map<State, String> STATES = new EnumMap<>(Map.of(State.RECEIVED, "RECEIVED", State.NOTIFIED, "COURIER_NOTIFIED", State.ACCEPTED, "COURIER_ACCEPTED",
            State.CLAIMED, "COMPENSATION_CLAIMED", State.DECIDED, "COMPENSATION_DECIDED", State.CLOSED, "CLOSED"));
    /** 결정이 있어야 하는 두 사유(대사 완료, 거절 수용)는 결정 기능과 함께 연다 */
    static final Map<CloseReason, String> CLOSE_CODES = new EnumMap<>(Map.of(CloseReason.CLAIM_WITHDRAWN, "CLAIM_WITHDRAWN", CloseReason.NO_LOSS, "NO_LOSS",
            CloseReason.LIABILITY_EXPIRED, "LIABILITY_EXPIRED", CloseReason.DUPLICATE, "DUPLICATE_CASE"));
    private static final Set<String> DETECTIONS = Set.of("COURIER_NOTICE", "CUSTOMER_REPORT", "RETURN_INSPECTION", "INTERNAL_CHECK");

    private final AccidentMapper mapper;
    private final StatusHistory history;
    private final DataChangeLog changes;
    private final CodeCache codes;
    private final DeliveryPolicy policy;
    private final Clock clock;

    public AccidentService(AccidentMapper mapper, StatusHistory history, DataChangeLog changes, CodeCache codes, DeliveryPolicy policy, Clock clock) {
        this.mapper = mapper;
        this.history = history;
        this.changes = changes;
        this.codes = codes;
        this.policy = policy;
        this.clock = clock;
    }

    /** 잠근 박스와 그 박스의 사고 전부 */
    private record Locked(AccidentKind kind, Box box, List<BoxLine> lines, List<AccidentRow> all, AccidentRow row, LocalDateTime now) {}

    // ---------------------------------------------------------------- 등록

    @Transactional
    public Result register(AccidentKind kind, long waybillId, Register in) {
        LocalDateTime now = now();
        Box box = mapper.lockBox(kind, waybillId);
        if (box == null) throw notFound();
        List<AccidentRow> all = mapper.lockByBox(kind, waybillId);
        Type type = type(in.type());
        if (box.statusCd.endsWith("_CANCELED")) throw conflict("송장을 취소한 박스입니다.");
        if (!DETECTIONS.contains(Objects.toString(in.detection())) || (kind == AccidentKind.SHIPMENT && in.detection().equals("RETURN_INSPECTION"))) throw invalid("발견한 방법을 골라 주세요.");
        past(in.detectedAt(), null, now, "발견 일시");
        description(in.description());
        admin(in.responsibleAdminId());
        followup(in.nextFollowupAt(), now);
        openWith(type, all, null);
        if (!in.pastChecked() && all.stream().anyMatch(a -> a.compensationReceivedAmt != null && a.compensationReceivedAmt > 0))
            throw new BusinessException(ErrorCode.ACCIDENT_CONFIRM_REQUIRED, "이 박스는 배상을 받은 적이 있습니다. 지난 사고를 확인한 뒤 다시 등록해 주세요.");

        AccidentRow a = new AccidentRow();
        a.waybillId = waybillId;
        a.accidentTypeCd = type.name();
        a.accidentStatusCd = STATES.get(State.RECEIVED);
        a.statusChangedAt = now;
        a.detectionMethodCd = in.detection();
        a.detectedAt = in.detectedAt();
        a.accidentCn = blank(in.description());
        a.responsibleAdminUserId = in.responsibleAdminId();
        a.nextFollowupAt = in.nextFollowupAt();
        deadlines(a, type, base(type, box, in.recoveredDt()));
        mapper.insert(kind, a);
        history.record(kind.getTable(), a.accidentId, "ACCIDENT_STATUS_CD", null, a.accidentStatusCd, null, a.statusChangedAt);
        return result(a);
    }

    /** 유형을 바꾸면 기산일과 기한을 함께 다시 계산한다. 청구하기 전에만 */
    @Transactional
    public Result changeType(AccidentKind kind, long id, String newType, LocalDate recoveredDt, long rowVersion) {
        Locked k = locked(kind, id, rowVersion);
        AccidentRow a = k.row();
        stop(editBlocked(a));
        if (a.compensationClaimedAt != null) throw conflict("배상을 청구한 사고는 유형을 바꿀 수 없습니다.");
        Type type = type(newType);
        if (type.name().equals(a.accidentTypeCd)) throw invalid("지금과 같은 유형입니다.");
        if (k.lines().stream().anyMatch(l -> linked(l, id))) throw conflict("상품을 이은 사고는 유형을 바꿀 수 없습니다. 이 사고를 끝내고 새로 등록해 주세요.");
        openWith(type, k.all(), id);
        a.accidentTypeCd = type.name();
        deadlines(a, type, base(type, k.box(), recoveredDt));
        return write(k);
    }

    /** 담당, 다음 확인 예정, 내용. 끝난 사고는 고치지 않는다 */
    @Transactional
    public Result edit(AccidentKind kind, long id, String description, Long responsibleAdminId, LocalDateTime nextFollowupAt, long rowVersion) {
        Locked k = locked(kind, id, rowVersion);
        AccidentRow a = k.row();
        stop(editBlocked(a));
        description(description);
        if (!Objects.equals(responsibleAdminId, a.responsibleAdminUserId)) {
            admin(responsibleAdminId);
            changed(k, "RESPONSIBLE_ADMIN_USER_ID", a.responsibleAdminUserId, responsibleAdminId);
        }
        if (!Objects.equals(nextFollowupAt, a.nextFollowupAt)) followup(nextFollowupAt, k.now());
        a.accidentCn = blank(description);
        a.responsibleAdminUserId = responsibleAdminId;
        a.nextFollowupAt = nextFollowupAt;
        return write(k);
    }

    /**
     * 배상을 받을 상품을 사고에 잇는다. 먼저 수량을 확정해야 한다(출고: 미수령·훼손 확정, 회수: 부족 원인과 훼손 수량). 한 번 이으면 바꾸지 않는다.
     */
    @Transactional
    public Result link(AccidentKind kind, long id, List<Long> requestItemIds, long rowVersion) {
        Locked k = locked(kind, id, rowVersion);
        AccidentRow a = k.row();
        stop(linkBlocked(a));
        boolean loss = lossType(a);
        if (requestItemIds == null || requestItemIds.isEmpty() || Set.copyOf(requestItemIds).size() != requestItemIds.size()) throw invalid("이을 상품을 골라 주세요.");
        for (long itemId : requestItemIds.stream().sorted().toList()) {
            BoxLine l = k.lines().stream().filter(x -> x.requestItemId == itemId).findFirst().orElseThrow(() -> invalid("이 박스에 든 상품이 아닙니다."));
            if (linked(l, id)) throw conflict("이미 이은 상품입니다.");
            if ((loss ? l.lossAccidentId : l.damageAccidentId) != null) throw conflict("다른 사고에 이은 상품입니다.");
            if ((loss ? l.lostQty : l.damagedQty) == 0) throw conflict(loss ? "택배사 분실로 확정한 수량이 없는 상품입니다." : "택배사 훼손으로 확정한 수량이 없는 상품입니다.");
            RowVersions.requireUpdated(mapper.linkLine(kind, l, loss, id), "운송장 상품", k.box().waybillId + "-" + itemId);
        }
        return write(k);
    }

    // ---------------------------------------------------------------- 택배사

    @Transactional
    public Result notifyCourier(AccidentKind kind, long id, LocalDateTime notifiedAt, long rowVersion) {
        Locked k = locked(kind, id, rowVersion);
        stop(moveBlocked(k.row(), State.NOTIFIED));
        past(notifiedAt, k.row().detectedAt, k.now(), "통지 일시");
        k.row().courierNotifiedAt = notifiedAt;
        return move(k, State.NOTIFIED);
    }

    @Transactional
    public Result accepted(AccidentKind kind, long id, String caseNo, LocalDateTime acceptedAt, long rowVersion) {
        Locked k = locked(kind, id, rowVersion);
        stop(moveBlocked(k.row(), State.ACCEPTED));
        if (caseNo == null || caseNo.isBlank() || caseNo.strip().length() > 50) throw invalid("택배사 접수 번호를 넣어 주세요(50자까지).");
        past(acceptedAt, k.row().courierNotifiedAt, k.now(), "접수 확인 일시");
        k.row().courierCaseNo = caseNo.strip();
        k.row().courierCaseAcceptedAt = acceptedAt;
        return move(k, State.ACCEPTED);
    }

    @Transactional
    public Result claim(AccidentKind kind, long id, long claimAmt, LocalDateTime claimedAt, String expectedMethodCd, long rowVersion) {
        Locked k = locked(kind, id, rowVersion);
        AccidentRow a = k.row();
        stop(claimBlocked(a, k.lines()));
        // 같은 박스·같은 유형으로 이미 배상이 끝났으면 승인 권한자의 확인이 있어야 한다. 그 권한이 정해질 때까지(AD-57) 막는다
        if (k.all().stream().anyMatch(o -> !o.accidentId.equals(id) && o.accidentTypeCd.equals(a.accidentTypeCd) && o.compensationReceivedAmt != null && o.compensationReceivedAmt > 0))
            throw conflict("같은 박스에서 같은 사고로 이미 배상을 받았습니다. 다시 청구하려면 승인이 필요한데, 승인할 사람이 아직 정해지지 않았습니다.");
        long limit = limit(k);
        if (claimAmt < 1 || claimAmt > limit) throw invalid("청구할 수 있는 금액은 1원부터 " + String.format("%,d", limit) + "원까지입니다.");
        past(claimedAt, a.courierNotifiedAt, k.now(), "청구 일시");
        if (expectedMethodCd != null && !Set.of("BANK_TRANSFER", "FREIGHT_OFFSET", "MIXED").contains(expectedMethodCd)) throw invalid("배상 방식을 확인해 주세요.");
        a.compensationClaimAmt = claimAmt;
        a.compensationClaimedAt = claimedAt;
        a.expectedCompensationMethodCd = expectedMethodCd;
        return move(k, State.CLAIMED);
    }

    /** 손해를 증명하는 서류를 냈다. 우선 배상 기한은 이 날부터 센다 */
    @Transactional
    public Result proofSubmitted(AccidentKind kind, long id, LocalDateTime at, long rowVersion) {
        Locked k = locked(kind, id, rowVersion);
        AccidentRow a = k.row();
        stop(proofBlocked(a));
        past(at, a.courierNotifiedAt, k.now(), "서류 제출 일시");
        a.proofSubmittedAt = at;
        a.compensationDueDt = AccidentRules.compensationDue(at.toLocalDate(), periods());
        return write(k);
    }

    /** 택배사가 서류를 더 달라고 했다. 답한 뒤 다시 요청하면 새 요청으로 바뀐다 */
    @Transactional
    public Result supplementRequested(AccidentKind kind, long id, LocalDateTime at, LocalDate dueDt, long rowVersion) {
        Locked k = locked(kind, id, rowVersion);
        AccidentRow a = k.row();
        stop(supplementRequestBlocked(a));
        past(at, a.supplementSubmittedAt != null ? a.supplementSubmittedAt : a.courierNotifiedAt, k.now(), "보완 요청 일시");
        if (dueDt != null && dueDt.isBefore(at.toLocalDate())) throw invalid("보완 기한은 요청한 날부터입니다.");
        changed(k, "SUPPLEMENT_REQUESTED_AT", a.supplementRequestedAt, at);
        a.supplementRequestedAt = at;
        a.supplementDueDt = dueDt;
        a.supplementSubmittedAt = null;
        return write(k);
    }

    @Transactional
    public Result supplementSubmitted(AccidentKind kind, long id, LocalDateTime at, long rowVersion) {
        Locked k = locked(kind, id, rowVersion);
        AccidentRow a = k.row();
        stop(supplementSubmitBlocked(a));
        past(at, null, k.now(), "보완 제출 일시");
        if (at.isBefore(a.supplementRequestedAt)) throw invalid("보완 제출은 요청 뒤여야 합니다.");
        a.supplementSubmittedAt = at;
        return write(k);
    }

    @Transactional
    public Result close(AccidentKind kind, long id, String reasonCd, String reasonDesc, long rowVersion) {
        Locked k = locked(kind, id, rowVersion);
        AccidentRow a = k.row();
        if (reasonDesc == null || reasonDesc.isBlank() || reasonDesc.strip().length() > 167) throw invalid("까닭을 적어 주세요(167자까지).");
        if (!closeReasons(a, k.now().toLocalDate()).contains(reasonCd)) throw conflict("지금 고를 수 없는 종결 사유입니다.");
        a.accidentCloseReasonCd = reasonCd;
        a.nextFollowupAt = null;
        return move(k, State.CLOSED, reasonCd, reasonDesc.strip());
    }

    /**
     * 도착한 연착의 빈 기한을 채운다 (기한 감시 배치가 부른다). 그사이 끝났거나 이미 채웠으면 아무것도 하지 않는다.
     *
     * @return 채웠으면 true
     */
    @Transactional
    public boolean fillDelayDeadline(AccidentKind kind, long id) {
        Long waybillId = mapper.findWaybillId(kind, id);
        if (waybillId == null) return false;
        Box box = mapper.lockBox(kind, waybillId);
        AccidentRow a = mapper.lockByBox(kind, waybillId).stream().filter(x -> x.accidentId == id).findFirst().orElse(null);
        if (a == null || !delayUnfilled(a, box)) return false;
        deadlines(a, Type.DELAY, box.deliveredAt.toLocalDate());
        RowVersions.requireUpdated(mapper.update(kind, a), kind.getTable(), id);
        return true;
    }

    // ---------------------------------------------------------------- 지금 할 수 있는지 (조회의 actions와 같이 쓴다)

    static String editBlocked(AccidentRow a) { return state(a) == State.CLOSED ? "끝난 사고입니다." : null; }

    static String moveBlocked(AccidentRow a, State next) {
        return state(a).canMoveTo(next) ? null : state(a) == State.CLOSED ? "끝난 사고입니다." : "앞 단계를 먼저 해 주세요.";
    }

    static String linkBlocked(AccidentRow a) {
        if (state(a) == State.CLOSED) return "끝난 사고입니다.";
        return a.accidentTypeCd.equals("DELAY") || a.accidentTypeCd.equals("MISDELIVERY") ? "연착과 오배송은 상품을 잇지 않습니다." : null;
    }

    static String claimBlocked(AccidentRow a, List<BoxLine> lines) {
        if (state(a) != State.ACCEPTED) return moveBlocked(a, State.CLAIMED) == null ? "이미 청구했습니다." : moveBlocked(a, State.CLAIMED);
        // 상품을 잇지 않으면 같은 피해를 나눠 두 번 청구해도 알 수 없다 (DC-241 A)
        return (a.accidentTypeCd.equals("PARTIAL_LOSS") || a.accidentTypeCd.equals("DAMAGE")) && lines.stream().noneMatch(l -> linked(l, a.accidentId))
                ? "일부 분실과 훼손은 상품을 먼저 이어 주세요." : null;
    }

    static String proofBlocked(AccidentRow a) {
        if (state(a) == State.CLOSED) return "끝난 사고입니다.";
        if (a.courierNotifiedAt == null) return "택배사에 먼저 알려 주세요.";
        return a.proofSubmittedAt != null ? "이미 서류를 냈습니다." : null;
    }

    static String supplementRequestBlocked(AccidentRow a) {
        if (state(a) == State.CLOSED) return "끝난 사고입니다.";
        if (a.proofSubmittedAt == null) return "낸 서류가 없습니다.";
        return a.supplementRequestedAt != null && a.supplementSubmittedAt == null ? "앞의 보완 요청에 먼저 답해 주세요." : null;
    }

    static String supplementSubmitBlocked(AccidentRow a) {
        if (state(a) == State.CLOSED) return "끝난 사고입니다.";
        return a.supplementRequestedAt == null || a.supplementSubmittedAt != null ? "답할 보완 요청이 없습니다." : null;
    }

    static List<String> closeReasons(AccidentRow a, LocalDate today) {
        return AccidentRules.closeReasons(state(a), a.compensationDecisionCd == null ? null : decision(a.compensationDecisionCd), or0(a.compensationApprovedAmt), or0(a.compensationReceivedAmt),
                a.liabilityExpiryDt, today).stream().map(CLOSE_CODES::get).filter(Objects::nonNull).toList();
    }

    static State state(AccidentRow a) {
        return STATES.entrySet().stream().filter(e -> e.getValue().equals(a.accidentStatusCd)).findFirst().orElseThrow().getKey();
    }

    static boolean linked(BoxLine l, long accidentId) {
        return Objects.equals(l.lossAccidentId, accidentId) || Objects.equals(l.damageAccidentId, accidentId);
    }

    /** 이 사고로 청구할 수 있는 금액: 신고 가액, 없으면 신고 없이 받는 한도에서 다른 사고의 몫을 뺀다 (DC-241 A) */
    long limit(Box box, List<AccidentRow> all, Long id) {
        long whole = box.declaredValueAmt == null ? policy.declaredValueThreshold() : box.declaredValueAmt;
        return AccidentRules.remainingLimit(whole, all.stream().filter(o -> !o.accidentId.equals(id))
                .map(o -> new AccidentRules.OtherAccident(state(o) == State.CLOSED, or0(o.compensationApprovedAmt), or0(o.compensationReceivedAmt))).toList());
    }

    // ---------------------------------------------------------------- 도우미

    private long limit(Locked k) { return limit(k.box(), k.all(), k.row().accidentId); }

    private Locked locked(AccidentKind kind, long id, long rowVersion) {
        Long waybillId = mapper.findWaybillId(kind, id);
        if (waybillId == null) throw notFound();
        Box box = mapper.lockBox(kind, waybillId);
        List<BoxLine> lines = mapper.findLines(kind, waybillId);
        List<AccidentRow> all = mapper.lockByBox(kind, waybillId);
        AccidentRow a = all.stream().filter(x -> x.accidentId == id).findFirst().orElseThrow(AccidentService::notFound);
        if (a.rowVer != rowVersion) throw new RowVersionConflictException(kind.getTable(), id);
        // 연착은 등록할 때 도착일을 모를 수 있다. 그 뒤 도착했으면 이때 기한을 채운다
        if (delayUnfilled(a, box)) deadlines(a, Type.DELAY, box.deliveredAt.toLocalDate());
        return new Locked(kind, box, lines, all, a, now());
    }

    private static boolean delayUnfilled(AccidentRow a, Box box) {
        return a.accidentTypeCd.equals("DELAY") && a.deadlineBaseDt == null && box.deliveredAt != null && state(a) != State.CLOSED;
    }

    private Result move(Locked k, State next) { return move(k, next, null, null); }

    private Result move(Locked k, State next, String reasonCd, String reasonDesc) {
        AccidentRow a = k.row();
        String before = a.accidentStatusCd;
        a.accidentStatusCd = STATES.get(next);
        a.statusChangedAt = k.now();
        history.record(k.kind().getTable(), a.accidentId, "ACCIDENT_STATUS_CD", before, a.accidentStatusCd, reasonCd, reasonDesc, k.now());
        return write(k);
    }

    private Result write(Locked k) {
        AccidentRow a = k.row();
        RowVersions.requireUpdated(mapper.update(k.kind(), a), k.kind().getTable(), a.accidentId);
        a.rowVer++;
        return result(a);
    }

    private void changed(Locked k, String column, Object before, Object after) {
        if (!Objects.equals(before, after))
            changes.record(k.kind().getTable(), k.row().accidentId, Map.of(column, new Object[]{before == null ? null : before.toString(), after == null ? null : after.toString()}), "SCREEN", null, null, k.now());
    }

    private void deadlines(AccidentRow a, Type type, LocalDate base) {
        Deadlines d = base == null ? new Deadlines(null, null) : AccidentRules.deadlines(type, base, periods());
        a.deadlineBaseDt = base;
        a.courierNoticeDeadlineDt = d.noticeDeadline();
        a.liabilityExpiryDt = d.liabilityExpiry();
    }

    /** 기한을 세는 첫날. 모르면 연착·오배송만 비워 둘 수 있다 (2-9 "기산 일자 산정 규칙") */
    private static LocalDate base(Type type, Box box, LocalDate recoveredDt) {
        if (recoveredDt != null && type != Type.MISDELIVERY) throw invalid("되찾은 날은 오배송에만 넣습니다.");
        LocalDate delivered = box.deliveredAt == null ? null : box.deliveredAt.toLocalDate();
        return switch (type) {
            case TOTAL_LOSS -> {
                if (delivered != null) throw conflict("도착한 박스는 전부 분실로 등록할 수 없습니다.");
                if (box.expectedDeliveryDt == null) throw conflict("도착 예정일이 없어 기한을 셀 수 없습니다. 집화 기록을 먼저 확인해 주세요.");
                yield box.expectedDeliveryDt;
            }
            case PARTIAL_LOSS, DAMAGE -> {
                if (delivered == null) throw conflict("도착하지 않은 박스는 일부 분실이나 훼손으로 등록할 수 없습니다.");
                yield delivered;
            }
            case DELAY -> delivered;
            case MISDELIVERY -> recoveredDt;
        };
    }

    /** 같은 유형은 열린 것이 하나만, 전부 분실은 다른 사고와 함께 열 수 없다 */
    private static void openWith(Type type, List<AccidentRow> all, Long self) {
        for (AccidentRow o : all) {
            if (o.accidentId.equals(self) || state(o) == State.CLOSED) continue;
            if (o.accidentTypeCd.equals(type.name())) throw conflict("이 박스에 같은 유형의 사고가 이미 열려 있습니다.");
            if (type == Type.TOTAL_LOSS || o.accidentTypeCd.equals("TOTAL_LOSS")) throw conflict("전부 분실은 다른 사고와 함께 열 수 없습니다. 열린 사고를 먼저 끝내 주세요.");
        }
    }

    private Periods periods() {
        return new Periods(period("ACCIDENT_NOTICE_PERIOD"), period("COMPENSATION_DUE_PERIOD"), period("COURIER_LIABILITY_PERIOD"));
    }

    private int period(String key) {
        var v = codes.values("DELIVERY_POLICY").get(key);
        if (v == null || v.attr1Val == null) throw conflict("배송 사고의 기한 값(" + key + ")이 등록되지 않았습니다.");
        return Integer.parseInt(v.attr1Val);
    }

    private void admin(Long id) {
        if (id != null && mapper.countActiveAdmin(id) == 0) throw invalid("사용 중인 관리자를 담당으로 골라 주세요.");
    }

    private static boolean lossType(AccidentRow a) { return !a.accidentTypeCd.equals("DAMAGE"); }

    private static Type type(String v) {
        try {
            return Type.valueOf(Objects.toString(v));
        } catch (IllegalArgumentException e) {
            throw invalid("사고 유형을 골라 주세요.");
        }
    }

    static AccidentRules.Decision decision(String cd) {
        return switch (cd) {
            case "APPROVED_FULL" -> AccidentRules.Decision.FULL;
            case "APPROVED_PARTIAL" -> AccidentRules.Decision.PARTIAL;
            default -> AccidentRules.Decision.REJECTED;
        };
    }

    /** DB는 날짜로만 순서를 본다(택배사가 분 단위로만 알려 주기도 함). 여기서도 날짜로 본다 */
    private static void past(LocalDateTime at, LocalDateTime after, LocalDateTime now, String name) {
        if (at == null || at.isAfter(now)) throw invalid(name + "는 지금까지여야 합니다.");
        if (after != null && at.toLocalDate().isBefore(after.toLocalDate())) throw invalid(name + "가 앞 단계보다 빠릅니다.");
    }

    private static void followup(LocalDateTime at, LocalDateTime now) {
        if (at != null && at.isBefore(now)) throw invalid("다음 확인 예정은 지금 뒤여야 합니다.");
    }

    private static void description(String v) {
        if (v != null && v.strip().length() > 334) throw invalid("사고 내용은 334자까지입니다. 이름이나 전화번호는 적지 마세요.");
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
    private static Result result(AccidentRow a) { return new Result(a.accidentId, a.accidentStatusCd, a.rowVer); }
    private static String blank(String v) { return v == null || v.isBlank() ? null : v.strip(); }
    private static long or0(Long v) { return v == null ? 0 : v; }
    private static void stop(String why) { if (why != null) throw conflict(why); }
    static BusinessException notFound() { return new BusinessException(ErrorCode.ACCIDENT_NOT_FOUND, "배송 사고를 찾을 수 없습니다."); }
    private static BusinessException invalid(String why) { return new BusinessException(ErrorCode.ACCIDENT_INPUT_INVALID, why); }
    private static BusinessException conflict(String why) { return new BusinessException(ErrorCode.ACCIDENT_STATE_CONFLICT, why); }
}
