package com.shop.admin.api;

import com.shop.admin.query.AccessReason;
import com.shop.admin.query.AdminPiiDownloadService;
import com.shop.admin.query.AdminPiiDownloadService.Download;
import com.shop.admin.query.AdminQueryService.MemberSearch;
import com.shop.admin.query.AdminQueryService.OrderSearch;
import com.shop.admin.query.PiiAccessLogger;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.PiiQuery;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 회원·주문 개인정보 다운로드 API 2개 (구현 IM-690 A). 권한 (MBR_MEMBER, DOWNLOAD)·(ORD_ORDER, DOWNLOAD)는 1차 시드에서 최고 관리자만 (AD-43 A).
 * 파일 암호가 주소나 서버 기록에 남지 않게 POST 본문으로 받는다. 접속 기록(대상 회원 상세 포함)이 커밋된 뒤에만 파일을 준다.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminPiiDownloadController {

    private static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    /** 조건은 회원 목록과 같다 */
    public record MemberDownload(LocalDate from, LocalDate to, String status, String memberNo, String email, String phone,
                                 String name, String grade, Boolean excludeTest, List<String> groups, String filePassword) {
        @Override
        public String toString() {
            return "MemberDownload" + groups;   // 조건의 이름·연락처와 파일 암호가 기록에 찍히지 않게
        }
    }

    /** 조건은 주문 목록과 같다 */
    public record OrderDownload(LocalDate from, LocalDate to, String status, String orderNo, String memberNo, String recipientPhone, String ordererPhone,
                                Boolean holdOnly, Integer supplyDueDays, Boolean guestOnly, String salesChannel, Boolean resaleOnly,
                                LocalDate paidFrom, LocalDate paidTo, Boolean excludeTest,
                                List<String> groups, String filePassword) {
        @Override
        public String toString() {
            return "OrderDownload" + groups;
        }
    }

    private final AdminPiiDownloadService downloads;
    private final PiiAccessLogger accessLog;

    public AdminPiiDownloadController(AdminPiiDownloadService downloads, PiiAccessLogger accessLog) {
        this.downloads = downloads;
        this.accessLog = accessLog;
    }

    @PostMapping("/members/download")
    @AdminPermission(menu = "MBR_MEMBER", action = "DOWNLOAD")
    @PiiQuery(type = "DOWNLOAD")
    public ResponseEntity<byte[]> members(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody MemberDownload b) {
        return logged(req, p, "MBR_MEMBER", downloads.members(new MemberSearch(b.from(), b.to(), b.status(), b.memberNo(), b.email(), b.phone(),
                        b.name(), b.grade(), Boolean.TRUE.equals(b.excludeTest())),
                b.groups(), b.filePassword(), AccessReason.of(req)));
    }

    @PostMapping("/orders/download")
    @AdminPermission(menu = "ORD_ORDER", action = "DOWNLOAD")
    @PiiQuery(type = "DOWNLOAD")
    public ResponseEntity<byte[]> orders(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody OrderDownload b) {
        return logged(req, p, "ORD_ORDER", downloads.orders(new OrderSearch(b.from(), b.to(), b.status(), b.orderNo(), b.memberNo(), b.recipientPhone(),
                        b.ordererPhone(), Boolean.TRUE.equals(b.holdOnly()), b.supplyDueDays(), Boolean.TRUE.equals(b.guestOnly()), b.salesChannel(), Boolean.TRUE.equals(b.resaleOnly()),
                        b.paidFrom(), b.paidTo(), Boolean.TRUE.equals(b.excludeTest())),
                b.groups(), b.filePassword(), AccessReason.of(req)));
    }

    private ResponseEntity<byte[]> logged(HttpServletRequest req, AdminPrincipal p, String menu, Download d) {
        accessLog.download(req, p.adminUserId(), p.adminSessionId(), menu, d.condition(), d.memberIds());
        return ResponseEntity.ok().contentType(XLSX).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + d.fileName() + "\"").body(d.body());
    }
}
