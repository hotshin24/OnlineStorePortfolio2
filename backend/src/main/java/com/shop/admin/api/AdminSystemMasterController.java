package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.system.service.SystemMasterService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 관리자 영업일 달력·외부 업체 API (관리자 시스템 화면 ③, 시스템 SY-20 A·SY-21 A, 구현 IM-550 A). 7개.
 * <ul>
 *   <li>권한: 조회 (메뉴, READ), 변경 (메뉴, WRITE). 메뉴는 SYS_BUSINESS_CALENDAR, SYS_EXTERNAL_VENDOR (관리자 AD-38 A).</li>
 *   <li>변경 본문에는 화면에서 본 수정 일시 expectUpdatedAt(고친 적 없으면 null)이 필요하다. 응답은 그 행.</li>
 *   <li>작업 로그: 달력 수정·업체 수정 UPDATE, 업체 등록 CREATE, 사용 중지·재개 STATUS_CHANGE. 참고 JSON에 바뀐 항목 이름만 (관리자 AD-49 A와 같은 방식).</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/admin")
public class AdminSystemMasterController {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String CAL = "SYS_BUSINESS_CALENDAR";
    private static final String VENDOR = "SYS_EXTERNAL_VENDOR";

    private final SystemMasterService masters;
    private final ActionLogWriter actionLog;
    private final Clock clock;
    private final com.shop.common.code.CodeCache codes;

    public AdminSystemMasterController(SystemMasterService masters, ActionLogWriter actionLog, Clock clock, com.shop.common.code.CodeCache codes) {
        this.codes = codes;
        this.masters = masters;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 영업일 달력

    @GetMapping("/business-calendar")
    @AdminPermission(menu = CAL, action = "READ")
    public List<Map<String, Object>> calendar(@RequestParam String month) {
        return masters.calendar(month);
    }

    @PutMapping("/business-calendar/{date}")
    @AdminPermission(menu = CAL, action = "WRITE")
    public Map<String, Object> updateCalendarDay(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String date,
                                                 @RequestBody Map<String, Object> body) {
        LocalDate dt;
        try {
            dt = LocalDate.parse(date);
        } catch (DateTimeParseException e) {
            throw new BusinessException(ErrorCode.CALENDAR_INPUT_INVALID, "날짜는 YYYY-MM-DD입니다.");
        }
        List<String> changed = masters.updateCalendarDay(p.adminUserId(), dt, body);
        if (!changed.isEmpty()) log(p, req, CAL, "UPDATE", "SYS_BUSINESS_CALENDAR", null, Map.of("작업", "영업일 달력 수정", "날짜", date, "바뀐 항목", changed));
        return masters.calendar(date.substring(0, 7)).stream().filter(r -> dt.equals(r.get("calendarDt"))).findFirst().orElseThrow();
    }

    // ---------------------------------------------------------------- 외부 업체

    /** 고를 값 (관리자 13, 구현 IM-702 A): 서버가 받는 업체 유형과 그 이름(공통코드 EXTERNAL_VENDOR_TYPE, 없으면 코드), 담당 관리자 후보 */
    public record VendorOptions(List<List<String>> types, List<Map<String, Object>> admins) {}

    @GetMapping("/external-vendors/options")
    @AdminPermission(menu = VENDOR, action = "READ")
    public VendorOptions vendorOptions() {
        Map<String, com.shop.common.code.CodeRows.Value> names = codes.values("EXTERNAL_VENDOR_TYPE");
        List<List<String>> types = new java.util.ArrayList<>();
        for (String cd : new java.util.TreeSet<>(SystemMasterService.VENDOR_TYPES)) {
            com.shop.common.code.CodeRows.Value v = names.get(cd);
            types.add(List.of(cd, v == null ? cd : v.codeNm));
        }
        return new VendorOptions(types, masters.activeAdmins());
    }

    @GetMapping("/external-vendors")
    @AdminPermission(menu = VENDOR, action = "READ")
    public List<Map<String, Object>> vendors(@RequestParam(required = false) String vendorTypeCd, @RequestParam(required = false) String useYn) {
        return masters.vendors(vendorTypeCd, useYn);
    }

    @GetMapping("/external-vendors/{id}")
    @AdminPermission(menu = VENDOR, action = "READ")
    public Map<String, Object> vendor(@PathVariable long id) {
        return masters.vendor(id);
    }

    @PostMapping("/external-vendors")
    @AdminPermission(menu = VENDOR, action = "WRITE")
    public ResponseEntity<Map<String, Object>> createVendor(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody Map<String, Object> body) {
        long id = masters.createVendor(p.adminUserId(), body);
        log(p, req, VENDOR, "CREATE", "SYS_EXTERNAL_VENDOR", id, Map.of("작업", "외부 업체 등록", "업체 코드", String.valueOf(body.get("vendorCd"))));
        return ResponseEntity.status(HttpStatus.CREATED).body(masters.vendor(id));
    }

    @PutMapping("/external-vendors/{id}")
    @AdminPermission(menu = VENDOR, action = "WRITE")
    public Map<String, Object> updateVendor(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id,
                                            @RequestBody Map<String, Object> body) {
        List<String> changed = masters.updateVendor(p.adminUserId(), id, body);
        if (!changed.isEmpty()) log(p, req, VENDOR, "UPDATE", "SYS_EXTERNAL_VENDOR", id, Map.of("작업", "외부 업체 수정", "바뀐 항목", changed));
        return masters.vendor(id);
    }

    @PostMapping("/external-vendors/{id}/stop")
    @AdminPermission(menu = VENDOR, action = "WRITE")
    public Map<String, Object> stopVendor(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id,
                                          @RequestBody Map<String, Object> body) {
        masters.stopVendor(p.adminUserId(), id, body);
        log(p, req, VENDOR, "STATUS_CHANGE", "SYS_EXTERNAL_VENDOR", id, Map.of("작업", "외부 업체 사용 중지"));
        return masters.vendor(id);
    }

    @PostMapping("/external-vendors/{id}/resume")
    @AdminPermission(menu = VENDOR, action = "WRITE")
    public Map<String, Object> resumeVendor(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id,
                                            @RequestBody Map<String, Object> body) {
        masters.resumeVendor(p.adminUserId(), id, body);
        log(p, req, VENDOR, "STATUS_CHANGE", "SYS_EXTERNAL_VENDOR", id, Map.of("작업", "외부 업체 사용 재개"));
        return masters.vendor(id);
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String menu, String type, String table, Long id, Map<String, Object> ref) {
        LocalDateTime at = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        String json = JSON.writeValueAsString(new LinkedHashMap<>(ref));
        if (id == null) actionLog.write(p.adminUserId(), type, menu, req.getRemoteAddr(), json, at);
        else actionLog.write(p.adminUserId(), type, menu, req.getRemoteAddr(), json, at, table, id);
    }
}
