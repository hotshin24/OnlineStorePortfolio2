package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.service.PriceChangeService;
import com.shop.product.service.PriceUploadService;
import com.shop.product.service.SetComponentService;
import com.shop.product.service.StyleAdminService;
import com.shop.product.service.StyleLifecycleService;
import com.shop.product.service.StyleMediaService;
import com.shop.product.service.StyleRevisionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** 상품·가격 관리자 작업 로그: 직접 적은 글은 넣지 않고, 거절되면 남기지 않으며, 로그를 쓰지 못해도 끝난 작업을 다시 하지 않는다 (SY-7 A, STB-85). DB 없음 */
class AdminActionLogTest {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-25T01:00:00Z"), ZoneId.of("Asia/Seoul"));
    static final AdminPrincipal ADMIN = new AdminPrincipal(9, 1, "qa.park", AdminPrincipal.Stage.ACTIVE);
    /** 관리자가 사유 칸에 고객 정보를 적은 경우 */
    static final String MEMO = "홍길동 010-1234-5678 서울시 강남구 테헤란로 1 요청";

    final ActionLogWriter writer = mock(ActionLogWriter.class);
    final PriceChangeService prices = mock(PriceChangeService.class);
    final StyleAdminService styles = mock(StyleAdminService.class);
    final StyleLifecycleService lifecycle = mock(StyleLifecycleService.class);
    final AdminPriceController price = new AdminPriceController(prices, mock(PriceUploadService.class), mock(AdminAuthorization.class), writer, CLOCK);
    final AdminStyleController style = new AdminStyleController(styles, mock(StyleRevisionService.class), mock(StyleMediaService.class),
            mock(AdminAuthorization.class), lifecycle, mock(SetComponentService.class), writer, CLOCK);
    final MockHttpServletRequest req = new MockHttpServletRequest();

    @BeforeEach
    void setUp() {
        when(prices.requestId("PCR-1")).thenReturn(77L);
        when(styles.brandOfStyle(4)).thenReturn(1L);
    }

    @Test
    @DisplayName("의견과 사유 상세에 적은 이름·휴대폰·주소는 작업 로그에 들어가지 않고, 작업 이름·번호·사유 코드만 남는다")
    void noFreeText() {
        when(prices.withdrawRequest(9, "PCR-1", "PLAN_CHANGED", MEMO)).thenReturn(new PriceChangeService.Withdrawn("PCR-1", List.of()));
        when(lifecycle.changeStyle(4, StyleLifecycleService.Action.SUSPEND, "OTHER", MEMO))
                .thenReturn(new StyleLifecycleService.Result(4, "SUSPENDED", List.of(), List.of()));

        price.reject(ADMIN, req, "PCR-1", new AdminPriceController.CommentRequest(MEMO));
        price.withdrawRequest(ADMIN, req, "PCR-1", new AdminPriceController.WithdrawRequest("PLAN_CHANGED", MEMO));
        style.reject(ADMIN, req, 4, new AdminStyleController.ReasonRequest(MEMO));
        style.styleSaleStatus(ADMIN, req, 4, new AdminStyleController.SaleStatusRequest(StyleLifecycleService.Action.SUSPEND, "OTHER", MEMO));

        ArgumentCaptor<String> ref = ArgumentCaptor.forClass(String.class);
        verify(writer, times(4)).write(eq(9L), anyString(), anyString(), eq("127.0.0.1"), ref.capture(), any(LocalDateTime.class), anyString(), anyLong());
        assertThat(ref.getAllValues()).containsExactly(
                "{\"작업\":\"가격 변경 반려\",\"요청번호\":\"PCR-1\"}",
                "{\"작업\":\"가격 변경 요청 철회\",\"요청번호\":\"PCR-1\",\"사유코드\":\"PLAN_CHANGED\"}",
                "{\"작업\":\"검수 반려\"}",
                "{\"작업\":\"판매 상태 변경\",\"동작\":\"SUSPEND\",\"사유코드\":\"OTHER\"}");
    }

    @Test
    @DisplayName("거절된 요청은 작업 로그를 남기지 않는다")
    void rejectedLeavesNoLog() {
        when(prices.approve(9, "PCR-1", null)).thenThrow(new BusinessException(ErrorCode.PRICE_REQUEST_INVALID, "거절"));
        assertThatThrownBy(() -> price.approve(ADMIN, req, "PCR-1", null)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(writer);
    }

    @Test
    @DisplayName("작업 로그를 쓰지 못하면 오류로 알리고, 이미 끝난 작업을 다시 부르지 않는다 (지금 동작, 로그는 빠진다)")
    void logFailureAfterWork() {
        doThrow(new IllegalStateException("로그 저장 실패")).when(writer)
                .write(anyLong(), anyString(), anyString(), anyString(), anyString(), any(LocalDateTime.class), anyString(), anyLong());
        assertThatThrownBy(() -> price.approve(ADMIN, req, "PCR-1", null)).hasMessage("로그 저장 실패");
        verify(prices, times(1)).approve(9, "PCR-1", null);
        verify(prices, never()).withdrawRequest(anyLong(), anyString(), any(), any());
    }
}
