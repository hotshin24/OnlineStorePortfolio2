import tempfile
import unittest
from pathlib import Path

from prepare import ROWS, dimensions, prepare, sql


def jpeg(width=1200, height=600):
    # 크기 헤더 시험 자료. 실제 화상 디코딩 성공을 뜻하지 않는다.
    return (b'\xff\xd8\xff\xc0\x00\x0b\x08' + height.to_bytes(2, 'big')
            + width.to_bytes(2, 'big') + b'\x01\x01\x11\x00\xff\xd9')


class PrepareTest(unittest.TestCase):
    def fixture(self, root):
        source = root / 'home'
        source.mkdir()
        for index, (_, name) in enumerate(ROWS):
            for channel in ('pc', 'mo'):
                (source / f'{name}_{channel}.jpg').write_bytes(jpeg(1200 + index, 600))
        return source, root / 'media'

    def test_dimensions_and_rejections(self):
        self.assertEqual(dimensions(jpeg()), (1200, 600))
        for data in (b'not jpeg', jpeg(0), jpeg()[:-2], b'\xff\xd8\xff\xc0\xff\xff\xff\xd9'):
            with self.assertRaises(ValueError):
                dimensions(data)

    def test_copy_preserves_bytes_and_is_repeatable(self):
        with tempfile.TemporaryDirectory() as folder:
            source, media = self.fixture(Path(folder))
            mapping = prepare(source, media)
            self.assertEqual(len(mapping), 6)
            self.assertEqual(mapping, prepare(source, media))
            for filename, path in mapping.items():
                self.assertRegex(path, r'^contents/[0-9a-f]{2}/[0-9a-f]{32}-\d+x\d+\.jpg$')
                self.assertEqual((source / filename).read_bytes(), (media / path).read_bytes())

    def test_missing_last_source_does_not_start_copy(self):
        with tempfile.TemporaryDirectory() as folder:
            source, media = self.fixture(Path(folder))
            (source / 'outer_mo.jpg').rename(source / 'absent.jpg')
            with self.assertRaises(FileNotFoundError):
                prepare(source, media)
            self.assertFalse(media.exists())

    def test_conflict_is_not_overwritten(self):
        with tempfile.TemporaryDirectory() as folder:
            source, media = self.fixture(Path(folder))
            mapping = prepare(source, media)
            target = media / mapping['bf_pc.jpg']
            target.write_bytes(b'existing different bytes')
            with self.assertRaises(ValueError):
                prepare(source, media)
            self.assertEqual(target.read_bytes(), b'existing different bytes')

    def test_two_database_guards_and_three_updates(self):
        with tempfile.TemporaryDirectory() as folder:
            source, media = self.fixture(Path(folder))
            mapping = prepare(source, media)
            for database in ('shop_try', 'shop_full'):
                statement = sql(database, mapping)
                self.assertIn(f"BINARY DATABASE() <> BINARY '{database}'", statement)
                self.assertIn('ROLLBACK; RESIGNAL;', statement)
                self.assertEqual(statement.count('UPDATE PRM_DISPLAY_SECTION_ITEM SET'), 3)
                self.assertIn('IF v_changed > 0', statement)
            with self.assertRaises(ValueError):
                sql('production', mapping)


if __name__ == '__main__':
    unittest.main()
