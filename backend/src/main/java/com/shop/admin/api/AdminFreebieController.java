package com.shop.admin.api;

import org.springframework.transaction.annotation.Transactional;

import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.freebie.FreebieItemService;
import com.shop.freebie.FreebieRows.Item;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

/** 비판매 품목은 기존 운영자재와 같은 INV_STOCK 권한을 따른다. */
@RestController
@RequestMapping("/api/admin/freebie-items")
public class AdminFreebieController {
    private static final String MENU = "INV_STOCK";
    private final FreebieItemService items;
    private final AdminWorkLog log;
    public AdminFreebieController(FreebieItemService items, AdminWorkLog log) { this.items = items; this.log = log; }
    public record Version(@NotNull Long rowVer) {}
    public record Stop(@NotNull Long rowVer, String reasonCd, String reason) {}
    @GetMapping @AdminPermission(menu = MENU, action = "READ")
    public List<Item> list() { return items.list(); }
    @GetMapping("/{id}") @AdminPermission(menu = MENU, action = "READ")
    public Item item(@PathVariable long id) { return items.item(id); }
    @PostMapping @AdminPermission(menu = MENU, action = "WRITE")
    public Item register(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody FreebieItemService.NewItem b) {
        Item r = items.register(b, p.adminUserId()); done(p, req, r.freebieItemId, "사은품 품목 등록"); return r;
    }
    @Transactional
    @PostMapping("/{id}/start") @AdminPermission(menu = MENU, action = "WRITE")
    public Item start(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody Version b) {
        Item r = items.start(id, b.rowVer()); done(p, req, id, "사은품 사용 시작"); return r;
    }
    @Transactional
    @PostMapping("/{id}/stop") @AdminPermission(menu = MENU, action = "WRITE")
    public FreebieItemService.Stopped stop(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody Stop b) {
        var r = items.stop(id, b.rowVer(), b.reasonCd(), b.reason()); done(p, req, id, "사은품 사용 중지"); return r;
    }
    private void done(AdminPrincipal p, HttpServletRequest req, long id, String work) { log.done(p, req, MENU, "SCM_FREEBIE_ITEM", id, work, Map.of()); }
}
