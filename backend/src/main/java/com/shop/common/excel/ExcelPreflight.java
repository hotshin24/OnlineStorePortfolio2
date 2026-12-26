package com.shop.common.excel;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.xml.sax.Attributes;
import org.xml.sax.helpers.DefaultHandler;
import javax.xml.parsers.SAXParserFactory;
import java.io.*;
import java.util.HashSet;
import java.util.Set;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel;

final class ExcelPreflight {
    private static final int ENTRY_BYTES = 8 * 1024 * 1024, TOTAL_BYTES = 32 * 1024 * 1024;
    private static final int RESOURCE_ROWS = 100_000, RESOURCE_CELLS = 200_000;
    private ExcelPreflight() {}

    static void check(byte[] body, int columns, int rows) {
        if (rows < 1 || columns < 1) throw invalid();
        try (var channel = new SeekableInMemoryByteChannel(body);
             var zip = ZipFile.builder().setSeekableByteChannel(channel).get()) {
            var factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            Set<String> names = new HashSet<>();
            int sheets = 0;
            int[] total = {0};
            var entries = zip.getEntries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                if (!zip.canReadEntryData(entry) || entry.getSize() < 0 || entry.getSize() > ENTRY_BYTES) throw invalid();
                String name = entry.getName();
                if (names.size() >= 128 || !names.add(name) || name.length() > 256) throw invalid();
                boolean sheet = name.startsWith("xl/worksheets/") && name.endsWith(".xml");
                if (sheet && ++sheets > 1) throw invalid();
                try (InputStream entryStream = zip.getInputStream(entry)) {
                    InputStream bounded = new FilterInputStream(entryStream) {
                        int count;
                        private void add(int n) {
                            if (n > 0 && ((count += n) > ENTRY_BYTES || (total[0] += n) > TOTAL_BYTES)) throw invalid();
                        }
                        @Override public int read() throws IOException { int v = in.read(); if (v != -1) add(1); return v; }
                        @Override public int read(byte[] b, int off, int len) throws IOException {
                            int n = in.read(b, off, Math.min(len, 8192)); add(n); return n;
                        }
                        @Override public void close() {}
                    };
                    if (name.endsWith(".xml") || name.endsWith(".rels")) {
                        var parser = factory.newSAXParser();
                        parser.parse(bounded, new DefaultHandler() {
                            int elements, rowCount, cells, stringLength, strings, styles;
                            @Override public void startElement(String uri, String local, String q, Attributes a) {
                                if (++elements > 250_000) throw invalid();
                                if (sheet && "row".equals(local)) {
                                    if (++rowCount > RESOURCE_ROWS) throw invalid();
                                    String n = a.getValue("r");
                                    if (n != null && (Long.parseLong(n) < 1 || Long.parseLong(n) > RESOURCE_ROWS)) throw invalid();
                                }
                                if (sheet && "c".equals(local) && ++cells > RESOURCE_CELLS) throw invalid();
                                if ("si".equals(local)) { if (++strings > RESOURCE_CELLS) throw invalid(); stringLength = 0; }
                                if ("xf".equals(local) && ++styles > 256) throw invalid();
                            }
                            @Override public void characters(char[] ch, int start, int length) {
                                stringLength += length;
                                if (name.equals("xl/sharedStrings.xml") && stringLength > 32767) throw invalid();
                            }
                        });
                    }
                    byte[] buffer = new byte[8192];
                    while (bounded.read(buffer) != -1) { /* 항목 끝까지 같은 한도를 적용한다. */ }
                }
            }
            if (sheets != 1 || !names.contains("[Content_Types].xml") || !names.contains("xl/workbook.xml")) throw invalid();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw invalid();
        }
    }
    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.EXCEL_FILE_INVALID, "xlsx 양식 또는 처리 한도를 확인해 주세요.");
    }
}
