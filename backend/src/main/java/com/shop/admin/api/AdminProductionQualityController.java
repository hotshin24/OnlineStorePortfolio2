package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.production.service.ProductionQualityService;
import com.shop.production.service.ProductionQualityService.ConfirmForm;
import com.shop.production.service.ProductionQualityService.InspectForm;
import com.shop.production.service.ProductionQualityService.StepForm;
import com.shop.production.service.ProductionQualityService.SwatchForm;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 납기 확인, 공정 일정, 공장 검품, 기준 견본 관리자 API (4차, WC-415 A). 메뉴 SCM_PRODUCTION_QUALITY(AD-34 A). 발주에 딸린 것은 담당 브랜드만, 견본은 컬러 기준이라 범위가 없다 */
@RestController
@RequestMapping("/api/admin")
public class AdminProductionQualityController {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String MENU = "SCM_PRODUCTION_QUALITY";

    public record Schedule(Long scheduleVer, List<StepForm> steps) {}

    /** seenStatusCd: 화면에서 본 상태 */
    public record Lend(String seenStatusCd, long vendorId, LocalDate returnDueDt) {}

    public record TakeBack(String seenStatusCd, String storageLocationDesc) {}

    public record Dispose(String seenStatusCd, String reason) {}

    public record Verified(LocalDate verifiedDt, LocalDate nextVerificationDueDt) {}

    private final ProductionQualityService quality;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminProductionQualityController(ProductionQualityService quality, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.quality = quality;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    /** 다음 확인일이나 공정 예정일이 지난 발주 */
    @GetMapping("/production-tracking/overdue")
    @AdminPermission(menu = "SCM_PRODUCTION_QUALITY", action = "READ")
    public List<Map<String, Object>> overdue(@AuthenticationPrincipal AdminPrincipal p) {
        List<Long> b = authz.brandScopes(p.adminUserId());
        return quality.overdue(b.contains(-1L) ? null : b.isEmpty() ? List.of(0L) : b);
    }

    @GetMapping("/production-tracking/{orderNo}")
    @AdminPermission(menu = "SCM_PRODUCTION_QUALITY", action = "READ")
    public Map<String, Object> ofOrder(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String orderNo) {
        brand(p, orderNo);
        return quality.ofOrder(orderNo);
    }

    /** confirmation: ConfirmForm의 JSON, evidence: PDF(없어도 됨) */
    @PostMapping("/production-tracking/{orderNo}/delivery-confirmations")
    @AdminPermission(menu = "SCM_PRODUCTION_QUALITY", action = "WRITE")
    public ResponseEntity<Map<String, Object>> confirm(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String orderNo, @RequestPart("confirmation") ConfirmForm b,
                                                       @RequestPart(name = "evidence", required = false) MultipartFile evidence) throws IOException {
        brand(p, orderNo);
        if (b.inboundPlanId() != null && !orderNo.equals(quality.orderNoOfPlan(b.inboundPlanId()))) throw new BusinessException(ErrorCode.PRODUCTION_RECORD_INPUT_INVALID, "이 발주의 납품이 아닙니다.");
        long id = quality.confirm(p.adminUserId(), b, evidence == null ? null : evidence.getBytes());
        log(p, req, "CREATE", "SCM_DELIVERY_CONFIRMATION", id, "납기 확인");
        return ResponseEntity.status(HttpStatus.CREATED).body(quality.ofOrder(orderNo));
    }

    @GetMapping("/production-tracking/{orderNo}/delivery-confirmations/{id}/evidence")
    @AdminPermission(menu = "SCM_PRODUCTION_QUALITY", action = "READ")
    public ResponseEntity<byte[]> evidence(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String orderNo, @PathVariable long id) {
        brand(p, orderNo);
        return file(quality.evidence(orderNo, id), MediaType.APPLICATION_PDF, orderNo + "_confirmation_" + id + ".pdf");
    }

    /** 단계 전체를 순서대로 저장한다 */
    @PutMapping("/production-tracking/{orderNo}/schedule")
    @AdminPermission(menu = "SCM_PRODUCTION_QUALITY", action = "WRITE")
    public Map<String, Object> schedule(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String orderNo, @RequestBody Schedule b) {
        brand(p, orderNo);
        quality.saveSchedule(p.adminUserId(), orderNo, b.scheduleVer(), b.steps());
        log(p, req, "UPDATE", null, null, "공정 일정 " + orderNo);
        return quality.ofOrder(orderNo);
    }

    /** inspection: InspectForm의 JSON, photos: 사진 10장까지 */
    @PostMapping("/production-tracking/{orderNo}/factory-inspections")
    @AdminPermission(menu = "SCM_PRODUCTION_QUALITY", action = "WRITE")
    public ResponseEntity<Map<String, Object>> inspect(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String orderNo, @RequestPart("inspection") InspectForm b,
                                                       @RequestPart(name = "photos", required = false) List<MultipartFile> photos) throws IOException {
        brand(p, orderNo);
        List<byte[]> bytes = new ArrayList<>();
        if (photos != null) for (MultipartFile f : photos) bytes.add(f.getBytes());
        long id = quality.inspect(p.adminUserId(), orderNo, b, bytes);
        log(p, req, "CREATE", "SCM_FACTORY_INSPECTION", id, "공장 검품");
        return ResponseEntity.status(HttpStatus.CREATED).body(quality.ofOrder(orderNo));
    }

    /** sn은 0부터 */
    @GetMapping("/production-tracking/{orderNo}/factory-inspections/{id}/photos/{sn}")
    @AdminPermission(menu = "SCM_PRODUCTION_QUALITY", action = "READ")
    public ResponseEntity<byte[]> photo(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String orderNo, @PathVariable long id, @PathVariable int sn) {
        brand(p, orderNo);
        byte[] b = quality.photo(orderNo, id, sn);
        boolean png = (b[0] & 0xFF) == 0x89;
        return file(b, png ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG, orderNo + "_" + id + "_" + sn + (png ? ".png" : ".jpg"));
    }

    // ---------------------------------------------------------------- 기준 견본

    @GetMapping("/color-swatches")
    @AdminPermission(menu = "SCM_PRODUCTION_QUALITY", action = "READ")
    public List<Map<String, Object>> swatches(@RequestParam(required = false) Long colorId, @RequestParam(required = false) String status, @RequestParam(defaultValue = "false") boolean overdue) {
        if (status != null && !Set.of("STORED", "LENT", "DISPOSED").contains(status)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "견본 상태가 틀렸습니다.");
        return quality.swatches(colorId, status, overdue);
    }

    @GetMapping("/color-swatches/{id}/history")
    @AdminPermission(menu = "SCM_PRODUCTION_QUALITY", action = "READ")
    public List<Map<String, Object>> swatchHistory(@PathVariable long id) { return quality.swatchHistory(id); }

    @PostMapping("/color-swatches")
    @AdminPermission(menu = "SCM_PRODUCTION_QUALITY", action = "WRITE")
    public ResponseEntity<Map<String, Object>> addSwatch(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody SwatchForm b) {
        long id = quality.addSwatch(b);
        log(p, req, "CREATE", "SCM_COLOR_SWATCH", id, "견본 등록");
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("colorSwatchId", id));
    }

