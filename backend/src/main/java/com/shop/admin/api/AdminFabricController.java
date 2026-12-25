package com.shop.admin.api;

import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.product.api.PdfDownload;
import com.shop.product.service.FabricService;
import com.shop.product.service.FabricService.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/** 원단 마스터 (PC-401 A). 고치는 것은 모두 고친 뒤의 상세를 돌려준다. 혼용률 확인은 적은 사람이 아닌 승인 권한자 */
@RestController
@RequestMapping("/api/admin/fabrics")
public class AdminFabricController {

    public record Version(Integer rowVersion) {}

    private final FabricService service;

    public AdminFabricController(FabricService service) {
        this.service = service;
    }

    @GetMapping
    @AdminPermission(menu = "PRD_MASTER", action = "READ")
    public Page list(@RequestParam(required = false) String keyword, @RequestParam(required = false) Boolean used, @RequestParam(defaultValue = "false") boolean unverified, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return service.search(keyword, used, unverified, page, size);
    }

    @GetMapping("/options")
    @AdminPermission(menu = "PRD_MASTER", action = "READ")
    public Map<String, Object> options() {
        return service.options();
    }

    /** 원단이 바뀐 뒤 아직 다시 확인하지 않은 상품 */
    @GetMapping("/outdated-styles")
    @AdminPermission(menu = "PRD_MASTER", action = "READ")
    public Page outdated(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return service.outdated(page, size);
    }

    @GetMapping("/{id}")
    @AdminPermission(menu = "PRD_MASTER", action = "READ")
    public Map<String, Object> detail(@PathVariable long id) {
        return service.detail(id);
    }

    @GetMapping("/{id}/evidence")
    @AdminPermission(menu = "PRD_MASTER", action = "READ")
    public ResponseEntity<byte[]> evidence(@PathVariable long id) {
        return PdfDownload.of(service.evidence(id), "fabric-" + id + ".pdf");
    }

    @PostMapping
    @AdminPermission(menu = "PRD_MASTER", action = "WRITE")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@AuthenticationPrincipal AdminPrincipal p, @RequestBody FabricInput b) {
        return service.detail(service.create(b, p.adminUserId()));
    }

    @PutMapping("/{id}")
    @AdminPermission(menu = "PRD_MASTER", action = "WRITE")
    public Map<String, Object> update(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody FabricInput b) {
        service.update(id, b, p.adminUserId());
        return service.detail(id);
    }

    /** 버전이 오르고 확인이 비며, 이 원단을 시험한 기능성 표시가 내려간다 */
    @PostMapping("/{id}/composition")
    @AdminPermission(menu = "PRD_MASTER", action = "WRITE")
    public Map<String, Object> composition(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody CompositionInput b) {
        service.changeComposition(id, b, p.adminUserId());
        return service.detail(id);
    }

    @PostMapping("/{id}/evidence")
    @AdminPermission(menu = "PRD_MASTER", action = "WRITE")
    public Map<String, Object> attach(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestParam Integer rowVersion, @RequestPart MultipartFile file) {
        service.attachEvidence(id, rowVersion, service.upload(id, file), p.adminUserId());
        return service.detail(id);
    }

    @PostMapping("/{id}/verify")
    @AdminPermission(menu = "PRD_MASTER", action = "APPROVE")
    public Map<String, Object> verify(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody Version b) {
        service.verify(id, b.rowVersion(), p.adminUserId());
        return service.detail(id);
    }

    @PostMapping("/{id}/stop")
    @AdminPermission(menu = "PRD_MASTER", action = "WRITE")
    public Map<String, Object> stop(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody StopInput b) {
        service.stop(id, b, p.adminUserId());
        return service.detail(id);
    }

    @PostMapping("/{id}/resume")
    @AdminPermission(menu = "PRD_MASTER", action = "WRITE")
    public Map<String, Object> resume(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody Version b) {
        service.resume(id, b.rowVersion(), p.adminUserId());
        return service.detail(id);
    }
}
