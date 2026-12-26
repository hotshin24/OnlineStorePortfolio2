package com.shop.admin.api;

import org.springframework.transaction.annotation.Transactional;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.code.CodeRows;
import com.shop.system.service.CodeAdminService;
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
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 관리자 공통코드·정책값 API 6개 (관리자 운영 화면 ④, 공통코드 CM-19 A~CM-25 A, 구현 IM-572 A).
 * <ul>
 *   <li>그룹 목록·그룹 상세(값·쓰는 컬럼)는 (SYS_CODE, READ), 그룹 수정·값 추가·값 수정·정책값 수정은 (SYS_CODE, WRITE).</li>
 *   <li>정책값 수정 본문에는 까닭 reason(1~500자)이 필수다 (CM-61 A, STB-127).</li>
 *   <li>수정 본문에는 화면에서 본 행 버전 rowVer가 필요하다. 다르면 409 ROW_VERSION_CONFLICT (CM-25 A).</li>
 *   <li>바뀐 값은 데이터 변경 로그(SY-78 A), 값 추가는 작업 로그 CREATE, 수정은 작업 로그 UPDATE에 바뀐 항목 이름만.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/admin/codes")
public class AdminCodeController {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String MENU = "SYS_CODE";

    private final CodeAdminService codes;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminCodeController(CodeAdminService codes, ActionLogWriter actionLog, Clock clock) {
        this.codes = codes;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    @GetMapping("/groups")
    @AdminPermission(menu = MENU, action = "READ")
    public List<Map<String, Object>> groups(@RequestParam(required = false) String ownerDomainCd, @RequestParam(required = false) String keyword) {
        return codes.groups(ownerDomainCd, keyword);
    }

    @GetMapping("/groups/{groupCd}")
    @AdminPermission(menu = MENU, action = "READ")
    public Map<String, Object> group(@PathVariable String groupCd) {
        return codes.group(groupCd);
    }

    @Transactional
    @PutMapping("/groups/{groupCd}")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> updateGroup(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String groupCd,
                                           @RequestBody Map<String, Object> body) {
        List<String> changed = codes.updateGroup(groupCd, body);
        if (!changed.isEmpty()) log(p, req, "UPDATE", "SYS_CODE_GROUP", (Long) codes.group(groupCd).get("codeGroupId"),
                Map.of("작업", "공통코드 그룹 수정", "그룹", groupCd, "바뀐 항목", changed));
        return codes.group(groupCd);
    }

    @PostMapping("/groups/{groupCd}/values")
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<Map<String, Object>> addValue(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String groupCd,
                                                        @RequestBody Map<String, Object> body) {
        long id = codes.addValue(groupCd, body);
        log(p, req, "CREATE", "SYS_CODE", id, Map.of("작업", "공통코드 값 추가", "그룹", groupCd, "코드", String.valueOf(body.get("codeCd"))));
        return ResponseEntity.status(HttpStatus.CREATED).body(codes.group(groupCd));
    }

    @Transactional
    @PutMapping("/values/{codeId}")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> updateValue(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long codeId,
                                           @RequestBody Map<String, Object> body) {
        List<String> changed = codes.updateValue(codeId, body);
        CodeRows.Value v = codes.value(codeId);
        if (!changed.isEmpty()) log(p, req, "UPDATE", "SYS_CODE", codeId, Map.of("작업", "공통코드 값 수정", "그룹", v.codeGroupCd, "코드", v.codeCd, "바뀐 항목", changed));
        return codes.group(v.codeGroupCd);
    }

    @Transactional
    @PutMapping("/policies/{codeId}")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> updatePolicy(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long codeId,
                                            @RequestBody Map<String, Object> body) {
        Object[] ba = codes.updatePolicy(codeId, body);
        CodeRows.Value v = codes.value(codeId);
        if (!java.util.Objects.equals(ba[0], ba[1]))
            log(p, req, "UPDATE", "SYS_CODE", codeId, Map.of("작업", "정책값 수정", "그룹", v.codeGroupCd, "정책 키", v.codeCd, "바뀐 항목", List.of("ATTR1_VAL"), "까닭", String.valueOf(body.get("reason")).strip()));
        return codes.group(v.codeGroupCd);
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, String table, Long id, Map<String, Object> ref) {
        LocalDateTime at = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        actionLog.write(p.adminUserId(), type, MENU, req.getRemoteAddr(), JSON.writeValueAsString(new LinkedHashMap<>(ref)), at, table, id);
    }
}
