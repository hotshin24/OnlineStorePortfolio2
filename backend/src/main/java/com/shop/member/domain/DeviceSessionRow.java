package com.shop.member.domain;

import com.shop.common.persistence.Audited;
import java.time.LocalDateTime;

/** 기기·세션 MBR_DEVICE_SESSION: 기기 행(DEVICE)과 리프레시 토큰 행(REFRESH_TOKEN) (C-205 A). */
public class DeviceSessionRow extends Audited {
    private Long deviceSessionId;
    private String deviceSessionTypeCd;
    private Long memberId;
    private Long parentDeviceSessionId;
    private String parentDeviceSessionTypeCd;
    private String deviceIdentifierVal;
    private String salesChannelCd;
    private byte[] refreshTokenHash;
    private String refreshTokenFamilyIdentifierVal;
    private LocalDateTime refreshTokenIssuedAt;
    private LocalDateTime refreshTokenExpiresAt;
    private String refreshTokenIssuedIp;
    private LocalDateTime refreshTokenRotatedAt;
    private LocalDateTime refreshTokenRevokedAt;
    private String refreshTokenRevocationReasonCd;
    private LocalDateTime lastAccessedAt;
    private String osNotificationAllowedYn;
    private String biometricRegisteredYn;

    public Long getDeviceSessionId() { return deviceSessionId; }
    public DeviceSessionRow setDeviceSessionId(Long v) { this.deviceSessionId = v; return this; }
    public String getDeviceSessionTypeCd() { return deviceSessionTypeCd; }
    public DeviceSessionRow setDeviceSessionTypeCd(String v) { this.deviceSessionTypeCd = v; return this; }
    public Long getMemberId() { return memberId; }
    public DeviceSessionRow setMemberId(Long v) { this.memberId = v; return this; }
    public Long getParentDeviceSessionId() { return parentDeviceSessionId; }
    public DeviceSessionRow setParentDeviceSessionId(Long v) { this.parentDeviceSessionId = v; return this; }
    public String getParentDeviceSessionTypeCd() { return parentDeviceSessionTypeCd; }
    public DeviceSessionRow setParentDeviceSessionTypeCd(String v) { this.parentDeviceSessionTypeCd = v; return this; }
    public String getDeviceIdentifierVal() { return deviceIdentifierVal; }
    public DeviceSessionRow setDeviceIdentifierVal(String v) { this.deviceIdentifierVal = v; return this; }
    public String getSalesChannelCd() { return salesChannelCd; }
    public DeviceSessionRow setSalesChannelCd(String v) { this.salesChannelCd = v; return this; }
    public byte[] getRefreshTokenHash() { return refreshTokenHash; }
    public DeviceSessionRow setRefreshTokenHash(byte[] v) { this.refreshTokenHash = v; return this; }
    public String getRefreshTokenFamilyIdentifierVal() { return refreshTokenFamilyIdentifierVal; }
    public DeviceSessionRow setRefreshTokenFamilyIdentifierVal(String v) { this.refreshTokenFamilyIdentifierVal = v; return this; }
    public LocalDateTime getRefreshTokenIssuedAt() { return refreshTokenIssuedAt; }
    public DeviceSessionRow setRefreshTokenIssuedAt(LocalDateTime v) { this.refreshTokenIssuedAt = v; return this; }
    public LocalDateTime getRefreshTokenExpiresAt() { return refreshTokenExpiresAt; }
    public DeviceSessionRow setRefreshTokenExpiresAt(LocalDateTime v) { this.refreshTokenExpiresAt = v; return this; }
    public String getRefreshTokenIssuedIp() { return refreshTokenIssuedIp; }
    public DeviceSessionRow setRefreshTokenIssuedIp(String v) { this.refreshTokenIssuedIp = v; return this; }
    public LocalDateTime getRefreshTokenRotatedAt() { return refreshTokenRotatedAt; }
    public DeviceSessionRow setRefreshTokenRotatedAt(LocalDateTime v) { this.refreshTokenRotatedAt = v; return this; }
    public LocalDateTime getRefreshTokenRevokedAt() { return refreshTokenRevokedAt; }
    public DeviceSessionRow setRefreshTokenRevokedAt(LocalDateTime v) { this.refreshTokenRevokedAt = v; return this; }
    public String getRefreshTokenRevocationReasonCd() { return refreshTokenRevocationReasonCd; }
    public DeviceSessionRow setRefreshTokenRevocationReasonCd(String v) { this.refreshTokenRevocationReasonCd = v; return this; }
    public LocalDateTime getLastAccessedAt() { return lastAccessedAt; }
    public DeviceSessionRow setLastAccessedAt(LocalDateTime v) { this.lastAccessedAt = v; return this; }
    public String getOsNotificationAllowedYn() { return osNotificationAllowedYn; }
    public DeviceSessionRow setOsNotificationAllowedYn(String v) { this.osNotificationAllowedYn = v; return this; }
    public String getBiometricRegisteredYn() { return biometricRegisteredYn; }
    public DeviceSessionRow setBiometricRegisteredYn(String v) { this.biometricRegisteredYn = v; return this; }
}
