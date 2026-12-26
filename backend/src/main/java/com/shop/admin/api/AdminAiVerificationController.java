package com.shop.admin.api;

import com.shop.admin.web.AdminPermission;
import com.shop.ai.verify.AiVerificationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/** AI 서비스의 검증 상태 (센터-2 A). 읽기만 한다. 기록은 코드와 함께 두는 표에서 고친다 */
@RestController
public class AdminAiVerificationController {

    public record Verifications(LocalDateTime readAt, List<AiVerificationService.Item> items) {}

    private final AiVerificationService verifications;
    private final Clock clock;

    public AdminAiVerificationController(AiVerificationService verifications, Clock clock) {
        this.verifications = verifications;
        this.clock = clock;
    }

    @GetMapping("/api/admin/ai/verifications")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Verifications all() { return new Verifications(LocalDateTime.now(clock), verifications.all()); }
}
