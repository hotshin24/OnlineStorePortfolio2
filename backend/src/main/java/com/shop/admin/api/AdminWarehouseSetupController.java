package com.shop.admin.api;

import org.springframework.transaction.annotation.Transactional;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.excel.ExcelForm;
import com.shop.warehouse.service.WarehouseSetupService;
import com.shop.warehouse.service.WarehouseSetupService.LocationInput;
import com.shop.warehouse.service.WarehouseSetupService.WarehouseInput;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * 창고·로케이션 관리자 API (관리자 운영 화면 ①, 구현 IM-619 A·IM-623 A·IM-624 A). 메뉴 SCM_WAREHOUSE_SETUP, 담당 창고만 보이고 고친다 (관리자 AD-44 B).
 * 엑셀은 같은 파일을 /check로 먼저 검사하고(저장 안 함) 저장한다. 바꾼 작업은 관리자 작업 로그 1행.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminWarehouseSetupController {

    static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String MENU = "SCM_WAREHOUSE_SETUP";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final WarehouseSetupService setup;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;
    private final com.shop.common.code.CodeCache codes;

    public AdminWarehouseSetupController(WarehouseSetupService setup, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock,
                                         com.shop.common.code.CodeCache codes) {
        this.codes = codes;
        this.setup = setup;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    public record Expect(LocalDateTime expectUpdatedAt) {}

    public record UsageRequest(String locationUsageCd, LocalDateTime expectUpdatedAt) {}

    public record StopRequest(String locationStopReasonCd, String locationStopReasonCn, LocalDateTime expectUpdatedAt) {}

    /** 고를 값 (관리자 11, IM-661 A): 1차 로케이션 용도 3개, 중지 사유, 창고 역할 이름, 담당 관리자 후보. 이름은 공통코드에서 */
    public record Options(List<List<String>> usages, List<List<String>> stopReasons, List<List<String>> roles, List<Map<String, Object>> admins) {}

    @GetMapping("/warehouses/options")
    @AdminPermission(menu = MENU, action = "READ")
    public Options options() {
        return new Options(named("WAREHOUSE_LOCATION_USAGE", WarehouseSetupService.USAGES.keySet()), named("WAREHOUSE_LOCATION_STOP_REASON", WarehouseSetupService.STOP_REASONS),
                named("WAREHOUSE_ROLE", null), setup.activeAdmins());
    }

    /** 공통코드 그룹의 사용 중 값 [코드, 이름]. only가 있으면 그 코드만 (서버가 받는 값) */
    private List<List<String>> named(String group, java.util.Collection<String> only) {
        List<List<String>> out = new java.util.ArrayList<>();
        for (com.shop.common.code.CodeRows.Value v : codes.values(group).values())
            if ("Y".equals(v.useYn) && (only == null || only.contains(v.codeCd))) out.add(List.of(v.codeCd, v.codeNm));
        return out;
    }

    // ---------------------------------------------------------------- 창고

    @GetMapping("/warehouses")
    @AdminPermission(menu = MENU, action = "READ")
    public List<Map<String, Object>> warehouses(@AuthenticationPrincipal AdminPrincipal p) {
        return setup.warehouses(authz.warehouseScopes(p.adminUserId()));
    }

    @GetMapping("/warehouses/{id}")
    @AdminPermission(menu = MENU, action = "READ")
    public Map<String, Object> warehouse(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        authz.requireWarehouses(p.adminUserId(), List.of(id));
        return setup.warehouse(id);
    }

    @Transactional
    @PutMapping("/warehouses/{id}")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> update(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody WarehouseInput body) {
        authz.requireWarehouses(p.adminUserId(), List.of(id));
        List<String> changed = setup.update(id, body);
        if (!changed.isEmpty()) log(p, req, "UPDATE", "SCM_WAREHOUSE", id, Map.of("작업", "창고 정보 수정", "바뀐 항목", changed));
        return setup.warehouse(id);
    }

    @Transactional
    @PostMapping("/warehouses/{id}/stop")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> stop(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Expect body) {
        authz.requireWarehouses(p.adminUserId(), List.of(id));
        setup.stop(id, body.expectUpdatedAt());
        log(p, req, "STATUS_CHANGE", "SCM_WAREHOUSE", id, Map.of("작업", "창고 사용 중지"));
        return setup.warehouse(id);
    }

    @Transactional
    @PostMapping("/warehouses/{id}/resume")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> resume(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Expect body) {
        authz.requireWarehouses(p.adminUserId(), List.of(id));
        setup.resume(id, body.expectUpdatedAt());
        log(p, req, "STATUS_CHANGE", "SCM_WAREHOUSE", id, Map.of("작업", "창고 다시 사용"));
        return setup.warehouse(id);
    }

    // ---------------------------------------------------------------- 로케이션

    @GetMapping("/warehouses/{id}/locations")
    @AdminPermission(menu = MENU, action = "READ")
    public WarehouseSetupService.LocationPage locations(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestParam(required = false) String usage,
                                                        @RequestParam(required = false) String useYn, @RequestParam(required = false) String keyword,
                                                        @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        authz.requireWarehouses(p.adminUserId(), List.of(id));
        return setup.locations(id, usage, useYn, keyword, page, size);
    }

    @PostMapping("/warehouses/{id}/locations")
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<Map<String, Object>> add(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody LocationInput body) {
        authz.requireWarehouses(p.adminUserId(), List.of(id));
        long warehouseLocationId = setup.addLocation(id, body);
        Map<String, Object> loc = setup.location(warehouseLocationId);
        log(p, req, "CREATE", "SCM_WAREHOUSE_LOCATION", warehouseLocationId, Map.of("작업", "로케이션 등록", "코드", loc.get("locationCd")));
        return ResponseEntity.status(HttpStatus.CREATED).body(loc);
    }

    /** 용도만 바꾼다. 구역·열·단·칸은 바꿀 수 없다 (IM-624 A) */
    @PutMapping("/locations/{id}")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> changeUsage(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody UsageRequest body) {
        scope(p, id);
        if (setup.changeUsage(id, body.locationUsageCd(), body.expectUpdatedAt()))
            log(p, req, "UPDATE", "SCM_WAREHOUSE_LOCATION", id, Map.of("작업", "로케이션 용도 변경", "용도", body.locationUsageCd()));
        return setup.location(id);
    }

    @PostMapping("/locations/{id}/stop")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> stopLocation(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody StopRequest body) {
        scope(p, id);
        setup.stopLocation(id, body.locationStopReasonCd(), body.locationStopReasonCn(), body.expectUpdatedAt());
        log(p, req, "STATUS_CHANGE", "SCM_WAREHOUSE_LOCATION", id, Map.of("작업", "로케이션 사용 중지", "사유", body.locationStopReasonCd()));
        return setup.location(id);
    }

    @PostMapping("/locations/{id}/resume")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> resumeLocation(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Expect body) {
        scope(p, id);
        setup.resumeLocation(id, body.expectUpdatedAt());
        log(p, req, "STATUS_CHANGE", "SCM_WAREHOUSE_LOCATION", id, Map.of("작업", "로케이션 다시 사용"));
        return setup.location(id);
    }

    @GetMapping("/locations/excel-template")
    @AdminPermission(menu = MENU, action = "READ")
    public ResponseEntity<byte[]> template() {
        return excel("location-template.xlsx", ExcelForm.template("로케이션", WarehouseSetupService.HEADERS));
    }

    @PostMapping("/locations/excel/check")
    @AdminPermission(menu = MENU, action = "WRITE")
    public WarehouseSetupService.LocationCheck check(@AuthenticationPrincipal AdminPrincipal p, @RequestPart("file") MultipartFile file) throws IOException {
        return setup.checkExcel(file.getBytes(), authz.warehouseScopes(p.adminUserId()));
    }

    @PostMapping("/locations/excel")
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<Map<String, Object>> save(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestPart("file") MultipartFile file) throws IOException {
        int n = setup.saveExcel(file.getBytes(), authz.warehouseScopes(p.adminUserId()));
        log(p, req, "CREATE", "SCM_WAREHOUSE_LOCATION", null, Map.of("작업", "로케이션 엑셀 등록", "건수", n));
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("savedCnt", n));
    }

    static ResponseEntity<byte[]> excel(String name, byte[] body) {
        return ResponseEntity.ok().header("Content-Type", XLSX).header("Content-Disposition", "attachment; filename=\"" + name + "\"").body(body);
    }

    private void scope(AdminPrincipal p, long warehouseLocationId) {
        authz.requireWarehouses(p.adminUserId(), List.of(((Number) setup.location(warehouseLocationId).get("warehouseId")).longValue()));
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, String table, Long id, Map<String, Object> ref) {
        LocalDateTime at = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        String json = JSON.writeValueAsString(ref);
        if (id == null) actionLog.write(p.adminUserId(), type, MENU, req.getRemoteAddr(), json, at);
        else actionLog.write(p.adminUserId(), type, MENU, req.getRemoteAddr(), json, at, table, id);
    }
}
