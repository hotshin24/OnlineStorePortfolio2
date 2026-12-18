package com.shop.stat.api;

import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.stat.service.StatService;
import com.shop.stat.service.StatService.Export;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 관리자 통계 API 10개 (구현 IM-221 A, 유입 경로 2개는 IM-761 A): 요약 카드, 매출·상품 판매 순위·회원·가입 유입 경로 화면과 각 엑셀 내려받기.
 * 권한은 (메뉴, 동작) = (SYS_STAT_SALES | SYS_STAT_PRODUCT | SYS_STAT_MEMBER, READ | EXPORT) (ST-32 B, ST-33 C, IM-220 A).
 * 요약 카드는 로그인한 관리자면 열 수 있고, 카드마다 서비스가 권한을 본다. 브랜드·창고 담당 범위는 적용하지 않는다 (ST-32 B).
 */
@RestController
@RequestMapping("/api/admin/stats")
public class AdminStatController {

    private static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final StatService stats;

    public AdminStatController(StatService stats) {
        this.stats = stats;
    }

    @GetMapping("/summary")
    public Map<String, Object> summary(@AuthenticationPrincipal AdminPrincipal admin) {
        return stats.summary(admin.adminUserId());
    }

    @GetMapping("/sales")
    @AdminPermission(menu = "SYS_STAT_SALES", action = "READ")
    public List<Map<String, Object>> sales(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                           @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                           @RequestParam(required = false) String channel) {
        return stats.sales(from, to, channel);
    }

    @GetMapping("/sales/export")
    @AdminPermission(menu = "SYS_STAT_SALES", action = "EXPORT")
    public ResponseEntity<byte[]> salesExport(@AuthenticationPrincipal AdminPrincipal admin,
                                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                              @RequestParam(required = false) String channel, HttpServletRequest req) {
        return file(stats.exportSales(admin.adminUserId(), from, to, channel, req.getRemoteAddr()));
    }

    @GetMapping("/products")
    @AdminPermission(menu = "SYS_STAT_PRODUCT", action = "READ")
    public List<Map<String, Object>> products(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                              @RequestParam(required = false) String groupBy, @RequestParam(required = false) Integer limit) {
        return stats.products(from, to, groupBy, limit);
    }

    @GetMapping("/products/export")
    @AdminPermission(menu = "SYS_STAT_PRODUCT", action = "EXPORT")
    public ResponseEntity<byte[]> productsExport(@AuthenticationPrincipal AdminPrincipal admin,
                                                 @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                 @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                 @RequestParam(required = false) String groupBy, @RequestParam(required = false) Integer limit,
                                                 HttpServletRequest req) {
        return file(stats.exportProducts(admin.adminUserId(), from, to, groupBy, limit, req.getRemoteAddr()));
    }

    @GetMapping("/members")
    @AdminPermission(menu = "SYS_STAT_MEMBER", action = "READ")
    public List<Map<String, Object>> members(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                             @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                             @RequestParam(required = false) String channel) {
        return stats.members(from, to, channel);
    }

    @GetMapping("/members/export")
    @AdminPermission(menu = "SYS_STAT_MEMBER", action = "EXPORT")
    public ResponseEntity<byte[]> membersExport(@AuthenticationPrincipal AdminPrincipal admin,
                                                @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                @RequestParam(required = false) String channel, HttpServletRequest req) {
        return file(stats.exportMembers(admin.adminUserId(), from, to, channel, req.getRemoteAddr()));
    }

    /** 가입 유입 경로 (ST-23 A, 구현 IM-761 A): basis JOIN | FIRST_VISIT (기본 JOIN), groupBy SOURCE | SOURCE_MEDIUM | CAMPAIGN (기본 SOURCE) */
    @GetMapping("/members/attribution")
    @AdminPermission(menu = "SYS_STAT_MEMBER", action = "READ")
    public List<Map<String, Object>> attribution(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                 @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                 @RequestParam(required = false) String basis, @RequestParam(required = false) String groupBy) {
        return stats.attribution(from, to, basis, groupBy);
    }

    @GetMapping("/members/attribution/export")
    @AdminPermission(menu = "SYS_STAT_MEMBER", action = "EXPORT")
    public ResponseEntity<byte[]> attributionExport(@AuthenticationPrincipal AdminPrincipal admin,
                                                    @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                    @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                    @RequestParam(required = false) String basis, @RequestParam(required = false) String groupBy,
                                                    HttpServletRequest req) {
        return file(stats.exportAttribution(admin.adminUserId(), from, to, basis, groupBy, req.getRemoteAddr()));
    }

    private static ResponseEntity<byte[]> file(Export e) {
        return ResponseEntity.ok().contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(e.fileName(), StandardCharsets.UTF_8).build().toString())
                .body(e.body());
    }
}
