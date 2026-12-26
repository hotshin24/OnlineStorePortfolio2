"""작업 계정 권한 목록이 현재 프로시저 정의와 일치하는지 확인한다."""
import unittest
from pathlib import Path
import priv


class JobGrantsTest(unittest.TestCase):
    def test_current_procedures_have_required_grants(self):
        required = dict(priv.grants())
        saved = dict(line.split('\t') for line in
                     (Path(priv.MIG).parent / 'accounts/job_grants.tsv').read_text().splitlines()
                     if line and not line.startswith('#'))
        for table, rights in required.items():
            self.assertEqual(set(rights.split(', ')), set(saved.get(table, '').split(', ')), table)

    def test_multiline_partition_targets(self):
        grants = dict(priv.grants())
        self.assertEqual(grants['SYS_SEARCH_KEYWORD_LOG'], 'SELECT, INSERT, CREATE, ALTER, DROP')


if __name__ == '__main__':
    unittest.main()
