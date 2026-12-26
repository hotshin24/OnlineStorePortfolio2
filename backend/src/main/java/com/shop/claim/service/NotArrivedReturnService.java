package com.shop.claim.service;

import com.shop.admin.service.ActionLogWriter;
import com.shop.claim.domain.ClaimRows;
import com.shop.claim.mapper.ClaimMapper;
import com.shop.claim.service.ReturnRequestService.ClaimView;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 물건이 오지 않는 반품 신청을 관리자가 닫는다 (STB-103, 대기-30 A).
 * <ul>
 *   <li>기간이 지난 것만으로는 닫히지 않는다. 왜 오지 않았는지(귀책)를 확인하고 근거를 적어야 하고, 고객이 보내지 않은 것이 확인됐을 때만 닫는다.</li>
 *   <li>택배사나 회사 탓이거나 까닭을 모르면 확인한 내용만 남기고 신청은 도착 대기 그대로다.</li>
 *   <li>닫아도 돈과 재고는 바뀌지 않는다. 철회 기간이 남았으면 고객이 다시 신청할 수 있고, 처음 신청한 일시는 닫은 신청에 남는다.</li>
 *   <li>일부만 온 신청은 온 수량을 그대로 두고 오지 않은 수량만 닫아 완료로 끝낸다.</li>
 * </ul>
 */
@Service
public class NotArrivedReturnService {

    /** 신청한 날부터 이 날수가 지나야 닫을 수 있다. 2차 회수의 자동 철회 기한과 같은 값 (CL-216 A) */
    static final int WAIT_DAYS = 14;
    static final int EVIDENCE_MIN = 10, EVIDENCE_MAX = 300;

    /** 왜 오지 않았는지 */
    public enum Cause { CUSTOMER, CARRIER, SELLER, UNKNOWN }

    /** @param closeBlocked null이면 지금 닫을 수 있다 @param closableFrom 닫을 수 있는 첫날 @param rejectionDetail 닫은 근거. 고객에게는 주지 않는다 */
    public record AdminClaim(@JsonUnwrapped ClaimView claim, long rowVersion, String closeBlocked, LocalDate closableFrom, String rejectionDetail, List<Map<String, Object>> checks) {}

    /** @param closed 닫았으면 true, 확인한 내용만 남겼으면 false */
    public record Result(boolean closed, List<AdminClaim> claims) {}

    private final ClaimMapper mapper;
    private final ReturnRequestService returns;
    private final com.shop.order.service.OrderSummaryWriter orderSummary;
    private final ActionLogWriter actionLog;
    private final JsonMapper json;
    private final Clock clock;

