package com.shop.stat.service;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;

/** 통계 엑셀 (구현 IM-223 A, 재고 목록 엑셀도 같이 씀 IM-504 A): 스트리밍 xlsx 시트 하나, 머리줄은 한글 컬럼명, 금액·건수는 숫자 셀. 개인정보 칸은 없다 (ST-26 A) */
public final class StatExcel {

    public record Col(String key, String title) {}

    static final List<Col> SALES = List.of(new Col("salesDt", "매출 일자"), new Col("salesChannelCd", "판매 채널"),
            new Col("paidOrderCnt", "결제 완료 주문 건수"), new Col("paidItemQty", "결제 완료 주문 상품 수량"), new Col("refundRequestCompletedCnt", "취소·환불 완료 건수"),
            new Col("productSalesAmt", "상품 판매가 합계"), new Col("gradeDiscountAmt", "등급 할인"), new Col("couponDiscountAmt", "쿠폰 할인"),
            new Col("promotionDiscountAmt", "프로모션 할인"), new Col("employeeDiscountAmt", "임직원 할인"), new Col("paymentMethodDiscountAmt", "결제 수단 행사 할인"),
            new Col("deliveryFeeAmt", "배송비"), new Col("paidAmt", "결제 금액 합계"), new Col("pgPaidAmt", "PG 결제 금액"), new Col("depositUsedAmt", "예치금 사용"),
            new Col("pointUsedAmt", "적립금 사용"), new Col("refundTotalAmt", "취소·환불 금액"), new Col("netSalesAmt", "순매출"),
            new Col("guestPaidOrderCnt", "비회원 결제 완료 주문 건수"), new Col("guestNetSalesAmt", "비회원 순매출"), new Col("live", "오늘 계산 값"));
    static final List<Col> MEMBERS = List.of(new Col("statDt", "통계 일자"), new Col("joinChannelCd", "가입 채널"), new Col("joinCnt", "가입"),
            new Col("withdrawalConfirmedCnt", "탈퇴 확정"), new Col("dormantConvertedCnt", "휴면 전환"), new Col("dormantReleasedCnt", "휴면 해제"),
            new Col("activeMemberCnt", "정상 회원"), new Col("dormantMemberCnt", "휴면 회원"), new Col("withdrawalPendingMemberCnt", "탈퇴 유예 회원"),
            new Col("suspendedMemberCnt", "정지 회원"), new Col("gradeMemberCount", "등급별 정상 회원 수"), new Col("live", "오늘 계산 값"));
    static final List<Col> ATTRIBUTION = List.of(new Col("sourceNm", "유입 출처"), new Col("mediumNm", "유입 매체"), new Col("campaignNm", "캠페인"),
            new Col("joinCnt", "가입"), new Col("joinRt", "비율 (%)"));
    static final List<Col> PRODUCTS = List.of(new Col("rank", "순위"), new Col("keyCd", "코드"), new Col("keyNm", "이름"), new Col("orderQty", "주문 수량"),
            new Col("orderAmt", "주문 금액 (할인 전)"), new Col("canceledQty", "취소 수량"), new Col("canceledAmt", "취소 금액"), new Col("returnedQty", "반품 수량"), new Col("returnedAmt", "반품 금액"), new Col("netQty", "순 수량"),
            new Col("netAmt", "순 금액"));

    private StatExcel() {}

    public static byte[] write(String sheetName, List<Col> cols, List<Map<String, Object>> rows) {
        return write(sheetName, cols, rows, List.of());
    }

    public static byte[] write(String sheetName, List<Col> cols, List<Map<String, Object>> rows, List<String> notes) {
        try (SXSSFWorkbook wb = new SXSSFWorkbook(200); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            SXSSFSheet sh = wb.createSheet(sheetName);
            CellStyle head = wb.createCellStyle();
            Font bold = wb.createFont();
            bold.setBold(true);
            head.setFont(bold);
            Row h = sh.createRow(0);
            for (int i = 0; i < cols.size(); i++) {
                Cell c = h.createCell(i);
                c.setCellValue(cols.get(i).title());
                c.setCellStyle(head);
            }
            int n = 1;
            for (Map<String, Object> r : rows) {
                Row x = sh.createRow(n++);
                for (int i = 0; i < cols.size(); i++) {
                    Object v = r.get(cols.get(i).key());
                    Cell c = x.createCell(i);
                    if (v instanceof Number num) c.setCellValue(num.doubleValue());
                    else if (v instanceof Boolean b) c.setCellValue(b ? "Y" : "N");
                    else if (v != null) c.setCellValue(v.toString());
                }
            }
            if (!notes.isEmpty()) {
                SXSSFSheet info = wb.createSheet("자료 안내");
                info.createRow(0).createCell(0).setCellValue("자료 출처");
                for (int i = 0; i < notes.size(); i++) info.createRow(i + 1).createCell(0).setCellValue(notes.get(i));
                info.setColumnWidth(0, 120 * 256);
            }
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
