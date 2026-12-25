package com.shop.admin.web;

import com.shop.admin.service.ActionLogWriter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 끝난 관리자 작업 1번에 작업 로그 1행 (SY-7 A, STB-85). 컨트롤러가 서비스 호출이 끝난 뒤 부른다.
 * 거절된 요청(4xx)과 같은 요청 키의 재전송은 남기지 않는다. 자유 입력 메모는 개인정보가 섞일 수 있어 넣지 않는다.
 */
@Component
public class AdminWorkLog {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final ActionLogWriter writer;
    private final Clock clock;

    public AdminWorkLog(ActionLogWriter writer, Clock clock) {
        this.writer = writer;
        this.clock = clock;
    }

    /** @param work 한 일의 이름, @param more 번호·수량·코드처럼 개인정보가 없는 값 */
    public void done(AdminPrincipal p, HttpServletRequest req, String menu, String table, long id, String work, Map<String, Object> more) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", work);
        ref.putAll(more);
        writer.write(p.adminUserId(), "STATUS_CHANGE", menu, req.getRemoteAddr(), JSON.writeValueAsString(ref), LocalDateTime.now(clock), table, id);
    }
}
