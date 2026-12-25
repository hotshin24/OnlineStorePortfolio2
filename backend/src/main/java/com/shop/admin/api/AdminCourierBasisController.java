package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.courier.service.CourierRateService;
import com.shop.courier.service.RemoteAreaService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 택배사 운임표와 도서산간 기준표 (2차 배송, DC-252 A~DC-256 A). 메뉴 DLV_SHIPMENT. 창고마다 나뉘지 않는 회사 전체의 값이라 창고 범위는 보지 않는다.
 * 넣은 사람과 확인한 사람은 달라야 한다. 처리는 관리자 작업 로그에 남긴다.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminCourierBasisController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final CourierRateService rates;
    private final RemoteAreaService areas;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminCourierBasisController(CourierRateService rates, RemoteAreaService areas, ActionLogWriter actionLog, Clock clock) {
        this.rates = rates;
        this.areas = areas;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    public record RateUpdate(@NotNull CourierRateService.Input rate, @NotNull Long rowVersion) {}
    public record AreaUpdate(@NotNull RemoteAreaService.Input area, @NotNull Long rowVersion) {}
    public record VersionRequest(@NotNull Long rowVersion) {}
    public record EndRequest(@NotNull LocalDate endDt, @NotNull Long rowVersion) {}
    public record Created(long id) {}

    @GetMapping("/courier-rates")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    public CourierRateService.Page rates(@RequestParam(required = false) String type, @RequestParam(required = false) String boxSize, @RequestParam(required = false) String area,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date, @RequestParam(defaultValue = "false") boolean unverifiedOnly,
                                         @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return rates.list(type, boxSize, area, date, unverifiedOnly, page, size);
    }

    @GetMapping("/courier-rates/gaps")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    public List<CourierRateService.Gap> gaps(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return rates.gaps(date);
    }

    @PostMapping("/courier-rates")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Created> createRate(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @Valid @RequestBody CourierRateService.Input b) {
        long id = rates.create(b, p.adminUserId());
        log(p, req, "DLV_COURIER_RATE", id, "운임표 등록");
        return ResponseEntity.status(HttpStatus.CREATED).body(new Created(id));
    }

    @PutMapping("/courier-rates/{id}")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Void> updateRate(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody RateUpdate b) {
        rates.update(id, b.rate(), b.rowVersion(), p.adminUserId());
        return done(p, req, "DLV_COURIER_RATE", id, "운임표 고치기");
    }

    @PostMapping("/courier-rates/{id}/verify")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Void> verifyRate(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody VersionRequest b) {
        rates.verify(id, b.rowVersion(), p.adminUserId());
        return done(p, req, "DLV_COURIER_RATE", id, "운임표 확인");
    }

    @PostMapping("/courier-rates/{id}/end")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Void> endRate(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody EndRequest b) {
        rates.shorten(id, b.endDt(), b.rowVersion(), p.adminUserId());
        return done(p, req, "DLV_COURIER_RATE", id, "운임표 종료일 앞당기기");
    }

    @DeleteMapping("/courier-rates/{id}")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Void> deleteRate(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestParam long rowVersion) {
        rates.delete(id, rowVersion);
        return done(p, req, "DLV_COURIER_RATE", id, "운임표 지우기");
    }

    @GetMapping("/remote-areas")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    public RemoteAreaService.Page areas(@RequestParam(required = false) String postalCode, @RequestParam(required = false) String area, @RequestParam(required = false) String source,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date, @RequestParam(defaultValue = "false") boolean unverifiedOnly,
                                        @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return areas.list(postalCode, area, source, date, unverifiedOnly, page, size);
    }

    @PostMapping("/remote-areas")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Created> createArea(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @Valid @RequestBody RemoteAreaService.Input b) {
        long id = areas.create(b, p.adminUserId());
        log(p, req, "DLV_REMOTE_AREA_POSTCODE", id, "도서산간 기준 등록");
        return ResponseEntity.status(HttpStatus.CREATED).body(new Created(id));
    }

    @PutMapping("/remote-areas/{id}")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Void> updateArea(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody AreaUpdate b) {
        areas.update(id, b.area(), b.rowVersion(), p.adminUserId());
        return done(p, req, "DLV_REMOTE_AREA_POSTCODE", id, "도서산간 기준 고치기");
    }

    @PostMapping("/remote-areas/{id}/verify")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Void> verifyArea(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody VersionRequest b) {
        areas.verify(id, b.rowVersion(), p.adminUserId());
        return done(p, req, "DLV_REMOTE_AREA_POSTCODE", id, "도서산간 기준 확인");
    }

    @PostMapping("/remote-areas/{id}/end")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Void> endArea(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody EndRequest b) {
        areas.shorten(id, b.endDt(), b.rowVersion(), p.adminUserId());
        return done(p, req, "DLV_REMOTE_AREA_POSTCODE", id, "도서산간 기준 종료일 앞당기기");
    }

    @DeleteMapping("/remote-areas/{id}")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Void> deleteArea(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestParam long rowVersion) {
        areas.delete(id, rowVersion);
        return done(p, req, "DLV_REMOTE_AREA_POSTCODE", id, "도서산간 기준 지우기");
    }

    private ResponseEntity<Void> done(AdminPrincipal p, HttpServletRequest req, String table, long id, String work) {
        log(p, req, table, id, work);
        return ResponseEntity.noContent().build();
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String table, long id, String work) {
        actionLog.write(p.adminUserId(), "UPDATE", "DLV_SHIPMENT", req.getRemoteAddr(), JSON.writeValueAsString(Map.of("작업", work)), LocalDateTime.now(clock), table, id);
    }
}
