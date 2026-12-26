package com.shop.common.excel;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 엑셀 일괄 등록 양식 (구현 IM-623 A). 첫 시트 첫 줄이 정해진 머리줄과 같아야 하고, 빈 줄은 건너뛴다.
 * 양식의 칸은 모두 글자 서식이라 열 코드 01이 1로 바뀌지 않는다. 날짜 서식 칸은 yyyy-MM-dd HH:mm:ss로 읽는다.
 */
public final class ExcelForm {

    public static final int MAX_BYTES = 5 * 1024 * 1024;

    /** rowNo는 엑셀 화면의 줄 번호 (머리줄이 1) */
    public record Line(int rowNo, List<String> cells) {
        public String get(int i) { return cells.get(i); }
    }

    public record RowError(int rowNo, String message) {}

    private ExcelForm() {}

    public static byte[] template(String sheetName, List<String> headers) { return write(sheetName, headers, List.of()); }

    /** 양식에 줄을 채운 파일. 모든 칸이 글자라 다시 읽으면 같은 값이다 */
    public static byte[] write(String sheetName, List<String> headers, List<List<String>> rows) {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sh = wb.createSheet(sheetName);
            CellStyle text = wb.createCellStyle();
            text.setDataFormat(wb.createDataFormat().getFormat("@"));
            CellStyle head = wb.createCellStyle();
            Font bold = wb.createFont();
            bold.setBold(true);
            head.setFont(bold);
            Row h = sh.createRow(0);
            for (int i = 0; i < headers.size(); i++) {
                sh.setDefaultColumnStyle(i, text);
                sh.setColumnWidth(i, 20 * 256);
                Cell c = h.createCell(i);
                c.setCellValue(headers.get(i));
                c.setCellStyle(head);
            }
            for (int r = 0; r < rows.size(); r++) {
                Row row = sh.createRow(r + 1);
                for (int i = 0; i < headers.size(); i++) if (rows.get(r).get(i) != null) {
                    Cell c = row.createCell(i);
                    c.setCellStyle(text);
                    c.setCellValue(rows.get(r).get(i));
                }
            }
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static List<Line> read(byte[] body, List<String> headers, int maxRows) {
        if (body == null || body.length == 0) throw invalid("파일이 비어 있습니다.");
        if (body.length > MAX_BYTES) throw invalid("파일은 5MB까지입니다.");
        ExcelPreflight.check(body, headers.size(), maxRows);
        DataFormatter fmt = new DataFormatter(Locale.KOREA);
        List<Line> out = new ArrayList<>();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(body))) {
            Sheet sh = wb.getSheetAt(0);
            Row h = sh.getRow(0);
            for (int i = 0; i < headers.size(); i++)
                if (h == null || !headers.get(i).equals(text(h.getCell(i), fmt)))
                    throw invalid("첫 줄 머리글이 양식과 다릅니다. " + (i + 1) + "번째 칸은 '" + headers.get(i) + "'입니다.");
            for (int n = 1; n <= sh.getLastRowNum(); n++) {
                Row row = sh.getRow(n);
                if (row == null) continue;
                List<String> cells = new ArrayList<>();
                for (int i = 0; i < headers.size(); i++) cells.add(text(row.getCell(i), fmt));
                if (cells.stream().allMatch(java.util.Objects::isNull)) continue;
                if (out.size() == maxRows) throw invalid("한 번에 " + maxRows + "줄까지 올릴 수 있습니다.");
                out.add(new Line(n + 1, cells));
            }
        } catch (BusinessException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw invalid("xlsx 파일을 읽을 수 없습니다.");
        }
        if (out.isEmpty()) throw invalid("등록할 줄이 없습니다.");
        return out;
    }

    /** 틀린 줄이 하나라도 있으면 파일 전체를 거부한다 (창고 WC-11 A, 구현 IM-623 A) */
    public static void rejectIfAny(List<RowError> errors) {
        if (!errors.isEmpty())
            throw new BusinessException(ErrorCode.EXCEL_ROWS_INVALID, "틀린 줄이 있어 아무것도 저장하지 않았습니다: " + errors.size() + "건", Map.of("errors", errors));
    }

    private static String text(Cell c, DataFormatter fmt) {
        if (c == null) return null;
        String s;
        if (c.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(c)) {
            LocalDateTime t = c.getLocalDateTimeCellValue();
            s = t.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        } else if (c.getCellType() == CellType.FORMULA) throw invalid((c.getRowIndex() + 1) + "번째 줄에 수식이 있습니다. 값으로 바꿔 넣어 주세요.");
        else s = fmt.formatCellValue(c);
        s = s == null ? "" : s.trim();
        return s.isEmpty() ? null : s;
    }

    private static BusinessException invalid(String m) {
        return new BusinessException(ErrorCode.EXCEL_FILE_INVALID, m);
    }
}
