import unittest
from unittest.mock import patch
from prepare import Api, NoRedirect, gate, member, order
from ledger_fixture import sql


class PreparationTests(unittest.TestCase):
    def env(self):
        return dict(PREP_BASE_URL='http://127.0.0.1:8401', PREP_ISOLATED_DB='YES', PREP_EXTERNAL_BLOCKED='YES',
            PREP_DB_RESTORE_POINT='db-snapshot', PREP_FILES_RESTORE_POINT='files-snapshot', PREP_SERVER_COMMIT='synthetic',
            PREP_MEMBER_PASSWORD='synthetic', PREP_SKU_ID='1', PREP_INQUIRY_TYPE='synthetic')

    def test_gate(self):
        self.assertEqual(gate(self.env()), 'http://127.0.0.1:8401')
        for url in ['https://example.com', 'http://localhost:8400', 'http://user@localhost:8401',
                    'http://localhost:8401/api', 'http://localhost:8401?x=y']:
            with self.subTest(url=url), self.assertRaises(RuntimeError):
                gate(dict(self.env(), PREP_BASE_URL=url))

    def test_missing_restore(self):
        for key in self.env():
            env = self.env()
            del env[key]
            with self.subTest(key=key), self.assertRaises((KeyError, RuntimeError)):
                gate(env)

    def test_no_redirect(self):
        with self.assertRaises(RuntimeError):
            NoRedirect().redirect_request(None, None, None, None, None, None)

    def test_path_rejected_before_network(self):
        api = Api('http://localhost:8401')
        with patch.object(api.client, 'open') as network:
            for path in ['//example.com/api', '/api/../etc', '/api/x?y=z']:
                with self.assertRaises(RuntimeError):
                    api.call('GET', path)
            network.assert_not_called()

    def test_signup_preserves_consents(self):
        class Fake:
            token = None
            def __init__(self):
                self.calls = []
            def call(self, method, path, body=None):
                self.calls.append((path, body))
                if path.endswith('identity-verifications'): return {'transactionNo': 't'}
                if path.endswith('signup'): return {'memberNo': 'M1'}
                if path.endswith('login'): return {'accessToken': 'synthetic'}
        fake = Fake()
        result = member(fake, 'synthetic')
        self.assertEqual(result['memberNo'], 'M1')
        consents = next(b['consents'] for p, b in fake.calls if p.endswith('signup'))
        self.assertEqual(len(consents), 12)
        self.assertEqual(sum(x['agreed'] for x in consents), 3)
        self.assertNotIn('token', result)

    def test_payment_amount_and_cancel(self):
        class Fake:
            def __init__(self): self.calls = []
            def call(self, method, path, body=None):
                self.calls.append((path, body))
                if path.endswith('/quote'): return {'paymentAmt': 1234, 'appliedTermsVer': 'v'}
                if path == '/api/members/orders': return {'orderNo': 'O1'}
                if path.endswith('/payments'): return {'paymentNo': 'P1', 'requestAmt': 1234}
        fake = Fake()
        self.assertTrue(order(fake, 1, True)['cancelRequested'])
        confirm = next(b for p, b in fake.calls if p.endswith('/confirm'))
        self.assertEqual(confirm['amount'], 1234)
        self.assertTrue(fake.calls[-1][0].endswith('/cancel'))

    def test_ledger_validation(self):
        m = {'runId': 'a'*32, 'members': [{'memberNo': 'M1'}, {'memberNo': 'M2'}]}
        text = sql(m, 1, 2)
        self.assertEqual(text.count('INSERT INTO'), 4)
        self.assertNotIn('FOREIGN_KEY_CHECKS', text)
        with self.assertRaises(ValueError): sql(m, 1, 1)
        m['members'][0]['memberNo'] = "x';"
        with self.assertRaises(ValueError): sql(m, 1, 2)


if __name__ == '__main__':
    unittest.main()
