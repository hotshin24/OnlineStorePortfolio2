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
    @Test void ordinarySpacedRows() throws Exception {
        try (var wb = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            var sheet = wb.createSheet("등록");
            sheet.createRow(0).createCell(0).setCellValue("이름");
            sheet.createRow(1).createCell(0).setCellValue(" ");
            sheet.createRow(100).createCell(0).setCellValue("상품");
            wb.write(out);
            var lines = ExcelForm.read(out.toByteArray(), List.of("이름"), 1);
            assertThat(lines).hasSize(1);
            assertThat(lines.getFirst().rowNo()).isEqualTo(101);
        }
    }
    @Test void workbookArchiveBudget() throws Exception {
        byte[] template = ExcelForm.write("등록", List.of("이름"), List.of(List.of("상품")));
        var out = new ByteArrayOutputStream();
        try (var input = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(template));
             var output = new java.util.zip.ZipOutputStream(out)) {
            java.util.zip.ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                output.putNextEntry(new java.util.zip.ZipEntry(entry.getName()));
                input.transferTo(output);
                output.closeEntry();
            }
            output.putNextEntry(new java.util.zip.ZipEntry("xl/media/content.bin"));
            byte[] block = new byte[8192];
            for (int i = 0; i < 1025; i++) output.write(block);
            output.closeEntry();
        }
        assertThatThrownBy(() -> ExcelForm.read(out.toByteArray(), List.of("이름"), 2))
                .isInstanceOf(BusinessException.class);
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
    @Test void businessRowBudget() {
        byte[] body = ExcelForm.write("등록", List.of("이름"), List.of(List.of("상품1"), List.of("상품2")));
        assertThatThrownBy(() -> ExcelForm.read(body, List.of("이름"), 1)).isInstanceOf(BusinessException.class);
    }
    @Test void rowBudget() throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var sheet = wb.createSheet("등록");
            sheet.createRow(0).createCell(0).setCellValue("이름");
            sheet.createRow(100_001).createCell(0).setCellValue("상품");
            wb.write(out);
            assertThatThrownBy(() -> ExcelForm.read(out.toByteArray(), List.of("이름"), 2)).isInstanceOf(BusinessException.class);
        }
    }
}
