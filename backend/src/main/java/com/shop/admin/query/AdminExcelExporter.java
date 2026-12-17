package com.shop.admin.query;

import com.shop.admin.service.ActionLogWriter;
import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeMapper;
import com.shop.common.code.CodeRows;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.stat.service.StatExcel;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;

/**
 * 결제·환불 요청·출고 목록 엑셀의 공통 부분 (구현 IM-650 A~IM-653 A).
 * <ul>
 *   <li>사유는 필수 1~200자이고 관리자 작업 로그 DATA_EXPORT의 사유에 남긴다 (IM-653 A).</li>
 *   <li>재고 엑셀과 같이 10,000행까지. 넘으면 400이고 로그도 남기지 않는다.</li>
 *   <li>코드 칸은 공통코드 이름으로 바꿔 적는다. 이름이 없으면 코드 값 그대로.</li>
 *   <li>이름(가린 이름도)과 회원 번호는 칸으로 두지 않는다 (IM-652 A). 개인정보 없는 자료라 접속 기록은 남기지 않는다.</li>
 * </ul>
 */
@Component
public class AdminExcelExporter {

    public static final int MAX_ROWS = 10_000;
    static final int REASON_MAX = 200;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** table이 있으면 그 테이블의 같은 이름 컬럼이 쓰는 공통코드 이름으로 바꾼다 */
    public record Col(String key, String title, String table) {
        public Col(String key, String title) { this(key, title, null); }
    }

    /** 내려받을 목록 하나: screen은 작업 로그의 화면 코드, name은 파일 이름 앞부분 */
    public record Sheet(String screen, String name, List<Col> cols) {}

    public record File(String fileName, byte[] body) {}

    private final ActionLogWriter actionLog;
    private final CodeMapper codeMapper;
    private final CodeCache codes;
    private final Clock clock;

    public AdminExcelExporter(ActionLogWriter actionLog, CodeMapper codeMapper, CodeCache codes, Clock clock) {
        this.actionLog = actionLog;
        this.codeMapper = codeMapper;
        this.codes = codes;
        this.clock = clock;
    }

    /** 사유를 먼저 본다 (조회 전에 부름) */
    public static String requireReason(String reason) {
        String r = reason == null ? "" : reason.strip();
        if (r.isEmpty() || r.length() > REASON_MAX)
            throw new BusinessException(ErrorCode.ADMIN_QUERY_INVALID, "내려받는 사유를 1~" + REASON_MAX + "자로 적어 주세요.");
        return r;
    }

    /** rows: 최대 행 수를 받아 목록을 읽는다. condition: 화면 목록과 같은 조건 문장 */
    public File export(Sheet sheet, String reason, String condition, long total, IntFunction<List<Map<String, Object>>> rows, long adminUserId, String ip) {
        String why = requireReason(reason);
        if (total > MAX_ROWS)
            throw new BusinessException(ErrorCode.ADMIN_EXPORT_TOO_LARGE, "엑셀은 " + MAX_ROWS + "행까지입니다. 지금 조건은 " + total + "행입니다.");
        List<Map<String, Object>> list = total == 0 ? List.of() : rows.apply(MAX_ROWS);
        byte[] body = StatExcel.write(sheet.name(), sheet.cols().stream().map(c -> new StatExcel.Col(c.key(), c.title())).toList(), named(sheet.cols(), list));
        LocalDateTime now = LocalDateTime.now(clock);
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("list", sheet.name());
        ref.put("condition", condition);
        ref.put("rows", list.size());
        actionLog.writeWithReason(adminUserId, "DATA_EXPORT", sheet.screen(), ip, JSON.writeValueAsString(ref), why, now);
        return new File(sheet.name() + "_" + now.format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmm")) + ".xlsx", body);
    }

    private List<Map<String, Object>> named(List<Col> cols, List<Map<String, Object>> rows) {
        Map<String, String> groups = new LinkedHashMap<>();
        for (CodeRows.Column c : codeMapper.findColumns()) groups.put(c.tableNm + "." + c.columnNm, c.codeGroupCd);
        List<Map<String, Object>> out = new ArrayList<>(rows.size());
        for (Map<String, Object> r : rows) {
            Map<String, Object> m = new LinkedHashMap<>(r);
            for (Col c : cols) {
                if (c.table() == null || !(r.get(c.key()) instanceof String code)) continue;
                String group = groups.get(c.table() + "." + c.key());
                CodeRows.Value v = group == null ? null : codes.find(group, code);
                if (v != null) m.put(c.key(), v.codeNm);
            }
            out.add(m);
        }
        return out;
    }
}
