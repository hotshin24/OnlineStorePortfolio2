package com.shop.member.social;

/**
 * 소셜 로그인 제공자 어댑터 (구현 IM-928 A): 카카오·네이버·구글·애플의 OAuth 인가 주소, 인가 코드 교환, 연결 폐기.
 * 실제 업체 키가 없는 동안은 데모 구현만 있고(shop.member.social.client = demo), 실제 업체를 붙이면 이 인터페이스의 구현만 바꾼다.
 * 제공자에게는 이메일·닉네임·프로필 이미지만 요청한다(C-50 A).
 */
public interface SocialProviderClient {

    /** 동의 쪽 주소. 사용자를 이 주소로 보내면 제공자가 redirectUri?code=…&amp;state=…로 돌려보낸다 */
    String authorizeUrl(String provider, String state, String redirectUri);

    /** 인가 코드를 토큰과 사용자 정보로 바꾼다. 실패·취소면 {@link SocialProviderException} */
    Profile exchange(String provider, String code, String redirectUri);

    /** 제공자 쪽 연결 폐기. 실패면 {@link SocialProviderException} (C-51, C-54) */
    void revoke(String provider, String externalId, String refreshToken);

    /**
     * @param externalId    제공자 사용자 ID
     * @param email         제공자가 준 이메일 (없을 수 있음)
     * @param emailVerified 제공자가 인증한 이메일이면 true (30-7)
     * @param profileJson   사용자 정보 응답 원문 (암호화해 저장, C-48 B)
     * @param refreshToken  제공자 리프레시 토큰 (암호화해 저장, 액세스 토큰은 저장하지 않음, C-51)
     */
    record Profile(String externalId, String email, boolean emailVerified, String nickname, String profileJson, String refreshToken) {}

    class SocialProviderException extends RuntimeException {
        private final String providerErrorRawVal;

        public SocialProviderException(String providerErrorRawVal, String message) {
            super(message);
            this.providerErrorRawVal = providerErrorRawVal;
        }

        public String providerErrorRawVal() {
            return providerErrorRawVal;
        }
    }
}
