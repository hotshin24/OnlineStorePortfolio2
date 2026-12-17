package com.shop.admin.query;

import com.shop.admin.query.AdminExcelExporter.Col;
import org.apache.poi.poifs.crypt.*;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Map;

/**
 * 열 때 암호를 묻는 xlsx (구현 IM-692 A): Office 표준 Agile 암호화, AES-256 + SHA-512.
 * 스트리밍 쓰기(SXSSF)는 암호화 전 내용을 서버 임시 파일로 쓰므로 쓰지 않고 메모리에서만 만든다(10,000행까지라 충분).
 */
final class EncryptedExcel {

    private EncryptedExcel() {}

    static byte[] write(String sheetName, List<Col> cols, List<Map<String, Object>> rows, String password) {
        try (XSSFWorkbook wb = new XSSFWorkbook(); POIFSFileSystem fs = new POIFSFileSystem(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XSSFSheet sh = wb.createSheet(sheetName);
            Row h = sh.createRow(0);
            for (int i = 0; i < cols.size(); i++) h.createCell(i).setCellValue(cols.get(i).title());
            int n = 1;
            for (Map<String, Object> r : rows) {
                Row x = sh.createRow(n++);
                for (int i = 0; i < cols.size(); i++) {
                    Object v = r.get(cols.get(i).key());
                    if (v instanceof Number num) x.createCell(i).setCellValue(num.doubleValue());
                    else if (v != null) x.createCell(i).setCellValue(v.toString());
                }
            }
            EncryptionInfo info = new EncryptionInfo(EncryptionMode.agile, CipherAlgorithm.aes256, HashAlgorithm.sha512, 256, 16, ChainingMode.cbc);
            Encryptor enc = info.getEncryptor();
            enc.confirmPassword(password);
            try (OutputStream os = enc.getDataStream(fs)) {
                wb.write(os);
            }
            fs.writeFilesystem(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("엑셀 암호화 실패", e);
        }
    }
}