    @PostMapping("/color-swatches/{id}/lend")
    @AdminPermission(menu = "SCM_PRODUCTION_QUALITY", action = "WRITE")
    public void lend(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Lend b) {
        quality.lend(id, b.seenStatusCd(), b.vendorId(), b.returnDueDt());
        log(p, req, "STATUS_CHANGE", "SCM_COLOR_SWATCH", id, "견본 빌려줌");
    }

    @PostMapping("/color-swatches/{id}/return")
    @AdminPermission(menu = "SCM_PRODUCTION_QUALITY", action = "WRITE")
    public void takeBack(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody TakeBack b) {
        quality.takeBack(id, b.seenStatusCd(), b.storageLocationDesc());
        log(p, req, "STATUS_CHANGE", "SCM_COLOR_SWATCH", id, "견본 돌려받음");
    }

    @PostMapping("/color-swatches/{id}/dispose")
    @AdminPermission(menu = "SCM_PRODUCTION_QUALITY", action = "WRITE")
    public void dispose(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Dispose b) {
        quality.dispose(id, b.seenStatusCd(), b.reason());
        log(p, req, "STATUS_CHANGE", "SCM_COLOR_SWATCH", id, "견본 폐기");
    }

    @PostMapping("/color-swatches/{id}/verification")
    @AdminPermission(menu = "SCM_PRODUCTION_QUALITY", action = "WRITE")
    public void verified(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Verified b) {
        quality.verified(id, b.verifiedDt(), b.nextVerificationDueDt());
        log(p, req, "UPDATE", "SCM_COLOR_SWATCH", id, "견본 색 확인");
    }

    // ---------------------------------------------------------------- 안에서만

    private void brand(AdminPrincipal p, String orderNo) {
        Long b = quality.brandOfOrder(orderNo);
        if (b != null) authz.requireBrands(p.adminUserId(), List.of(b));
    }

    private static ResponseEntity<byte[]> file(byte[] body, MediaType type, String name) {
        return ResponseEntity.ok().contentType(type).header("Content-Disposition", "attachment; filename=\"" + name + "\"").header("X-Content-Type-Options", "nosniff")
                .header("Cache-Control", "no-store").body(body);
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, String table, Long id, String what) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("작업", what);
        LocalDateTime now = LocalDateTime.now(clock);
        if (table == null) actionLog.write(p.adminUserId(), type, MENU, req.getRemoteAddr(), JSON.writeValueAsString(m), now);
        else actionLog.write(p.adminUserId(), type, MENU, req.getRemoteAddr(), JSON.writeValueAsString(m), now, table, id);
    }
}
