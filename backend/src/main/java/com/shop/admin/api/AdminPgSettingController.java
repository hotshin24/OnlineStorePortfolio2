package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.payment.service.PgSettingService;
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
 * 관리자 PG 설정 API: 라우팅·카드사 계약·코드 대응 (관리자 AD-54 A, 구현 IM-839 A·IM-878 A~IM-880 A). 8개.
 * <ul>
 *   <li>권한: 조회 (PAY_PG_SETTING, READ), 변경 (PAY_PG_SETTING, WRITE).</li>
 *   <li>수정·삭제 본문에는 화면에서 본 수정 일시 expectUpdatedAt(고친 적 없으면 null)이 필요하다. 그 수단의 마지막 라우팅을 없애는 저장은 409 PG_ROUTING_LAST이고,
 *       confirmLastRoute = true로 다시 보내면 저장한다.</li>
 *   <li>작업 로그: 등록 CREATE, 수정 UPDATE, 삭제 DELETE. 참고 JSON에 유형·바뀐 칸·채운 결제 수 (1-5 A).</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/admin/pg-settings")
public class AdminPgSettingController {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String MENU = "PAY_PG_SETTING";

    private final PgSettingService service;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminPgSettingController(PgSettingService service, ActionLogWriter actionLog, Clock clock) {
        this.service = service;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    /** setting: 저장한 행, filledPaymentCnt·resolvedExceptionCnt: 코드 대응을 더해 채운 결제와 완료한 예외 수 (IM-880 A) */
    public record SavedResponse(Map<String, Object> setting, int filledPaymentCnt, int resolvedExceptionCnt) {}

    /** 유형(type), PG(pgCd), 결제 수단(method), 상태(state: ACTIVE·SCHEDULED·ENDED)로 찾는다. 삭제된 행은 나오지 않는다 */
    @GetMapping
    @AdminPermission(menu = MENU, action = "READ")
    public List<Map<String, Object>> list(@RequestParam(required = false) String type, @RequestParam(required = false) String pgCd,
                                          @RequestParam(required = false) String method, @RequestParam(required = false) String state) {
        return service.list(type, pgCd, method, state);
    }

    /** 고를 값: PG 업체, 코드 칸마다 공통코드 값, 코드 대응 그룹마다 표준 코드 */
    @GetMapping("/options")
    @AdminPermission(menu = MENU, action = "READ")
    public Map<String, Object> options() {
        return service.options();
    }

    @GetMapping("/{id}")
    @AdminPermission(menu = MENU, action = "READ")
    public Map<String, Object> get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping("/routings")
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<SavedResponse> createRouting(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody Map<String, Object> body) {
        return create(p, req, "ROUTING", body);
    }

    @PostMapping("/card-contracts")
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<SavedResponse> createCardContract(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody Map<String, Object> body) {
        return create(p, req, "CARD_CONTRACT", body);
    }

    @PostMapping("/code-mappings")
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<SavedResponse> createCodeMapping(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody Map<String, Object> body) {
        return create(p, req, "CODE_MAPPING", body);
    }

    private ResponseEntity<SavedResponse> create(AdminPrincipal p, HttpServletRequest req, String type, Map<String, Object> body) {
        PgSettingService.Saved s = service.create(p.adminUserId(), type, body);
        Map<String, Object> row = service.get(s.id());
        log(p, req, "CREATE", s, row);
        return ResponseEntity.status(HttpStatus.CREATED).body(new SavedResponse(row, s.filledPaymentCnt(), s.resolvedExceptionCnt()));
    }

    @PutMapping("/{id}")
    @AdminPermission(menu = MENU, action = "WRITE")
    public SavedResponse update(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Map<String, Object> body) {
        PgSettingService.Saved s = service.update(p.adminUserId(), id, body);
        Map<String, Object> row = service.get(id);
        if (!s.changed().isEmpty()) log(p, req, "UPDATE", s, row);
        return new SavedResponse(row, s.filledPaymentCnt(), s.resolvedExceptionCnt());
    }

    @PostMapping("/{id}/delete")
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Map<String, Object> body) {
        Map<String, Object> row = service.get(id);
        service.delete(p.adminUserId(), id, body);
        log(p, req, "DELETE", new PgSettingService.Saved(id, List.of(), 0, 0), row);
        return ResponseEntity.noContent().build();
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, PgSettingService.Saved s, Map<String, Object> row) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", "PG 설정 " + switch (type) { case "CREATE" -> "등록"; case "UPDATE" -> "수정"; default -> "삭제"; });
        for (String k : List.of("pgSettingTypeCd", "pgCd", "paymentMethodCd", "easyPayProviderCd", "pgMidVal", "prioritySn", "useYn", "cardCompanyCd",
                "settlementMethodCd", "pgCodeGroupCd", "pgCodeRawVal", "standardCodeVal"))
            if (row.get(k) != null) ref.put(k, row.get(k).toString());
        if ("UPDATE".equals(type)) ref.put("바뀐 항목", s.changed());
        if (s.filledPaymentCnt() > 0) ref.put("카드사 코드를 채운 결제 수", s.filledPaymentCnt());
        if (s.resolvedExceptionCnt() > 0) ref.put("완료한 예외 수", s.resolvedExceptionCnt());
        actionLog.write(p.adminUserId(), type, MENU, req.getRemoteAddr(), JSON.writeValueAsString(ref),
                LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS), "PAY_PG_SETTING", s.id());
    }
}
