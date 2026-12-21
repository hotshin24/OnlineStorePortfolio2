package com.shop.member.social;

import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.service.SignupService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 소셜 로그인 행 쓰기와 제공자 연결 폐기 (구현 IM-925 A). 가입·연결·해제·탈퇴 확정·재시도 배치가 함께 쓴다.
 * 폐기는 총 3회(첫 시도 + 배치 2회), 마지막 시도가 끝나면 성공 여부와 관계없이 행을 지운다. 실패 동안 응답 원문은 바로 NULL (C-54, C-194).
 */
@Component
public class SocialAccounts {

    static final int REVOKE_MAX = 3;

    private final SocialAccountMapper mapper;
    private final SocialProviderClient provider;
    private final FieldCipher cipher;

    public SocialAccounts(SocialAccountMapper mapper, SocialProviderClient provider, FieldCipher cipher) {
        this.mapper = mapper;
        this.provider = provider;
        this.cipher = cipher;
    }

    /** 소셜 로그인 행을 만들고 연결 이벤트를 남긴다. 그 소셜 계정이 이미 다른 행에 있으면 409 (3-1) */
    public void insertSocialFor(long memberId, SignupService.SocialJoin s, LocalDateTime now) {
        SocialAccountMapper.Row row = new SocialAccountMapper.Row();
        row.memberId = memberId;
        row.loginTypeCd = s.provider();
        row.externalAccountIdentifierVal = s.externalId();
        row.providerProfileJsonEnc = s.profileJsonEnc();
        row.providerRefreshTokenEnc = s.refreshTokenEnc();
        row.lastLoginAt = now;
        try {
            mapper.insertSocial(row);
        } catch (DuplicateKeyException e) {
            String msg = String.valueOf(e.getMostSpecificCause().getMessage());
            if (msg.contains("MEMBER_ID_LOGIN_TYPE_CD"))
                throw new BusinessException(ErrorCode.SOCIAL_ACCOUNT_IN_USE, "이 회원에는 이미 같은 제공자 계정이 연결돼 있습니다.");
            throw new BusinessException(ErrorCode.SOCIAL_ACCOUNT_IN_USE, "이 소셜 계정은 다른 회원에 연결돼 있습니다.");
        }
        event(memberId, s.provider(), s.externalId(), "LINK", "SUCCESS", null, null, now, null);
    }

    public void markEmailVerified(long memberId, LocalDateTime now) {
        mapper.markEmailVerified(memberId, now, new SocialAccountMapper.Row());
    }

    /**
     * 잠근 소셜 행 하나의 연결을 폐기한다: 성공이면 행 삭제, 실패면 시도 횟수 +1(3회째면 삭제) 하고 응답 원문 NULL.
     * @return 행을 지웠으면 true
     */
    public boolean revoke(SocialAccountMapper.Row row, String ip, LocalDateTime now) {
        int attempt = (row.providerTokenRevocationAttemptCnt == null ? 0 : row.providerTokenRevocationAttemptCnt) + 1;
        String token = row.providerRefreshTokenEnc == null ? null : cipher.decryptToString(row.providerRefreshTokenEnc);
        try {
            provider.revoke(row.loginTypeCd, row.externalAccountIdentifierVal, token);
            event(row.memberId, row.loginTypeCd, row.externalAccountIdentifierVal, "TOKEN_REVOKE", "SUCCESS", null, null, now, ip);
            mapper.deleteById(row.loginAccountId);
            return true;
        } catch (SocialProviderClient.SocialProviderException e) {
            event(row.memberId, row.loginTypeCd, row.externalAccountIdentifierVal, "TOKEN_REVOKE", "FAILED", e.providerErrorRawVal(), e.getMessage(), now, ip);
            if (attempt >= REVOKE_MAX) {
                mapper.deleteById(row.loginAccountId);
                return true;
            }
            mapper.markRevokePending(row.loginAccountId, attempt, new SocialAccountMapper.Row());
            return false;
        }
    }

    /** 폐기 대기 중인 행을 같은 소셜 계정으로 다시 쓸 때: 폐기하지 않고 옛 행만 지운다 (C-69, 39-1) */
    public void cancelPendingRevoke(SocialAccountMapper.Row row, LocalDateTime now, String ip) {
        mapper.deleteById(row.loginAccountId);
        event(row.memberId, row.loginTypeCd, row.externalAccountIdentifierVal, "TOKEN_REVOKE_CANCEL", "SUCCESS", null, null, now, ip);
    }

    public void event(Long memberId, String type, String externalId, String eventTypeCd, String resultCd, String providerErrorRawVal,
                      String failReason, LocalDateTime now, String ip) {
        SocialAccountMapper.Event e = new SocialAccountMapper.Event();
        e.memberId = memberId;
        e.occurredAt = now;
        e.requestIp = ip;
        e.loginTypeCd = type;
        e.externalAccountIdentifierVal = externalId;
        e.eventTypeCd = eventTypeCd;
        e.resultCd = resultCd;
        e.providerErrorRawVal = providerErrorRawVal == null ? null : truncate(providerErrorRawVal, 100);
        e.failureReasonCn = failReason == null ? null : truncate(failReason, 167);
        mapper.insertEvent(e);
    }

    private static String truncate(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n);
    }
}
