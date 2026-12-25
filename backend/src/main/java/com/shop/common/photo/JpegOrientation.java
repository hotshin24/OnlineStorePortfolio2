package com.shop.common.photo;

/**
 * JPEG의 EXIF 방향 값(1~8)만 읽는다. 휴대폰 사진은 눕힌 채 저장하고 방향을 이 값에 적는데, 새 그림으로 다시 저장하면 값이 사라지므로 먼저 읽어 세운다.
 * 파일이 말하는 길이와 위치를 믿지 않는다: 범위를 벗어나거나 알 수 없으면 1(그대로)이다.
 */
final class JpegOrientation {

    private JpegOrientation() {}

    static int read(byte[] b) {
        int p = 2;   // SOI 다음
        while (p + 4 <= b.length && (b[p] & 0xFF) == 0xFF) {
            int marker = b[p + 1] & 0xFF;
            if (marker == 0xFF) { p++; continue; }
            if (marker == 0xDA || marker == 0xD9) return 1;   // 그림 자료 시작
            int len = u16(b, p + 2, false);
            if (len < 2 || p + 2 + len > b.length) return 1;
            if (marker == 0xE1 && len >= 16 && b[p + 4] == 'E' && b[p + 5] == 'x' && b[p + 6] == 'i' && b[p + 7] == 'f' && b[p + 8] == 0)
                return tiff(b, p + 10, p + 2 + len);
            p += 2 + len;
        }
        return 1;
    }

    private static int tiff(byte[] b, int start, int end) {
        if (start + 8 > end) return 1;
        boolean little = b[start] == 'I' && b[start + 1] == 'I';
        if (!little && !(b[start] == 'M' && b[start + 1] == 'M')) return 1;
        long offset = u32(b, start + 4, little);
        if (offset < 8 || offset > end - start - 2L) return 1;
        int ifd = start + (int) offset, count = u16(b, ifd, little);
        for (int i = 0; i < count; i++) {
            int e = ifd + 2 + i * 12;
            if (e + 12 > end) return 1;
            if (u16(b, e, little) == 0x0112) {
                int v = u16(b, e + 8, little);
                return v >= 1 && v <= 8 ? v : 1;
            }
        }
        return 1;
    }

    private static int u16(byte[] b, int p, boolean little) {
        int x = b[p] & 0xFF, y = b[p + 1] & 0xFF;
        return little ? y << 8 | x : x << 8 | y;
    }

    private static long u32(byte[] b, int p, boolean little) {
        long hi = u16(b, little ? p + 2 : p, little), lo = u16(b, little ? p : p + 2, little);
        return hi << 16 | lo;
    }
}