    public NotArrivedReturnService(ClaimMapper mapper, ReturnRequestService returns, com.shop.order.service.OrderSummaryWriter orderSummary, ActionLogWriter actionLog, JsonMapper json, Clock clock) {
        this.mapper = mapper;
        this.returns = returns;
        this.orderSummary = orderSummary;
        this.actionLog = actionLog;
        this.json = json;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result check(String orderNo, String claimNo, Cause cause, String evidence, long rowVersion, String requestIp) {
        String basis = evidence == null ? "" : evidence.strip();
        if (cause == null) throw invalid("왜 오지 않았는지 고르세요.");
        if (basis.length() < EVIDENCE_MIN || basis.length() > EVIDENCE_MAX) throw invalid("확인한 근거를 " + EVIDENCE_MIN + "자에서 " + EVIDENCE_MAX + "자로 적으세요.");
        Actor a = ActorContext.current();
        if (a.type() != ActorType.ADMIN) throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "관리자만 할 수 있습니다.");
        Map<String, Object> o = mapper.lockOrder(orderNo);
        if (o == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문이 없습니다.");
        long orderId = ((Number) o.get("ORDER_ID")).longValue();
        mapper.lockTargets(orderId);   // 도착 확인, 고객 철회, 자동 구매 확정과 같은 순서: 주문 → 주문 상품 상세 → 클레임
        ClaimRows.Claim c = mapper.lockClaim(orderId, claimNo);
        if (c == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "반품 신청이 없습니다.");
        if (c.rowVer != rowVersion) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "반품 신청이 다른 처리에서 바뀌었습니다. 화면을 다시 읽어 주세요.");
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        String why = blocked(c.claimStatusCd, closableFrom(c.requestedAt, c.getCreatedAt()), now.toLocalDate());
        // 기한 전에도 확인한 내용은 남길 수 있다. 닫는 것만 막는다
        if (why != null && (cause == Cause.CUSTOMER || !"APPROVED".equals(c.claimStatusCd))) throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, why);
        boolean close = cause == Cause.CUSTOMER;
        if (close) {
            close(c, basis, now, a);
            orderSummary.claimChanged(orderId, now);   // 끝난 주문이면 닫은 날로 보존 기산일을 다시 잡는다 (주문 10-9 B)
        }
        actionLog.writeOnTogether(Long.parseLong(a.id()), "STATUS_CHANGE", "RETURN_NOT_ARRIVED", requestIp,
                json.writeValueAsString(Map.of("주문번호", orderNo, "반품번호", claimNo, "귀책", cause.name(), "결과", close ? "CLOSED" : "KEPT")), basis, now, "CLM_CLAIM", c.claimId);
        return new Result(close, list(orderId));
    }

    private void close(ClaimRows.Claim c, String basis, LocalDateTime now, Actor a) {
        String ut = a.type().name(), ub = a.id();
        boolean partly = mapper.sumApproved(c.claimId) > 0;
        if (mapper.rejectNotArrivedItems(c.claimId, now, ut, ub) == 0
                || (partly ? mapper.complete(c.claimId, c.rowVer, now, ut, ub) : mapper.rejectNotArrived(c.claimId, c.rowVer, basis, now, ut, ub)) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "반품 신청이 다른 처리에서 바뀌었습니다.");
        ClaimRows.Hist h = new ClaimRows.Hist();
        h.claimId = c.claimId;
        h.beforeStatusCd = "APPROVED";
        h.afterStatusCd = partly ? "COMPLETED" : "REJECTED";
        h.statusChangeReasonCd = partly ? "PROCESS_COMPLETED" : "ADMIN_REJECTED";
        h.statusChangeDetailDesc = "고객이 보내지 않아 닫음. 근거: " + basis;
        h.occurredAt = now;
        h.claimRowVer = c.rowVer + 1;
        mapper.insertHist(h);
    }

    /** 신청한 날과 접수한 날 가운데 늦은 날부터 센다. 관리자가 지난 날짜로 대신 접수해도 기다리는 날수가 줄지 않는다 */
    private static LocalDate closableFrom(LocalDateTime requestedAt, LocalDateTime createdAt) {
        return (requestedAt.isAfter(createdAt) ? requestedAt : createdAt).toLocalDate().plusDays(WAIT_DAYS + 1L);
    }

    private static String blocked(String statusCd, LocalDate from, LocalDate today) {
        if (!"APPROVED".equals(statusCd)) return "이미 끝난 반품 신청입니다.";
        return today.isBefore(from) ? "신청하고 " + WAIT_DAYS + "일이 지난 " + from + "부터 닫을 수 있습니다." : null;
    }

    @Transactional(readOnly = true)
    public List<AdminClaim> listByOrderNo(String orderNo) {
        Map<String, Object> o = mapper.findOrder(orderNo);
        if (o == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문이 없습니다.");
        return list(((Number) o.get("ORDER_ID")).longValue());
    }

    private List<AdminClaim> list(long orderId) {
        Map<String, Map<String, Object>> rows = new HashMap<>();
        for (Map<String, Object> r : mapper.listClaims(orderId)) rows.put((String) r.get("CLAIM_NO"), r);
        LocalDate today = LocalDate.now(clock);
        return returns.list(orderId).stream().map(v -> {
            Map<String, Object> r = rows.get(v.claimNo());
            LocalDate from = closableFrom(v.requestedAt(), (LocalDateTime) r.get("CREATED_AT"));
            return new AdminClaim(v, ((Number) r.get("ROW_VER")).longValue(), blocked(v.claimStatusCd(), from, today), from, (String) r.get("REJECTION_DETAIL_DESC"),
                    mapper.listNotArrivedChecks(((Number) r.get("CLAIM_ID")).longValue()));
        }).toList();
    }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.WITHDRAWAL_RETURN_INVALID, m); }
}
