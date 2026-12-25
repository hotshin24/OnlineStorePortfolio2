package com.shop.member.api;

import com.shop.ai.run.AiRunService;
import com.shop.ai.outfit.OutfitDesk;
import com.shop.ai.search.ProductSearchDesk;
import com.shop.ai.tool.AiSubject;
import com.shop.common.security.JwtService;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 고객 AI 도우미 (AI-77 B). 로그인한 회원만 쓴다 (AI-84 A) */
@RestController
@RequestMapping("/api/members/ai")
public class MemberAiController {

    private final AiRunService runs;

    private final ProductSearchDesk desk;

    private final OutfitDesk outfits;

    public MemberAiController(AiRunService runs, ProductSearchDesk desk, OutfitDesk outfits) {
        this.runs = runs;
        this.desk = desk;
        this.outfits = outfits;
    }

    /** 상품 찾기의 더 보기, 정렬, 조건 바꾸기. 모델을 부르지 않고 저장하지 않는다 (AI-108 B) */
    @PostMapping("/product-search")
    public ProductSearchDesk.Response search(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel, @RequestBody ProductSearchDesk.Request body) {
        return desk.search(subject(jwt), channel, body);
    }

    /** 코디의 한 부위 바꾸기, 사이즈 고르기, 합계. 모델을 부르지 않고 저장하지 않는다 */
    @PostMapping("/outfit")
    public OutfitDesk.Response outfit(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel, @RequestBody OutfitDesk.Request body) {
        return outfits.change(subject(jwt), channel, body);
    }

    /** 지금 쓸 수 있는 도우미 */
    @GetMapping("/agents")
    public List<AiRunService.Agent> agents(@AuthenticationPrincipal Jwt jwt) { return runs.agents(subject(jwt)); }

    /** 질문 접수: 새로 받으면 202, 같은 요청 키면 200 */
    @PostMapping("/runs")
    public ResponseEntity<Map<String, Object>> start(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel,
                                                     @RequestHeader(value = "Idempotency-Key", required = false) String key, @RequestBody AiRunService.Start body) {
        return respond(runs.accept(subject(jwt), channel, key, body));
    }

    /**
     * 정해 둔 물음으로 이 상품의 핏을 묻는다. 본문을 받지 않는다: 고객이 쓴 글이 들어올 자리가 없다 (치수-한계 B)
     */
    @PostMapping("/products/{styleNo}/fit-notes/{topic}")
    public ResponseEntity<Map<String, Object>> fitNote(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel, @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                       @PathVariable String styleNo, @PathVariable String topic, jakarta.servlet.http.HttpServletRequest http) {
        if (http.getContentLengthLong() > 0 || http.getHeader("Transfer-Encoding") != null || http.getQueryString() != null) throw new BusinessException(ErrorCode.INVALID_REQUEST, "Please choose one of the questions.");
        // 요청 키는 그대로 저장되므로 화면이 만드는 UUID만 받는다
        if (key == null || !key.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")) throw new BusinessException(ErrorCode.INVALID_REQUEST, "Please try again.");
        return respond(runs.ask(subject(jwt), channel, key, "SIZE_HELPER", styleNo, topic));
    }

    /** 상태와 답 (본인 것만) */
    @GetMapping("/runs/{runNo}")
    public Map<String, Object> get(@AuthenticationPrincipal Jwt jwt, @PathVariable String runNo) { return runs.get(subject(jwt), runNo); }

    /** 취소 요청: 202, 이미 끝났으면 200 */
    @PostMapping("/runs/{runNo}/cancel")
    public ResponseEntity<Map<String, Object>> cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable String runNo) { return respond(runs.cancel(subject(jwt), runNo)); }

    private static ResponseEntity<Map<String, Object>> respond(AiRunService.Accepted a) { return ResponseEntity.status(a.created() ? HttpStatus.ACCEPTED : HttpStatus.OK).body(a.run()); }

    /** 기기 번호가 없는 옛 토큰으로는 로그아웃을 확인할 수 없어 다시 로그인하게 한다 */
    private static AiSubject.Member subject(Jwt jwt) {
        if (!(jwt.getClaim(JwtService.DEVICE) instanceof Number n)) throw new BusinessException(ErrorCode.AI_NOT_ALLOWED, "Please sign in again.");
        return new AiSubject.Member(Long.parseLong(jwt.getSubject()), n.longValue());
    }
}
