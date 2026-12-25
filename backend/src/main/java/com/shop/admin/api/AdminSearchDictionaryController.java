package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.display.domain.BannedWords.Hit;
import com.shop.display.service.BannedWordChecker;
import com.shop.display.service.ExhibitionService.Page;
import com.shop.display.service.SearchDictionaryService;
import com.shop.display.service.SearchDictionaryService.Impact;
import com.shop.display.service.SearchDictionaryService.Input;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 검색 사전과 금칙어 (IM-1421 A). 넣기와 고치기는 쓰기 권한, 금칙어의 승인과 반려는 승인 권한이면서 넣은 사람이 아닌 관리자 */
@RestController
@RequestMapping("/api/admin/search-dictionary")
public class AdminSearchDictionaryController {

    public record ReasonBody(String reason, Integer rowVersion) {}
    public record VersionBody(Integer rowVersion) {}
    public record RestoreBody(Long targetId, String reason, Integer rowVersion) {}
    public record TryBody(BannedWordChecker.Use use, String text) {}

    private final SearchDictionaryService service;
    private final BannedWordChecker checker;
    private final AdminAuthorization auth;

    public AdminSearchDictionaryController(SearchDictionaryService service, BannedWordChecker checker, AdminAuthorization auth) {
        this.service = service;
        this.checker = checker;
        this.auth = auth;
    }

    @GetMapping
    @AdminPermission(menu = "PRM_SEARCH_DICTIONARY", action = "READ")
    public Page list(@RequestParam(required = false) String type, @RequestParam(required = false) String use, @RequestParam(required = false) String status,
                     @RequestParam(required = false) String keyword, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return service.search(blank(type), blank(use), blank(status), blank(keyword), page, size);
    }

    @GetMapping("/{id}")
    @AdminPermission(menu = "PRM_SEARCH_DICTIONARY", action = "READ")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        return service.detail(id, p.adminUserId(), new java.util.HashSet<>(auth.permissions(p.adminUserId())));
    }

    /** 저장하지 않고 최근 글 가운데 몇 개가 걸리는지 본다 */
    @PostMapping("/preview")
    @AdminPermission(menu = "PRM_SEARCH_DICTIONARY", action = "WRITE")
    public Impact preview(@RequestBody Input b) {
        return service.preview(b);
    }

    /** 글로 시험하기: 지금 쓰는 금칙어에 걸리는 말 */
    @PostMapping("/try")
    @AdminPermission(menu = "PRM_SEARCH_DICTIONARY", action = "READ")
    public List<Hit> tryText(@RequestBody TryBody b) {
        if (b.use() == null) throw new com.shop.common.web.BusinessException(com.shop.common.web.ErrorCode.DISPLAY_INPUT_INVALID, "쓰는 곳을 골라 주세요.");
        return checker.find(b.use(), b.text() == null ? null : b.text().substring(0, Math.min(b.text().length(), 2000)));
    }

    @PostMapping
    @AdminPermission(menu = "PRM_SEARCH_DICTIONARY", action = "WRITE")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@AuthenticationPrincipal AdminPrincipal p, @RequestBody Input b) {
        return detail(p, service.create(b, p.adminUserId()));
    }

    @PostMapping("/{id}/approve")
    @AdminPermission(menu = "PRM_SEARCH_DICTIONARY", action = "APPROVE")
    public Map<String, Object> approve(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody VersionBody b) {
        service.approve(id, b.rowVersion(), p.adminUserId());
        return detail(p, id);
    }

    @PostMapping("/{id}/reject")
    @AdminPermission(menu = "PRM_SEARCH_DICTIONARY", action = "APPROVE")
    public Map<String, Object> reject(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ReasonBody b) {
        service.reject(id, b.rowVersion(), b.reason(), p.adminUserId());
        return detail(p, id);
    }

    @PostMapping("/{id}/end")
    @AdminPermission(menu = "PRM_SEARCH_DICTIONARY", action = "WRITE")
    public Map<String, Object> end(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ReasonBody b) {
        service.end(id, b.rowVersion(), b.reason(), p.adminUserId());
        return detail(p, id);
    }

    @PostMapping("/{id}/restore")
    @AdminPermission(menu = "PRM_SEARCH_DICTIONARY", action = "WRITE")
    public Map<String, Object> restore(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody RestoreBody b) {
        if (b.targetId() == null) throw new com.shop.common.web.BusinessException(com.shop.common.web.ErrorCode.DISPLAY_INPUT_INVALID, "되돌릴 판을 골라 주세요.");
        service.restore(id, b.rowVersion(), b.targetId(), b.reason(), p.adminUserId());
        return detail(p, b.targetId());
    }

    private static String blank(String v) {
        return v == null || v.isBlank() ? null : v.strip();
    }
}
