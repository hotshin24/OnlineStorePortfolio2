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
    private String channelCd;
    private byte[] tokenHash;
    private String tokenFamilyIdentifierVal;
    private LocalDateTime issuedAt;
    private LocalDateTime tokenExpiresAt;
    private String issuedIp;
    private LocalDateTime rotatedAt;
    private LocalDateTime revokedAt;
    private String revocationReasonCd;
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
    public String getChannelCd() { return channelCd; }
    public DeviceSessionRow setChannelCd(String v) { this.channelCd = v; return this; }
    public byte[] getTokenHash() { return tokenHash; }
    public DeviceSessionRow setTokenHash(byte[] v) { this.tokenHash = v; return this; }
    public String getTokenFamilyIdentifierVal() { return tokenFamilyIdentifierVal; }
    public DeviceSessionRow setTokenFamilyIdentifierVal(String v) { this.tokenFamilyIdentifierVal = v; return this; }
    public LocalDateTime getIssuedAt() { return issuedAt; }
    public DeviceSessionRow setIssuedAt(LocalDateTime v) { this.issuedAt = v; return this; }
    public LocalDateTime getTokenExpiresAt() { return tokenExpiresAt; }
    public DeviceSessionRow setTokenExpiresAt(LocalDateTime v) { this.tokenExpiresAt = v; return this; }
    public String getIssuedIp() { return issuedIp; }
    public DeviceSessionRow setIssuedIp(String v) { this.issuedIp = v; return this; }
    public LocalDateTime getRotatedAt() { return rotatedAt; }
    public DeviceSessionRow setRotatedAt(LocalDateTime v) { this.rotatedAt = v; return this; }
    public LocalDateTime getRevokedAt() { return revokedAt; }
    public DeviceSessionRow setRevokedAt(LocalDateTime v) { this.revokedAt = v; return this; }
    public String getRevocationReasonCd() { return revocationReasonCd; }
    public DeviceSessionRow setRevocationReasonCd(String v) { this.revocationReasonCd = v; return this; }
    public LocalDateTime getLastAccessedAt() { return lastAccessedAt; }
    public DeviceSessionRow setLastAccessedAt(LocalDateTime v) { this.lastAccessedAt = v; return this; }
    public String getOsNotificationAllowedYn() { return osNotificationAllowedYn; }
    public DeviceSessionRow setOsNotificationAllowedYn(String v) { this.osNotificationAllowedYn = v; return this; }
    public String getBiometricRegisteredYn() { return biometricRegisteredYn; }
    public DeviceSessionRow setBiometricRegisteredYn(String v) { this.biometricRegisteredYn = v; return this; }
}
