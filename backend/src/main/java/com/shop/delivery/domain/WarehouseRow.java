package com.shop.delivery.domain;

/** 출고 창고 (송장 보내는 곳·택배사 고객 코드, DC-189 A·DC-190 A) */
public class WarehouseRow {
    public long warehouseId;
    public String warehouseCd;
    public String waybillDisplayNm;
    public String postalCodeVal;
    public String roadAddr;
    public String detailAddr;
    public String representativePhoneNo;
    public String courierCustomerCd;
    public String courierPickupBranchCd;
}
