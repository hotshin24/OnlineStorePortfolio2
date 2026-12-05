package com.shop.common.persistence;

import com.shop.common.actor.ActorType;

import java.time.LocalDateTime;

/**
 * 시스템 컬럼 6개(지시 규칙 1, 공통 결정 8번)를 가진 행 객체의 바탕 클래스.
 * MyBatis INSERT·UPDATE 때 AuditInterceptor가 채우고, 매퍼 SQL은 이 값을 그대로 쓴다:
 * INSERT는 CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT을 항상 넣는다(DB 기본값에 맡기지 않음, IM-15 A 함수 인덱스 테이블도 같은 규칙).
 * UPDATE는 UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT을 항상 넣는다(DB에 ON UPDATE 없음).
 */
public abstract class Audited {

    private ActorType createdByTypeCd;
    private String createdBy;
    private LocalDateTime createdAt;
    private ActorType updatedByTypeCd;
    private String updatedBy;
    private LocalDateTime updatedAt;

    public ActorType getCreatedByTypeCd() { return createdByTypeCd; }
    public void setCreatedByTypeCd(ActorType v) { this.createdByTypeCd = v; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String v) { this.createdBy = v; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime v) { this.createdAt = v; }
    public ActorType getUpdatedByTypeCd() { return updatedByTypeCd; }
    public void setUpdatedByTypeCd(ActorType v) { this.updatedByTypeCd = v; }
    public String getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(String v) { this.updatedBy = v; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime v) { this.updatedAt = v; }
}
