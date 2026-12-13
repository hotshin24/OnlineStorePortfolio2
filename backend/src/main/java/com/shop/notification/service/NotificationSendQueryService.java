package com.shop.notification.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.notification.NotificationQueryProperties;
import com.shop.notification.mapper.NotificationAdminMapper;
import com.shop.notification.mapper.NotificationAdminMapper.SendFilter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 관리자 알림 발송 조회 (알림 NT-59 A, 구현 IM-476 A·IM-477 A). 회원번호 또는 주문번호 하나는 필수이고 관리자 알림은 빼며,
 * 이름·연락처·수신처 해시는 보이지 않는다. 접속 기록은 컨트롤러가 남긴다 (IM-478 A).
 */
@Service
public class NotificationSendQueryService {

    public record Search(String memberNo, String orderNo, String typeCd, String channelCd, String statusCd, LocalDate from, LocalDate to) {}

    public record Page(int page, int size, long totalCnt, List<Map<String, Object>> items, String condition) {}

    /** 상세: 시도 행 묶음과 정보주체 (회원 ID 또는 비회원 주문번호) */
    public record Detail(Map<String, Object> body, Long memberId, String guestOrderNo) {}

    private final NotificationAdminMapper mapper;
    private final NotificationQueryProperties props;
    private final Clock clock;

    public NotificationSendQueryService(NotificationAdminMapper mapper, NotificationQueryProperties props, Clock clock) {
        this.mapper = mapper;
        this.props = props;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Page sends(Search s, Integer page, Integer size) {
        SendFilter f = new SendFilter();
        StringBuilder c = new StringBuilder("알림 발송 목록");
        String memberNo = blank(s.memberNo()), orderNo = blank(s.orderNo());
        if (memberNo == null && orderNo == null)
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "회원번호나 주문번호 중 하나로 찾아 주세요.");
        if (orderNo != null) {
            f.orderId = mapper.findOrderIdByNo(orderNo);
            c.append(", 주문번호 ").append(orderNo);
            if (f.orderId == null) return new Page(1, 0, 0, List.of(), c.toString());
        }
        if (memberNo != null) {
            f.memberId = mapper.findMemberIdByNo(memberNo);
            c.append(", 회원번호 ").append(memberNo);
            if (f.memberId == null) return new Page(1, 0, 0, List.of(), c.toString());
        }
        f.typeCd = blank(s.typeCd());
        f.channelCd = blank(s.channelCd());
        f.statusCd = blank(s.statusCd());
        if (f.typeCd != null) c.append(", 종류 ").append(f.typeCd);
        if (f.channelCd != null) c.append(", 채널 ").append(f.channelCd);
        if (f.statusCd != null) c.append(", 상태 ").append(f.statusCd);
        if (orderNo == null) {   // 회원번호로만 찾으면 기간 (주문번호면 그 주문 전부, IM-476 A)
            LocalDate to = s.to() != null ? s.to() : LocalDate.now(clock);
            LocalDate from = s.from() != null ? s.from() : to.minusDays(props.defaultDays() - 1L);
            if (from.isAfter(to) || from.plusDays(props.maxDays()).isBefore(to.plusDays(1)))
                throw new BusinessException(ErrorCode.INVALID_REQUEST, "기간은 " + props.maxDays() + "일까지입니다.");
            f.from = from.atStartOfDay();
            f.to = to.plusDays(1).atStartOfDay();
            c.append(", 기간 ").append(from).append("~").append(to);
        }
        int pg = page == null || page < 1 ? 1 : page;
        int sz = size == null || size < 1 ? 20 : Math.min(size, props.maxPageSize());
        c.append(", ").append(pg).append("쪽");
        long total = mapper.countSends(f);
        List<Map<String, Object>> rows = total == 0 ? List.of() : mapper.findSends(f, (pg - 1) * sz, sz);
        return new Page(pg, sz, total, rows, c.toString());
    }

    @Transactional(readOnly = true)
    public Detail send(long id) {
        Map<String, Object> s = mapper.findSend(id);
        if (s == null) throw new BusinessException(ErrorCode.NOTIFICATION_SEND_NOT_FOUND, "발송 기록이 없습니다.");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("send", s);
        body.put("attempts", mapper.findAttempts((String) s.get("SEND_KEY_VAL")));
        Long memberId = s.get("MEMBER_ID") == null ? null : ((Number) s.get("MEMBER_ID")).longValue();
        String guestOrderNo = memberId == null ? (String) s.get("ORDER_NO") : null;
        s.remove("MEMBER_ID");
        s.remove("ORDER_ID");
        return new Detail(body, memberId, guestOrderNo);
    }

    private static String blank(String v) {
        return v == null || v.isBlank() ? null : v.strip();
    }
}
