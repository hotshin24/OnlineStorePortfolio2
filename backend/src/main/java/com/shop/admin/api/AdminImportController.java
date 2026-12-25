package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.importing.service.ExchangeRateService;
import com.shop.sourcing.service.SourcingQueryService.Page;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/** 해외 조달 관리자 API (생산·소싱 WC-409 A, WC-413 A, WC-414 A). 메뉴 SCM_IMPORT_COST. 환율은 담당 범위가 없다 */
@RestController
@RequestMapping("/api/admin")
public class AdminImportController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record NewRate(String currencyCd, String exchangeRateTypeCd, LocalDate applyStartDt, LocalDate applyEndDt, LocalDate rateNoticeDt, BigDecimal exchangeRateVal) {}

    public record CorrectRate(BigDecimal exchangeRateVal, LocalDate rateNoticeDt, String reason) {}

    private final ExchangeRateService rates;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminImportController(ExchangeRateService rates, ActionLogWriter actionLog, Clock clock) {
        this.rates = rates;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    /** 상태 STATE_CD: UNVERIFIED(확인 전, 쓰지 않음), IN_USE, CORRECTED(정정됨) */
    @GetMapping("/exchange-rates")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "READ")
    public Page rates(@RequestParam(required = false) String currencyCd, @RequestParam(required = false) String typeCd,
                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                      @RequestParam(defaultValue = "false") boolean unverifiedOnly, @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return rates.list(currencyCd, typeCd, from, to, unverifiedOnly, page, size);
    }

    @PostMapping("/exchange-rates")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> register(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody NewRate b) {
        long id = rates.register(b.currencyCd(), b.exchangeRateTypeCd(), b.applyStartDt(), b.applyEndDt(), b.rateNoticeDt(), b.exchangeRateVal());
        log(p, req, "CREATE", id, "환율 등록", b.currencyCd() + " " + b.exchangeRateVal());
        return Map.of("exchangeRateId", id);
    }

    /** 정정 행을 새로 만든다. 확인을 마쳐야 앞의 것을 대신한다 */
    @PostMapping("/exchange-rates/{id}/correct")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> correct(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody CorrectRate b) {
        long n = rates.correct(id, b.exchangeRateVal(), b.rateNoticeDt(), b.reason());
        log(p, req, "CREATE", n, "환율 정정", id + " → " + b.exchangeRateVal());
        return Map.of("exchangeRateId", n);
    }

    @PostMapping("/exchange-rates/{id}/verify")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public void verify(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id) {
        rates.verify(p.adminUserId(), id);
        log(p, req, "APPROVAL", id, "환율 확인", null);
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, long id, String what, String value) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("작업", what);
        if (value != null) m.put("값", value);
        actionLog.write(p.adminUserId(), type, "SCM_IMPORT_COST", req.getRemoteAddr(), JSON.writeValueAsString(m), LocalDateTime.now(clock), "SCM_EXCHANGE_RATE", id);
    }
}
