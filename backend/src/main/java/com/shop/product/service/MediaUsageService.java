package com.shop.product.service;

import com.shop.admin.web.AdminWorkLog;
import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.domain.MediaUsage;
import com.shop.product.mapper.MediaUsageMapper;
import com.shop.product.mapper.MediaUsageMapper.Filter;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 사진을 쇼핑몰 밖(광고, SNS, 보도)에 쓴 기록 (PC-405 A, IM-1420 A). 사람이 적는 기록이고 실제 SNS와 광고 계정에는 연결하지 않는다.
 * 매체마다 한 줄에 이용 범위와 계약 기간을 적고, 계약이 끝난 사진은 새로 올리지 못한다.
 * 상품평 사진은 고객이 마케팅 동의를 켠 동안만 쓴다. 동의를 거두면 예정은 취소되고 게시 중인 것은 내림 요청이 된다.
 * 잠금은 사진(상품 사진 행, 또는 상품평 행) → 게시 기록(번호 순). 동의를 거두는 처리가 상품평 행을 먼저 잡으므로 순서가 같다.
 */
@Service
public class MediaUsageService {

    public static final String TABLE = "PRD_STYLE_MEDIA_USAGE", MENU = "PRD_STYLE";
    static final String PLANNED = "PLANNED", POSTED = "POSTED", REQUESTED = "TAKEDOWN_REQUESTED", ENDED = "ENDED", CANCELED = "CANCELED";
    static final String WITHDRAWN = "RIGHTS_WITHDRAWN", PERIOD_END = "ALLOWED_PERIOD_END", SCHEDULE_END = "SCHEDULE_END";
    private static final Set<String> PURPOSES = Set.of("PAID_AD", "OWNED_SNS", "CRM_MESSAGE", "EXTERNAL_MEDIA"), CHANNELS = Set.of("INSTAGRAM", "YOUTUBE", "KAKAO", "NAVER", "META_ADS", "GOOGLE_ADS", "OTHER"),
            PLACEMENTS = Set.of("FEED", "STORY", "REELS", "BANNER", "SEARCH", "MESSAGE"), STATUSES = Set.of(PLANNED, POSTED, REQUESTED, ENDED, CANCELED), DUES = Set.of("EXPIRING", "EXPIRED_OPEN", "PLAN_PASSED"),
            REASONS = Set.of(SCHEDULE_END, "WRONG_CONTENT", WITHDRAWN, "FILE_DEFECT", PERIOD_END);

    /** 등록과 고치기. 고칠 때는 rowVersion이 필요하고 사진은 바꾸지 못한다. 올린 뒤에는 이용 범위, 계약 끝, 내리기로 한 때, 문구, 연결 주소, 캠페인만 고친다 */
    public record Input(Long styleMediaId, Long reviewMediaId, String purpose, String channel, String placement, Long campaignId, String rightsScope, LocalDateTime rightsStartAt, LocalDateTime rightsEndAt,
                        LocalDateTime plannedStartAt, LocalDateTime plannedEndAt, String landingUrl, String caption, Integer rowVersion) {}
    public record PostInput(LocalDateTime postedAt, String postId, String postUrl, Integer rowVersion) {}
    public record TakenDownInput(LocalDateTime takenDownAt, String reason, String evidence, Integer rowVersion) {}
    public record Search(Long styleId, String styleNo, String status, String channel, String source, String due, LocalDate rightsFrom, LocalDate rightsTo, Integer page, Integer size) {}
    /** counts는 고른 조건과 상관없는 할 일 수: 곧 끝나는 것, 끝났는데 안 내린 것, 내리기로 한 때가 지난 것 */
    public record Page(List<Map<String, Object>> items, int totalCnt, int page, int size, Map<String, Integer> counts, int noticeDays) {}

    private final MediaUsageMapper mapper;
    private final PolicyValues policy;
    private final AdminWorkLog workLog;
    private final Clock clock;

