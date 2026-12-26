"""원본 JPEG를 보존해 복사하고, 지정 데모 DB만 고치는 SQL을 만든다. DB 접속 없음."""
import argparse
import hashlib
from pathlib import Path


ROWS = ((9180000001, 'bf'), (9180000002, 'coat'), (9180000006, 'outer'))
SOF = {0xC0, 0xC1, 0xC2, 0xC3, 0xC5, 0xC6, 0xC7, 0xC9, 0xCA, 0xCB, 0xCD, 0xCE, 0xCF}


def dimensions(data):
    if not data.startswith(b'\xff\xd8') or not data.endswith(b'\xff\xd9') or len(data) > 10 * 1024 * 1024:
        raise ValueError('자료: 10MB 이하 원본 JPEG 필요 (대체 사진 생성 안 함)')
    pos = 2
    while pos < len(data):
        if data[pos] != 0xFF:
            break
        while pos < len(data) and data[pos] == 0xFF:
            pos += 1
        if pos >= len(data):
            break
        marker = data[pos]
        pos += 1
        if marker in {0xDA, 0xD9}:
            break
        if marker in {0x01, *range(0xD0, 0xD8)}:
            continue
        size = int.from_bytes(data[pos:pos + 2], 'big')
        if size < 2 or pos + size > len(data):
            break
        if marker in SOF and size >= 8:
            height = int.from_bytes(data[pos + 3:pos + 5], 'big')
            width = int.from_bytes(data[pos + 5:pos + 7], 'big')
            if 0 < width <= 99999 and 0 < height <= 99999:
                return width, height
            break
        pos += size
    raise ValueError('자료: JPEG 크기 확인 실패')


def prepare(source, media):
    # 여섯 원본을 모두 확인한 뒤에만 복사를 시작한다. source는 기존 display/home 폴더.
    planned = []
    mapping = {}
    for _, name in ROWS:
        for channel in ('pc', 'mo'):
            filename = f'{name}_{channel}.jpg'
            data = (source / filename).read_bytes()
            width, height = dimensions(data)
            digest = hashlib.sha256(data).hexdigest()[:32]
            path = f'contents/{digest[:2]}/{digest}-{width}x{height}.jpg'
            target = media / path
            if target.exists() and target.read_bytes() != data:
                raise ValueError('자료: 목적지 파일 충돌; 덮어쓰지 않음')
            planned.append((target, data))
            mapping[filename] = path
    for target, data in planned:
        target.parent.mkdir(parents=True, exist_ok=True)
        try:
            with target.open('xb') as handle:
                handle.write(data)
        except FileExistsError:
            if target.read_bytes() != data:
                raise ValueError('자료: 목적지 파일 충돌; 덮어쓰지 않음')
        if target.read_bytes() != data:
            raise ValueError('환경: 복사한 사진 바이트 불일치')
    return mapping


def sql(database, mapping):
    if database not in ('shop_try', 'shop_full'):
        raise ValueError('환경: 지정된 데모 DB만 허용')
    lines = [f'''-- C36-038: 원본 사진 복사 완료 후 생성. mysql --force 사용 금지.
DELIMITER $$
CREATE PROCEDURE c36_038_home_images()
BEGIN
  DECLARE v_id BIGINT DEFAULT NULL;
  DECLARE v_pc VARCHAR(500);
  DECLARE v_mo VARCHAR(500);
  DECLARE v_changed INT DEFAULT 0;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;
  IF DATABASE() IS NULL OR BINARY DATABASE() <> BINARY '{database}'
     OR @c36_038_confirm IS NULL OR BINARY @c36_038_confirm <> BINARY 'C36-038-DEMO-ONLY' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='C36-038: database/confirmation mismatch';
  END IF;
  START TRANSACTION;
  SELECT DISPLAY_PAGE_ID INTO v_id FROM PRM_DISPLAY_PAGE
    WHERE DISPLAY_PAGE_ID=9180000001 AND CREATED_BY='C33-018' FOR UPDATE;
  IF v_id IS NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='C36-038: expected demo page missing';
  END IF;''']
    for row_id, name in ROWS:
        pc, mo = (mapping[f'{name}_{c}.jpg'] for c in ('pc', 'mo'))
        lines.append(f'''  SET v_id=NULL, v_pc=NULL, v_mo=NULL;
  SELECT i.DISPLAY_SECTION_ITEM_ID, i.PC_IMAGE_URL, i.MOBILE_IMAGE_URL INTO v_id,v_pc,v_mo
    FROM PRM_DISPLAY_SECTION_ITEM i JOIN PRM_DISPLAY_SECTION s USING(DISPLAY_SECTION_ID)
    WHERE i.DISPLAY_SECTION_ITEM_ID={row_id} AND i.CREATED_BY='C33-018'
      AND i.SECTION_TYPE_CD='BANNER' AND i.DISPLAY_SECTION_ID=9180000001
      AND s.DISPLAY_PAGE_ID=9180000001 AND s.CREATED_BY='C33-018' FOR UPDATE;
  IF v_id IS NULL OR v_pc IS NULL OR v_mo IS NULL
     OR BINARY v_pc NOT IN ('/display/home/{name}_pc.jpg','{pc}')
     OR BINARY v_mo NOT IN ('/display/home/{name}_mo.jpg','{mo}') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='C36-038: demo image changed or missing';
  END IF;
  UPDATE PRM_DISPLAY_SECTION_ITEM SET PC_IMAGE_URL='{pc}', MOBILE_IMAGE_URL='{mo}'
    WHERE DISPLAY_SECTION_ITEM_ID={row_id};
  SET v_changed=v_changed+ROW_COUNT();''')
    lines.append('''  IF v_changed > 0 THEN
    UPDATE PRM_DISPLAY_PAGE SET ROW_VER=ROW_VER+1 WHERE DISPLAY_PAGE_ID=9180000001;
  END IF;
  COMMIT;
  SELECT DATABASE() AS target_db, v_changed AS changed_rows;
END$$
DELIMITER ;
CALL c36_038_home_images();
DROP PROCEDURE c36_038_home_images;
SELECT DISPLAY_SECTION_ITEM_ID, PC_IMAGE_URL, MOBILE_IMAGE_URL
FROM PRM_DISPLAY_SECTION_ITEM WHERE DISPLAY_SECTION_ITEM_ID IN (9180000001,9180000002,9180000006)
ORDER BY DISPLAY_SECTION_ITEM_ID;
''')
    return '\n'.join(lines)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--database', required=True, choices=['shop_try', 'shop_full'])
    parser.add_argument('--source-home', required=True, type=Path)
    parser.add_argument('--media-root', required=True, type=Path)
    parser.add_argument('--output-sql', required=True, type=Path)
    args = parser.parse_args()
    if args.output_sql.exists():
        parser.error('환경: SQL 결과 파일은 새 경로 필요')
    mapping = prepare(args.source_home, args.media_root)
    with args.output_sql.open('x', encoding='utf-8') as handle:
        handle.write(sql(args.database, mapping))
    print(f'C36-038 준비: {args.database}, 원본 6개 바이트 대조, SQL 생성 (DB 미실행)')


if __name__ == '__main__':
    main()
