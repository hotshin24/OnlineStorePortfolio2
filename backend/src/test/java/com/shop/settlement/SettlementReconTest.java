package com.shop.settlement;

import com.shop.common.web.BusinessException;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 화면의 공통 파일 계약을 기존 PG·은행 적재기로 전달한다. DB 없이 검증. */
class SettlementReconTest {
    final SettlementReconMapper mapper = mock(SettlementReconMapper.class);
    final PgSettlementService pg = mock(PgSettlementService.class);
    final BankService bank = mock(BankService.class);
    final SettlementSource source = mock(SettlementSource.class);
    final SettlementReconService service = new SettlementReconService(mapper, pg, bank, source);
    final LocalDate day = LocalDate.of(2026, 12, 10);
    SettlementReconService.FileInfo info(String type, Long vendor) {
        return new SettlementReconService.FileInfo(type, vendor, day, day, null, null, null, null);
    }
    @Test void pgUploadKeepsRequesterAndReturnsLoadedLineCount() {
        var f = new PgSettlementMapper.ExternalFile(); f.lineCnt = 3;
        byte[] bytes = {1};
        when(pg.upload(7, 71, day, day, "pg.xlsx", bytes)).thenReturn(21L);
        when(pg.file(21)).thenReturn(f);
        assertThat(service.upload(7, info("PG_SETTLEMENT", 71L), "pg.xlsx", bytes).lineCnt()).isEqualTo(3);
        verifyNoInteractions(bank);
    }
    @Test void bankUploadCountsBothNewAndAlreadyKnownRows() {
        byte[] bytes = {1};
        when(bank.upload(7, day, day, "bank.xlsx", bytes)).thenReturn(new BankService.Uploaded(21, 2, 1));
        assertThat(service.upload(7, info("BANK_STATEMENT", null), "bank.xlsx", bytes).lineCnt()).isEqualTo(3);
        verifyNoInteractions(pg);
    }
    @Test void invalidOrUnsupportedMetadataCannotSilentlyDisappear() {
        assertThatThrownBy(() -> service.upload(7, info("COURIER_BILL", 71L), "x", new byte[0])).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.upload(7, info("PG_SETTLEMENT", null), "x", new byte[0])).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.upload(7, info("BANK_STATEMENT", 71L), "x", new byte[0])).isInstanceOf(BusinessException.class);
        var tax = new SettlementReconService.FileInfo("PG_SETTLEMENT", 71L, day, day, 100L, 10L, "invoice", day);
        assertThatThrownBy(() -> service.upload(7, tax, "x", new byte[0])).isInstanceOf(BusinessException.class);
        verifyNoInteractions(pg, bank);
    }
    @Test void duplicateUploadUsesExistingRejectionRatherThanReturningFalseSuccess() {
        byte[] bytes = {1};
        when(pg.upload(7, 71, day, day, "x", bytes)).thenThrow(new IllegalStateException("duplicate"));
        assertThatThrownBy(() -> service.upload(7, info("PG_SETTLEMENT", 71L), "x", bytes)).hasMessage("duplicate");
        verify(pg, never()).file(anyLong());
    }
    @Test void listsNormalizeEmptyFiltersAndBoundPagination() {
        when(mapper.files(null, null, 100, 0)).thenReturn(List.of());
        var result = service.files("", " ", 0, 200);
        assertThat(result.page()).isEqualTo(1); assertThat(result.size()).isEqualTo(100);
        verify(mapper).countFiles(null, null);
        assertThat(result.items()).isEmpty();
    }

    @Test void protectedScreenApisRejectAdminWithoutPermission() {
        var permissions = mock(com.shop.admin.mapper.AdminMapper.class);
        when(permissions.findEffectivePermissions(eq(9L), any())).thenReturn(List.of());
        var authz = new com.shop.admin.service.AdminAuthorization(permissions, mock(com.shop.admin.mapper.AdminAccountMapper.class), Clock.systemUTC());
        var interceptor = new com.shop.admin.web.AdminPermissionInterceptor(authz, mock(com.shop.admin.query.PiiAccessLogger.class));
        var type = com.shop.admin.api.AdminSettlementReconController.class;
        Object controller = mock(type);
        for (var method : type.getDeclaredMethods()) {
            assertThat(method.getAnnotation(com.shop.admin.web.AdminPermission.class)).isNotNull();
            var handler = new org.springframework.web.method.HandlerMethod(controller, method);
            assertThatThrownBy(() -> com.shop.common.actor.ActorContext.callAs(com.shop.common.actor.Actor.admin(9),
                () -> interceptor.preHandle(new org.springframework.mock.web.MockHttpServletRequest(), new org.springframework.mock.web.MockHttpServletResponse(), handler)))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(com.shop.common.web.ErrorCode.ADMIN_PERMISSION_DENIED));
        }
    }
    @Test void bankFilterIsInclusiveOfLastDayAndRunsRejectReversedPeriod() {
        service.bank("", "", day, day, true, 1, 50);
        verify(mapper).countBank(null, null, day, day.plusDays(1), true);
        verify(mapper).bank(null, null, day, day.plusDays(1), true, 50, 0);
        assertThatThrownBy(() -> service.runs(null, null, day, day.minusDays(1), 1, 50)).isInstanceOf(BusinessException.class);
    }
    @Test void mapperXmlParsesAndMapsEveryMethod() throws Exception {
        var config = new org.apache.ibatis.session.Configuration();
        try (var input = getClass().getResourceAsStream("/mapper/settlement/SettlementReconMapper.xml")) {
            new org.apache.ibatis.builder.xml.XMLMapperBuilder(input, config, "SettlementReconMapper.xml", config.getSqlFragments()).parse();
        }
        for (var method : SettlementReconMapper.class.getDeclaredMethods())
            assertThat(config.hasStatement(SettlementReconMapper.class.getName() + "." + method.getName())).isTrue();
        var params = new java.util.HashMap<String, Object>();
        params.put("direction", null); params.put("match", null); params.put("from", day); params.put("next", day.plusDays(1));
        params.put("unidentified", true); params.put("size", 50); params.put("offset", 0);
        String sql = config.getMappedStatement(SettlementReconMapper.class.getName() + ".bank").getBoundSql(params).getSql();
        assertThat(sql).contains("UNIDENTIFIED_WITHDRAWAL", "TRANSACTED_AT <", "ORDER BY").doesNotContain("BANK_SUMMARY_CN");
    }
}
