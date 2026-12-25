package com.shop.admin.api;

import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.member.tag.TagAdminMapper.AssignmentRow;
import com.shop.member.tag.TagAdminMapper.TagRow;
import com.shop.member.tag.TagAdminService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 회원 태그 관리 (3차 C-401 A). 응답에 이름과 연락처가 없어 열람 사유를 받지 않는다. 작업 로그는 서비스가 저장과 함께 남긴다 */
@RestController
@RequestMapping("/api/admin/member-tags")
public class AdminMemberTagController {

    public record VersionBody(Long rowVersion) {}

    private final TagAdminService service;

    public AdminMemberTagController(TagAdminService service) {
        this.service = service;
    }

    @GetMapping
    @AdminPermission(menu = "MBR_TAG", action = "READ")
    public List<TagRow> list() { return service.tags(); }

    @GetMapping("/{tagId}")
    @AdminPermission(menu = "MBR_TAG", action = "READ")
    public TagRow detail(@PathVariable long tagId) { return service.tag(tagId); }

    @PostMapping
    @AdminPermission(menu = "MBR_TAG", action = "WRITE")
    @ResponseStatus(HttpStatus.CREATED)
    public TagRow create(@AuthenticationPrincipal AdminPrincipal p, @RequestBody TagAdminService.Input b) { return service.tag(service.create(b, p.adminUserId())); }

    @PutMapping("/{tagId}")
    @AdminPermission(menu = "MBR_TAG", action = "WRITE")
    public TagRow update(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long tagId, @RequestBody TagAdminService.Input b) {
        service.update(tagId, b, p.adminUserId());
        return service.tag(tagId);
    }

    @PostMapping("/{tagId}/stop")
    @AdminPermission(menu = "MBR_TAG", action = "WRITE")
    public TagRow stop(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long tagId, @RequestBody TagAdminService.StopInput b) {
        service.stop(tagId, b, p.adminUserId());
        return service.tag(tagId);
    }

    @PostMapping("/{tagId}/resume")
    @AdminPermission(menu = "MBR_TAG", action = "WRITE")
    public TagRow resume(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long tagId, @RequestBody VersionBody b) {
        service.resume(tagId, b.rowVersion(), p.adminUserId());
        return service.tag(tagId);
    }

    /** 이 회원에게 붙은 태그와 뗀 기록 */
    @GetMapping("/members/{memberNo}")
    @AdminPermission(menu = "MBR_TAG", action = "READ")
    public List<AssignmentRow> assignments(@PathVariable String memberNo) { return service.assignments(memberNo); }

    @PostMapping("/members/{memberNo}")
    @AdminPermission(menu = "MBR_TAG", action = "WRITE")
    @ResponseStatus(HttpStatus.CREATED)
    public List<AssignmentRow> assign(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String memberNo, @RequestBody TagAdminService.AssignInput b) {
        service.assign(memberNo, b, p.adminUserId());
        return service.assignments(memberNo);
    }

    @PostMapping("/members/{memberNo}/{memberTagId}/release")
    @AdminPermission(menu = "MBR_TAG", action = "WRITE")
    public List<AssignmentRow> release(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String memberNo, @PathVariable long memberTagId) {
        service.release(memberNo, memberTagId, p.adminUserId());
        return service.assignments(memberNo);
    }
}
