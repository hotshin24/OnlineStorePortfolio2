package com.shop.common.excel;

import com.shop.common.web.BusinessException;
import org.junit.jupiter.api.Test;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import java.io.ByteArrayOutputStream;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

class ExcelFormLimitsTest {
    @Test void ordinaryTemplate() {
        byte[] body = ExcelForm.write("등록", List.of("이름"), List.of(List.of("상품")));
        assertThat(ExcelForm.read(body, List.of("이름"), 2)).hasSize(1);
    }
    @Test void archiveBudget() throws Exception {
        var out = new ByteArrayOutputStream();
        try (var zip = new java.util.zip.ZipOutputStream(out)) {
            zip.putNextEntry(new java.util.zip.ZipEntry("content.bin"));
            byte[] block = new byte[8192];
            for (int i = 0; i < 1025; i++) zip.write(block);
            zip.closeEntry();
        }
        assertThatThrownBy(() -> ExcelForm.read(out.toByteArray(), List.of("이름"), 2)).isInstanceOf(BusinessException.class);
    }
    @Test void sheetPolicy() throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            wb.createSheet("등록").createRow(0).createCell(0).setCellValue("이름");
            wb.getSheetAt(0).createRow(1).createCell(0).setCellValue("상품");
            wb.createSheet("추가");
            wb.write(out);
            assertThatThrownBy(() -> ExcelForm.read(out.toByteArray(), List.of("이름"), 2)).isInstanceOf(BusinessException.class);
        }
    }
    @Test void rowBudget() throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var sheet = wb.createSheet("등록");
            sheet.createRow(0).createCell(0).setCellValue("이름");
            sheet.createRow(100).createCell(0).setCellValue("상품");
            wb.write(out);
            assertThatThrownBy(() -> ExcelForm.read(out.toByteArray(), List.of("이름"), 2)).isInstanceOf(BusinessException.class);
        }
    }
}