    public MediaUsageService(MediaUsageMapper mapper, PolicyValues policy, AdminWorkLog workLog, Clock clock) {
        this.mapper = mapper;
        this.policy = policy;
        this.workLog = workLog;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 조회

    /** @param scopes 담당 브랜드. -1이 들어 있으면 모두 */
    @Transactional(readOnly = true)
    public Page search(Search q, List<Long> scopes) {
        int p = q.page() == null ? 0 : Math.max(0, q.page()), s = q.size() == null ? 50 : Math.clamp(q.size(), 1, 100);
        if (q.status() != null && !STATUSES.contains(q.status()) || q.channel() != null && !CHANNELS.contains(q.channel()) || q.due() != null && !DUES.contains(q.due())
                || q.source() != null && !Set.of("STYLE", "REVIEW").contains(q.source())) throw invalid("찾는 조건을 다시 골라 주세요.");
        LocalDateTime now = now();
        int days = noticeDays();
        List<Long> brands = scopes.contains(-1L) ? null : scopes;
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String due : List.of("EXPIRING", "EXPIRED_OPEN", "PLAN_PASSED")) counts.put(due, brands != null && brands.isEmpty() ? 0 : mapper.count(new Filter(brands, null, null, null, null, null, due, null, null, now, now.plusDays(days))));
        if (brands != null && brands.isEmpty()) return new Page(List.of(), 0, p, s, counts, days);
        Filter f = new Filter(brands, q.styleId(), q.styleNo(), q.status(), q.channel(), q.source(), q.due(), q.rightsFrom() == null ? null : q.rightsFrom().atStartOfDay(), q.rightsTo() == null ? null : q.rightsTo().plusDays(1).atStartOfDay(), now, now.plusDays(days));
        return new Page(mapper.search(f, p * s, s).stream().map(u -> view(u, now)).toList(), mapper.count(f), p, s, counts, days);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(long id) {
        return view(require(mapper.find(id)), now());
    }

    /** 담당 브랜드를 볼 때. 사진이 지워져 상품을 모르면 null */
    @Transactional(readOnly = true)
    public Long brandOf(long id) {
        return require(mapper.find(id)).brandId;
    }

    /** 등록하기 전에 담당 브랜드를 볼 때. 사진의 상품. 없는 사진이면 null */
    @Transactional
    public Long styleOf(Long styleMediaId, Long reviewMediaId) {
        Map<String, Object> m = lockPhoto(styleMediaId, reviewMediaId);
        return m == null ? null : ((Number) m.get("STYLE_ID")).longValue();
    }

    public int noticeDays() {
        return policy.number(PolicyKey.DISPLAY_USAGE_EXPIRY_NOTICE_DAYS);
    }

    // ---------------------------------------------------------------- 바꾸기

    @Transactional
    public long create(Input in, long adminUserId) {
        if ((in.styleMediaId() == null) == (in.reviewMediaId() == null)) throw invalid("사진을 하나 골라 주세요.");
        MediaUsage u = new MediaUsage();
        u.styleMediaId = in.styleMediaId();
        u.reviewMediaId = in.reviewMediaId();
        u.mediaValidToAt = requireUsable(u);
        u.usageStatusCd = PLANNED;
        u.registeredByAdminUserId = adminUserId;
        fill(u, in);
        requireInRights(u, u.plannedStartAt, "올리기로 한 때");
        if (!u.plannedStartAt.isAfter(now()) && u.usableUntil() != null && !u.usableUntil().isAfter(now())) throw notAllowed("이미 끝난 계약입니다.");
        mapper.insert(u);
        log(adminUserId, u, "사진 게시 기록 등록", null);
        return u.styleMediaUsageId;
    }

    @Transactional
    public void update(long id, Input in, long adminUserId) {
        MediaUsage u = lock(id, in.rowVersion());
        if (!Set.of(PLANNED, POSTED).contains(u.usageStatusCd)) throw state("예정이거나 게시 중인 기록만 고칩니다.");
        LocalDateTime until = u.rightsEndAt;
        if (PLANNED.equals(u.usageStatusCd)) {
            fill(u, in);
            requireInRights(u, u.plannedStartAt, "올리기로 한 때");
        } else {
            Input kept = new Input(null, null, u.usagePurposeCd, u.usageChannelCd, u.placementCd, in.campaignId(), in.rightsScope(), u.rightsStartAt, in.rightsEndAt(), u.plannedStartAt, in.plannedEndAt(), in.landingUrl(), in.caption(), null);
            fill(u, kept);
        }
        if (!Objects.equals(until, u.rightsEndAt)) u.rightsExpiryNotifiedAt = null;   // 계약을 늘렸으면 끝나기 전에 다시 알린다
        save(u);
        log(adminUserId, u, "사진 게시 기록 고치기", null);
    }

    /** 실제로 올린 것을 적는다. 계약이 끝났거나 동의를 거둔 사진은 여기서 막힌다 */
    @Transactional
    public void post(long id, PostInput in, long adminUserId) {
        MediaUsage seen = require(mapper.find(id));
        LocalDateTime validTo = requireUsable(seen);   // 사진을 먼저 잠가, 동의를 거두는 처리가 끝난 뒤의 값을 본다
        MediaUsage u = lock(id, in.rowVersion());
        u.mediaValidToAt = validTo;
        if (!PLANNED.equals(u.usageStatusCd)) throw state("예정인 기록만 게시 중으로 바꿉니다.");
        LocalDateTime now = now(), at = in.postedAt() == null ? now : in.postedAt().truncatedTo(ChronoUnit.MICROS);
        if (at.isAfter(now)) throw invalid("올린 때는 지금보다 뒤일 수 없습니다.");
        requireInRights(u, at, "올린 때");
        if (u.usableUntil() != null && !u.usableUntil().isAfter(now)) throw notAllowed("계약이 끝난 사진이라 올릴 수 없습니다.");
        u.usageStatusCd = POSTED;
        u.postedAt = at;
        u.externalPostIdentifierVal = optional(in.postId(), 100, "게시물 번호");
        u.externalPostUrl = url(in.postUrl(), "게시물 주소");
        save(u);
        log(adminUserId, u, "사진 게시 기록: 올림", null);
    }

    @Transactional
    public void cancel(long id, Integer rowVersion, String reason, long adminUserId) {
        String why = text(reason, 167, "까닭");
        MediaUsage u = lock(id, rowVersion);
        if (!PLANNED.equals(u.usageStatusCd)) throw state("예정인 기록만 취소합니다. 올린 것은 내린 것을 확인해 주세요.");
        u.usageStatusCd = CANCELED;
        save(u);
        log(adminUserId, u, "사진 게시 기록 취소", why);
    }

    @Transactional
    public void requestTakedown(long id, Integer rowVersion, String reasonCd, long adminUserId) {
        if (reasonCd == null || !REASONS.contains(reasonCd)) throw invalid("내리는 까닭을 골라 주세요.");
        MediaUsage u = lock(id, rowVersion);
        if (!POSTED.equals(u.usageStatusCd)) throw state("게시 중인 것만 내림을 요청합니다.");
        takedown(u, reasonCd, now());
        save(u);
        log(adminUserId, u, "사진 게시 기록: 내림 요청", null);
    }

    /** 내린 때, 확인한 사람, 근거가 모두 있어야 끝난다 */
    @Transactional
    public void confirmTakenDown(long id, TakenDownInput in, long adminUserId) {
        String evidence = text(in.evidence(), 167, "무엇을 보고 확인했는지");
        MediaUsage u = lock(id, in.rowVersion());
        if (!Set.of(POSTED, REQUESTED).contains(u.usageStatusCd)) throw state("게시 중이거나 내림을 요청한 것만 확인합니다.");
        LocalDateTime at = in.takenDownAt() == null ? null : in.takenDownAt().truncatedTo(ChronoUnit.MICROS);
        if (at == null || at.isAfter(now()) || at.isBefore(u.postedAt)) throw invalid("실제로 내린 때를 올린 때와 지금 사이로 적어 주세요.");
        String reason = in.reason() == null ? u.takedownReasonCd : in.reason();
        if (reason == null || !REASONS.contains(reason)) throw invalid("내린 까닭을 골라 주세요.");
        if (WITHDRAWN.equals(u.takedownReasonCd)) reason = WITHDRAWN;   // 고객이 동의를 거둔 기록은 다른 까닭으로 덮지 않는다
        u.takedownReasonCd = reason;
        u.usageStatusCd = ENDED;
        u.takenDownAt = at;
        u.takenDownConfirmedByAdminUserId = adminUserId;
        u.takenDownEvidenceCn = evidence;
        save(u);
        log(adminUserId, u, "사진 게시 기록: 내린 것 확인", null);
    }

    /**
     * 고객이 상품평 사진의 마케팅 동의를 거두거나 사진을 지웠다. 부르는 쪽이 상품평 행을 잡은 트랜잭션 안에서만 부른다.
     * 예정은 취소하고, 게시 중인 것은 계약 끝을 그 시각으로 당기고 내림 요청으로 바꾼다.
     *
     * @return 사람이 내려야 하는 게시물의 수
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int withdrawReviewPhotos(Collection<Long> reviewMediaIds, LocalDateTime at) {
        if (reviewMediaIds == null || reviewMediaIds.isEmpty()) return 0;
        int open = 0;
        for (MediaUsage u : mapper.lockOpenOfReviewPhotos(List.copyOf(new TreeSet<>(reviewMediaIds)))) {
            if (PLANNED.equals(u.usageStatusCd)) u.usageStatusCd = CANCELED;
            else {
                open++;
                LocalDateTime end = at.isAfter(u.rightsStartAt) ? at : u.rightsStartAt.plus(1, ChronoUnit.MICROS);   // 끝은 시작보다 뒤여야 한다
                if (u.rightsEndAt == null || u.rightsEndAt.isAfter(end)) u.rightsEndAt = end;
                takedown(u, WITHDRAWN, at);
            }
            save(u);
        }
        return open;
    }

    // ---------------------------------------------------------------- 배치가 부르는 것 (MediaUsageJobs)

    /** 계약이 끝났거나 내리기로 한 때가 지난 게시 중을 내림 요청으로. 그사이 달라졌으면 null */
    @Transactional
    public MediaUsage expire(long id, LocalDateTime now) {
        MediaUsage u = mapper.lock(id);
        if (u == null || !POSTED.equals(u.usageStatusCd)) return null;
        boolean rights = u.usableUntil() != null && !u.usableUntil().isAfter(now), plan = u.plannedEndAt != null && !u.plannedEndAt.isAfter(now);
        if (!rights && !plan) return null;
        takedown(u, rights ? PERIOD_END : SCHEDULE_END, now);
        save(u);
        return u;
    }

    /** 끝나기 전 알림을 보냈다고 적는다. 알림 요청과 같은 트랜잭션에서 부른다 */
    @Transactional
    public MediaUsage markNotified(long id, LocalDateTime now, LocalDateTime soon) {
        MediaUsage u = mapper.lock(id);
        if (u == null || u.rightsExpiryNotifiedAt != null || !Set.of(PLANNED, POSTED).contains(u.usageStatusCd) || u.usableUntil() == null || !u.usableUntil().isAfter(now) || u.usableUntil().isAfter(soon)) return null;
        u.rightsExpiryNotifiedAt = now;
        save(u);
        return u;
    }

    // ---------------------------------------------------------------- 도우미

    private static void takedown(MediaUsage u, String reason, LocalDateTime at) {
        u.usageStatusCd = REQUESTED;
        u.takedownReasonCd = reason;
        if (u.takedownRequestedAt == null) u.takedownRequestedAt = at;
    }

    private Map<String, Object> lockPhoto(Long styleMediaId, Long reviewMediaId) {
        if (styleMediaId != null) return mapper.lockStyleMedia(styleMediaId);
        Long reviewId = reviewMediaId == null ? null : mapper.findReviewId(reviewMediaId);
        return reviewId == null ? null : mapper.lockReviewPhoto(reviewId, reviewMediaId);
    }

    /** 지금 쓸 수 있는 사진인지 보고, 사진 자체의 사용 기한을 돌려준다 */
    private LocalDateTime requireUsable(MediaUsage u) {
        Map<String, Object> m = lockPhoto(u.styleMediaId, u.reviewMediaId);
        if (m == null) throw notAllowed("사진이 없습니다.");
        if (((Number) m.get("USABLE")).intValue() != 1) throw notAllowed(u.reviewMediaId != null ? "고객이 마케팅에 쓰는 것을 허락하지 않았거나 지금 보이지 않는 사진입니다." : "검수를 통과하지 않았거나 쓰지 않기로 한 사진입니다.");
        Object to = m.get("USAGE_VALID_TO_AT");
        return to == null ? null : to instanceof java.sql.Timestamp t ? t.toLocalDateTime() : (LocalDateTime) to;
    }

    private static void requireInRights(MediaUsage u, LocalDateTime at, String name) {
        if (at.isBefore(u.rightsStartAt)) throw notAllowed(name + "가 계약 시작보다 앞섭니다.");
        if (u.usableUntil() != null && !at.isBefore(u.usableUntil())) throw notAllowed(name + "에는 이미 쓸 수 있는 기간이 끝나 있습니다.");
    }

    private static void fill(MediaUsage u, Input in) {
        if (in.purpose() == null || !PURPOSES.contains(in.purpose())) throw invalid("용도를 골라 주세요.");
        if (in.channel() == null || !CHANNELS.contains(in.channel())) throw invalid("사용처를 골라 주세요.");
        if (in.placement() == null || !PLACEMENTS.contains(in.placement())) throw invalid("자리를 골라 주세요.");
        if (in.rightsStartAt() == null) throw invalid("계약 시작을 적어 주세요.");
        if (in.rightsEndAt() != null && !in.rightsEndAt().isAfter(in.rightsStartAt())) throw invalid("계약 끝은 시작보다 뒤여야 합니다.");
        if (in.plannedStartAt() == null) throw invalid("올리기로 한 때를 적어 주세요.");
        if (in.plannedEndAt() != null && !in.plannedEndAt().isAfter(in.plannedStartAt())) throw invalid("내리기로 한 때는 올리기로 한 때보다 뒤여야 합니다.");
        u.usagePurposeCd = in.purpose();
        u.usageChannelCd = in.channel();
        u.placementCd = in.placement();
        u.campaignId = in.campaignId();
        u.rightsScopeDesc = text(in.rightsScope(), 167, "계약이 허락한 이용 범위");
        u.rightsStartAt = in.rightsStartAt();
        u.rightsEndAt = in.rightsEndAt();
        u.plannedStartAt = in.plannedStartAt();
        u.plannedEndAt = in.plannedEndAt();
        if (u.plannedEndAt != null && u.usableUntil() != null && u.plannedEndAt.isAfter(u.usableUntil())) throw invalid("쓸 수 있는 기간이 끝난 뒤까지 게시할 수 없습니다.");
        u.landingUrl = url(in.landingUrl(), "연결되는 주소");
        u.postCaptionCn = optional(in.caption(), 734, "게시 문구");
    }

    private MediaUsage lock(long id, Integer rowVersion) {
        if (rowVersion == null) throw invalid("화면에서 본 행 버전이 필요합니다.");
        MediaUsage u = require(mapper.lock(id));
        if (u.rowVer != rowVersion) throw new RowVersionConflictException(TABLE, id);
        return u;
    }

    private void save(MediaUsage u) {
        try {
            RowVersions.requireUpdated(mapper.update(u), TABLE, u.styleMediaUsageId);
        } catch (DuplicateKeyException e) {
            throw state("같은 사용처에 같은 게시물 번호가 이미 있습니다.");
        }
    }

    private void log(long adminUserId, MediaUsage u, String work, String reason) {
        Map<String, Object> more = new LinkedHashMap<>();
        more.put("사용처", u.usageChannelCd);
        more.put("상태", u.usageStatusCd);
        more.put(u.styleMediaId != null ? "상품사진" : "상품평사진", u.styleMediaId != null ? u.styleMediaId : u.reviewMediaId);
        more.put("계약끝", u.rightsEndAt == null ? null : u.rightsEndAt.toString());
        if (u.takedownReasonCd != null) more.put("내린까닭", u.takedownReasonCd);
        workLog.together(adminUserId, MENU, TABLE, u.styleMediaUsageId, work, reason, more);
    }

    private static Map<String, Object> view(MediaUsage u, LocalDateTime now) {
        Map<String, Object> v = new LinkedHashMap<>();
        LocalDateTime until = u.usableUntil();
        v.put("id", u.styleMediaUsageId);
        v.put("source", u.styleMediaId != null ? "STYLE" : "REVIEW");
        v.put("mediaId", u.styleMediaId != null ? u.styleMediaId : u.reviewMediaId);
        v.put("imageUrl", u.mediaUrl);   // 상품평 사진은 관리자 상품평 화면의 주소로 본다
        v.put("styleId", u.styleId);
        v.put("styleNo", u.styleNo);
        v.put("styleName", u.styleNm);
        v.put("purpose", u.usagePurposeCd);
        v.put("channel", u.usageChannelCd);
        v.put("placement", u.placementCd);
        v.put("campaignId", u.campaignId);
        v.put("campaignName", u.campaignNm);
        v.put("rightsScope", u.rightsScopeDesc);
        v.put("rightsStartAt", u.rightsStartAt);
        v.put("rightsEndAt", u.rightsEndAt);
        v.put("usableUntil", until);
        v.put("status", u.usageStatusCd);
        v.put("plannedStartAt", u.plannedStartAt);
        v.put("plannedEndAt", u.plannedEndAt);
        v.put("postedAt", u.postedAt);
        v.put("takedownRequestedAt", u.takedownRequestedAt);
        v.put("takedownReason", u.takedownReasonCd);
        v.put("takenDownAt", u.takenDownAt);
        v.put("takenDownConfirmedBy", u.takenDownConfirmedByAdminNm);
        v.put("takenDownEvidence", u.takenDownEvidenceCn);
        v.put("postId", u.externalPostIdentifierVal);
        v.put("postUrl", u.externalPostUrl);
        v.put("landingUrl", u.landingUrl);
        v.put("caption", u.postCaptionCn);
        v.put("registeredBy", u.registeredByAdminNm);
        v.put("rowVersion", u.rowVer);
        boolean over = until != null && !until.isAfter(now);
        v.put("expired", over);
        v.put("actions", switch (u.usageStatusCd) {
            case PLANNED -> over ? List.of("EDIT", "CANCEL") : List.of("EDIT", "POST", "CANCEL");
            case POSTED -> List.of("EDIT", "REQUEST_TAKEDOWN", "CONFIRM_TAKEN_DOWN");
            case REQUESTED -> List.of("CONFIRM_TAKEN_DOWN");
            default -> List.of();
        });
        return v;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static MediaUsage require(MediaUsage u) {
        if (u == null) throw new BusinessException(ErrorCode.MEDIA_USAGE_NOT_FOUND, "게시 기록이 없습니다.");
        return u;
    }

    private static String optional(String v, int max, String name) {
        if (v == null || v.isBlank()) return null;
        return text(v, max, name);
    }

    private static String text(String v, int max, String name) {
        String t = v == null ? "" : v.strip();
        if (t.isEmpty()) throw invalid(name + "을(를) 적어 주세요.");
        if (t.codePointCount(0, t.length()) > max) throw invalid(name + "은(는) " + max + "자까지입니다.");
        return t;
    }

    private static String url(String v, String name) {
        String t = optional(v, 500, name);
        if (t != null && !t.matches("https://[^\\s\"'<>]+")) throw invalid(name + "는 https://로 시작해야 합니다.");
        return t;
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.STYLE_INPUT_INVALID, message);
    }

    private static BusinessException state(String message) {
        return new BusinessException(ErrorCode.STYLE_STATE_CONFLICT, message);
    }

    private static BusinessException notAllowed(String message) {
        return new BusinessException(ErrorCode.MEDIA_USAGE_NOT_ALLOWED, message);
    }
}
