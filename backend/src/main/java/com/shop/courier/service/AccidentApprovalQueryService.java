package com.shop.courier.service;

import com.shop.courier.domain.AccidentApprovalRow;
import com.shop.courier.domain.AccidentRow;
import com.shop.courier.mapper.AccidentApprovalMapper;
import com.shop.courier.mapper.AccidentMapper;
import com.shop.sourcing.service.SourcingFiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 배송 사고 승인 요청의 조회와 증빙 열기 (배송 DC-281 A) */
@Service
public class AccidentApprovalQueryService {

    /** @param decidable 내가 결정할 수 있는 것만 @param kind shipment 또는 pickup */
    public record Search(String statusCd, String typeCd, String kind, Long requestedBy, Boolean decidable, Integer page, Integer size) {}
    public record Page(int page, int size, long totalCnt, List<Map<String, Object>> items) {}
    public record Evidence(int n, String type, long size) {}
    /** @param actions APPROVE, REJECT, WITHDRAW마다 할 수 없는 까닭. 할 수 있으면 null */
    public record Detail(Map<String, Object> request, List<Evidence> evidence, Map<String, String> actions) {}
    public record EvidenceFile(byte[] body, String path) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final AccidentApprovalMapper mapper;
    private final AccidentMapper accidents;
    private final CompensationService money;
    private final SourcingFiles files;

    public AccidentApprovalQueryService(AccidentApprovalMapper mapper, AccidentMapper accidents, CompensationService money, SourcingFiles files) {
        this.mapper = mapper;
        this.accidents = accidents;
        this.money = money;
        this.files = files;
    }

    /** @param scopes 담당 창고. 전체 담당이면 null @param approver 승인 권한이 있는지 */
    @Transactional(readOnly = true)
    public Page list(Search s, List<Long> scopes, long adminId, boolean approver) {
        int page = s.page() == null ? 1 : Math.max(1, s.page()), size = s.size() == null ? 50 : Math.min(100, Math.max(1, s.size()));
        boolean mine = Boolean.TRUE.equals(s.decidable());
        if (scopes != null && scopes.isEmpty() || mine && !approver) return new Page(page, size, 0, List.of());
        Map<String, Object> f = new HashMap<>();
        f.put("scopes", scopes);
        f.put("status", blank(s.statusCd()));
        f.put("type", blank(s.typeCd()));
        f.put("kind", blank(s.kind()));
        f.put("requestedBy", s.requestedBy());
        f.put("decidableBy", mine ? adminId : null);
        f.put("size", size);
        f.put("offset", (long) (page - 1) * size);
        return new Page(page, size, mapper.count(f), mapper.list(f));
    }

    @Transactional(readOnly = true)
    public long pendingCount(List<Long> scopes) {
        if (scopes != null && scopes.isEmpty()) return 0;
        Map<String, Object> f = new HashMap<>();
        f.put("scopes", scopes);
        f.put("status", "PENDING");
        return mapper.count(f);
    }

    /** 없으면 404 */
    @Transactional(readOnly = true)
    public AccidentApprovalRow row(long id) {
        AccidentApprovalRow r = mapper.find(id);
        if (r == null) throw AccidentApprovalService.notFound();
        return r;
    }

    @Transactional(readOnly = true)
    public Detail detail(long id, long adminId, boolean approver) {
        AccidentApprovalRow r = row(id);
        AccidentRow a = accidents.findByBox(r.kind(), accidents.findWaybillId(r.kind(), r.accidentId())).stream().filter(x -> x.accidentId == r.accidentId()).findFirst().orElseThrow();
        String approve = approver ? AccidentApprovalService.approveBlocked(r, money.claimed(r.kind(), r.accidentId(), a), adminId) : "승인 권한이 없습니다.";
        Map<String, String> actions = new LinkedHashMap<>();
        actions.put("APPROVE", approve);
        actions.put("REJECT", approve);
        actions.put("WITHDRAW", AccidentApprovalService.withdrawBlocked(r, adminId));
        Map<String, Object> f = new HashMap<>();
        f.put("id", id);
        f.put("size", 1);
        f.put("offset", 0);
        List<Evidence> files = new ArrayList<>();
        for (JsonNode n : JSON.readTree(r.evidenceJson)) files.add(new Evidence(n.get("n").asInt(), n.get("type").asString(), n.get("size").asLong()));
        return new Detail(mapper.list(f).get(0), files, actions);
    }

    /** 저장할 때의 해시와 다르면 열지 않는다. 바뀐 파일을 증빙으로 보여 주지 않기 위해서다 */
    @Transactional(readOnly = true)
    public EvidenceFile evidence(long id, int n) {
        for (JsonNode e : JSON.readTree(row(id).evidenceJson)) {
            if (e.get("n").asInt() != n) continue;
            byte[] body = files.read(e.get("path").asString());
            if (!HexFormat.of().formatHex(sha256(body)).equals(e.get("sha256").asString())) throw new IllegalStateException("증빙 파일이 저장한 때와 다릅니다. 승인 요청 " + id + ", 파일 " + n);
            return new EvidenceFile(body, e.get("path").asString());
        }
        throw AccidentApprovalService.notFound();
    }

    private static byte[] sha256(byte[] b) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(b);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String blank(String v) { return v == null || v.isBlank() ? null : v.strip(); }
}
