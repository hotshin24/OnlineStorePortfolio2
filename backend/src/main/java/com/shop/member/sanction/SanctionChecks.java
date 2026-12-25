package com.shop.member.sanction;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 회원 제재의 매일 검증 (구현 IM-1501). 서버를 거치지 않고 고쳤거나 서버가 잘못 판단한 것을 찾는다. 고치지 않고 알리기만 한다.
 * <ul>
 *   <li>SANCTION_MEMBER_STATUS: 유효한 전체 정지와 회원 상태가 다름. 1분마다 도는 정리 작업이 늦을 수 있어 {@value #LAG_MINUTES}분은 봐준다.
 *       회원 상태를 직접 바꿔 정지를 푼 것도 여기서 잡힌다 (AD-58 고친 A).</li>
 *   <li>SANCTION_SUM_APPROVAL: 걸 때 합계가 30일을 넘었는데 승인자가 없음 (C-316 A)</li>
 *   <li>SANCTION_REPLACED_APPROVAL: 중대한 제재를 바꾸며 끝냈는데, 같은 요청자와 승인자로 그때 시작한 제재가 없음 (AD-58 고친 A)</li>
 *   <li>SANCTION_RELEASE_HIST: 해제 요청이나 승인이 상태 이력에 없음 (C-325 A)</li>
 * </ul>
 */
@Component
public class SanctionChecks {

    static final int LAG_MINUTES = 10;
    public static final List<String> RULES = List.of("SANCTION_MEMBER_STATUS", "SANCTION_SUM_APPROVAL", "SANCTION_REPLACED_APPROVAL", "SANCTION_RELEASE_HIST");

    private final SanctionMapper mapper;
    private final Clock clock;

    public SanctionChecks(SanctionMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    public long count(String rule) { return find(rule).size(); }

    public List<String> sample(String rule, int limit) { return find(rule).stream().limit(limit).toList(); }

    private List<String> find(String rule) {
        if (rule.equals("SANCTION_SUM_APPROVAL")) return missingSumApproval();
        LocalDateTime now = LocalDateTime.now(clock);
        return mapper.check(rule, now, now.minusMinutes(LAG_MINUTES));
    }

    private List<String> missingSumApproval() {
        List<String> out = new ArrayList<>();
        for (long memberId : mapper.findSumCandidates(SanctionRules.SUM_LIMIT_DAYS)) {
            List<SanctionRow> all = mapper.findByMember(memberId);
            for (SanctionRow s : all) if (s.countsTowardSum() && s.approvedByAdminUserId == null && overSumWhenMade(s, all)) out.add("MBR_SANCTION:" + s.sanctionId);
        }
        return out;
    }

    /** 이 제한을 걸던 때로 돌아가 다시 센다. 그 뒤에 걸거나 승인하거나 푼 것은 그때 몰랐으므로 넣지 않는다 */
    static boolean overSumWhenMade(SanctionRow s, List<SanctionRow> all) {
        LocalDateTime made = s.getCreatedAt().isAfter(s.sanctionStartAt) ? s.getCreatedAt() : s.sanctionStartAt;
        List<SanctionRules.Span> others = all.stream()
                .filter(x -> x.sanctionId < s.sanctionId && x.countsTowardSum() && x.restrictionTypeCd.equals(s.restrictionTypeCd))
                .filter(x -> x.approvedAt == null || !x.approvedAt.isAfter(s.getCreatedAt()))
                .map(x -> new SanctionRules.Span(x.sanctionStartAt, x.releasedAt != null && !x.releasedAt.isAfter(made) ? x.releasedAt : x.sanctionEndAt)).toList();
        return SanctionRules.exceedsSum(others, new SanctionRules.Span(s.sanctionStartAt, s.sanctionEndAt));
    }
}
