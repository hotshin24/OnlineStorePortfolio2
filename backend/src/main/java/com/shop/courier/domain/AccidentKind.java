package com.shop.courier.domain;

/** 출고 사고와 회수 사고. 표와 키의 이름은 여기에서만 온다 */
public enum AccidentKind {
    SHIPMENT("DLV_WAYBILL_ACCIDENT", "WAYBILL_ACCIDENT_ID", "SHIPMENT_WAYBILL_ID"),
    PICKUP("DLV_PICKUP_WAYBILL_ACCIDENT", "PICKUP_WAYBILL_ACCIDENT_ID", "PICKUP_WAYBILL_ID");

    private final String table;
    private final String idColumn;
    private final String waybillColumn;

    AccidentKind(String table, String idColumn, String waybillColumn) {
        this.table = table;
        this.idColumn = idColumn;
        this.waybillColumn = waybillColumn;
    }

    public String getTable() { return table; }
    public String getIdColumn() { return idColumn; }
    public String getWaybillColumn() { return waybillColumn; }
}
