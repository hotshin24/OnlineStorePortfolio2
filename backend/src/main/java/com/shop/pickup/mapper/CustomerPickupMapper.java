package com.shop.pickup.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 고객의 반품 화면에 보이는 회수 (화면 승인 12-25 11:11). 읽기만 한다. 택배사 원래 코드, 증빙, 운임, 배상은 읽지 않는다 */
@Mapper
public interface CustomerPickupMapper {

    class Row {
        public long claimId;
        public long pickupRequestId;
        public String statusCd;
        public LocalDate preferredDt;
        public LocalDate scheduledVisitDt;
        public String senderNm;
        public String address;
        public String failureReasonCd;
        /** 접수했는데 택배사 답을 아직 모름 */
        public boolean confirming;
        /** 지금 접수에 끝나지 않은 송장이 있음 */
        public boolean open;
        /** 철회했지만 다른 반품과 함께 담기로 한 박스를 아직 가져가지 않음 (DC-271 A) */
        public boolean takeOutOfBox;
        public boolean lost;
    }

    class ParcelRow {
        public long pickupRequestId;
        public String trackingNo;
        public String statusCd;
        public LocalDateTime pickedUpAt;
        public LocalDate expectedDeliveryDt;
        public LocalDateTime deliveredAt;
        public String failureReasonCd;
        public LocalDate revisitDt;
        public boolean hasHistory;
        public String orderItemNo;
    }

    class AddressRow {
        public long pickupRequestId;
        public String senderNm;
        public byte[] senderMobilePhoneNumberEnc;
        public String postalCodeVal;
        public String roadAddr;
        public String lotNumberAddr;
        public byte[] detailAddressEnc;
        public String legalDongCd;
        public String pickupPlaceCd;
        public byte[] pickupRequestEnc;
        public long rowVer;
    }

    List<Row> findByOrder(@Param("orderId") long orderId);
    List<ParcelRow> findParcels(@Param("orderId") long orderId);
    /** 그 회원의 주문에 달린 회수만. 개인정보를 지운 뒤에는 없는 것으로 답한다 */
    AddressRow findAddress(@Param("memberId") long memberId, @Param("orderNo") String orderNo, @Param("claimNo") String claimNo);
}
