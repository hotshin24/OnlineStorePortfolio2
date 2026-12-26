import copy
import contextlib
import io
import unittest
from unittest.mock import patch
import toss_audit as a


class TossAuditTest(unittest.TestCase):
    def setUp(self):
        self.pg = dict(orderId='20261226-ABCDEF001', paymentKey='fixture-key',
                       status='PARTIAL_CANCELED', totalAmount=10000, balanceAmount=7000,
                       cancels=[dict(cancelAmount=3000, cancelStatus='DONE', transactionKey='cancel-1')])
        self.db = dict(payment=[dict(PAYMENT_NO=self.pg['orderId'], PG_TRANSACTION_NO='fixture-key',
                       PG_CD='TOSS_PAYMENTS', REQUEST_AMT=10000, APPROVED_AMT=10000,
                       PG_CANCELED_AMT=3000, PG_BALANCE_AMT=7000, PAYMENT_STATUS_CD='APPROVED')],
                       processing=[dict(PG_ENVIRONMENT_CD='PG_TEST')], orders=[dict(ORDER_ID=1)],
                       refunds=[dict(REFUND_METHOD_CD='PG_CANCEL', PAYMENT_REFUND_PROCESS_STATUS_CD='COMPLETED',
                                     REFUND_AMT=3000, PG_CANCEL_TRANSACTION_NO='cancel-1')],
                       requests=[], stock=[], revenue=[], webhooks=[])

    def test_order_number_resolves_one_approved_payment(self):
        with patch.object(a, 'mysql', return_value=self.pg['orderId'] + '\n') as run:
            self.assertEqual(self.pg['orderId'], a.resolve_order('20261226-ABCDEF'))
        self.assertIn('READ ONLY', run.call_args.args[0])
        self.assertIn('APPROVED_AMT>0', run.call_args.args[0])
        for value in ['', self.pg['orderId'] + '\n' + self.pg['orderId']]:
            with patch.object(a, 'mysql', return_value=value):
                with self.assertRaises(ValueError):
                    a.resolve_order('20261226-ABCDEF')

    def test_public_report_does_not_export_transaction_keys(self):
        report = a.public_report(a.compare(self.pg, self.db))
        serialized = a.json.dumps(report, default=str)
        self.assertNotIn('fixture-key', serialized)
        self.assertNotIn('cancel-1', serialized)
        self.assertTrue(report['matches'])

    def test_approved_and_full_cancel_comparison(self):
        for status, canceled, balance in [('DONE', 0, 10000), ('CANCELED', 10000, 0)]:
            pg, db = copy.deepcopy(self.pg), copy.deepcopy(self.db)
            pg.update(status=status, balanceAmount=balance)
            pg['cancels'] = [] if not canceled else [dict(cancelAmount=canceled, cancelStatus='DONE', transactionKey='cancel-1')]
            db['payment'][0].update(PG_CANCELED_AMT=canceled, PG_BALANCE_AMT=balance)
            db['refunds'] = [] if not canceled else db['refunds']
            if canceled:
                db['refunds'][0]['REFUND_AMT'] = canceled
            self.assertTrue(a.compare(pg, db)['matches'])

    def test_order_cli_prints_safe_report_without_mutation(self):
        output = io.StringIO()
        with patch.object(a.sys, 'argv', ['audit', '20261226-ABCDEF', '--order-no']), \
                patch.object(a, 'resolve_order', return_value=self.pg['orderId']) as resolve, \
                patch.object(a, 'database', return_value=self.db), \
                patch.object(a, 'toss', return_value=self.pg), \
                patch.object(a, 'simulate') as mutate, contextlib.redirect_stdout(output):
            self.assertEqual(0, a.main())
        resolve.assert_called_once_with('20261226-ABCDEF')
        mutate.assert_not_called()
        self.assertTrue(a.json.loads(output.getvalue())['matches'])
        self.assertNotIn('fixture-key', output.getvalue())
        self.assertNotIn('cancel-1', output.getvalue())

    def test_partial_cancel_comparison(self):
        self.assertTrue(a.compare(self.pg, self.db)['matches'])

    def test_each_core_difference_is_reported(self):
        for field in ['REQUEST_AMT', 'APPROVED_AMT', 'PG_CANCELED_AMT', 'PG_BALANCE_AMT', 'PAYMENT_STATUS_CD']:
            db = copy.deepcopy(self.db)
            db['payment'][0][field] = -1
            with self.subTest(field=field):
                self.assertFalse(a.compare(self.pg, db)['matches'])

    def test_discount_amount_is_post_card_discount(self):
        self.pg['discount'] = dict(amount=9500)
        self.pg['easyPay'] = dict(discountAmount=500)
        self.pg['balanceAmount'] = 6000
        self.db['payment'][0]['APPROVED_AMT'] = 9000
        self.db['payment'][0]['PG_BALANCE_AMT'] = 6000
        self.assertTrue(a.compare(self.pg, self.db)['matches'])

    def test_simulation_waits_for_processing_then_requeries(self):
        rows = [dict(PG_TRANSMISSION_ID_VAL='audit-fixture', WEBHOOK_PROCESSING_STATUS_CD='APPLIED')]
        self.db['webhooks'] = rows
        with patch.object(a.uuid, 'uuid4') as uid, patch.object(a, 'http') as send, \
                patch.object(a, 'database', return_value=self.db), \
                patch.object(a, 'toss', return_value=self.pg) as inquiry:
            uid.return_value.hex = 'fixture'
            result = a.simulate(self.pg['orderId'], self.pg, 'https://test.example', 0)
        self.assertTrue(result['matches'])
        self.assertFalse(result['simulation']['realDeliveryVerified'])
        inquiry.assert_called_once_with(self.pg['orderId'])
        self.assertEqual('PAYMENT_STATUS_CHANGED', a.json.loads(send.call_args.args[2])['eventType'])

    def test_missing_processing_and_wrong_environment_stop(self):
        for rows in [[], [dict(PG_ENVIRONMENT_CD='LIVE')]]:
            self.db['processing'] = rows
            with self.assertRaises(ValueError):
                a.validate_db(self.db)

    def test_webhook_uses_document_envelope(self):
        body = a.webhook(self.pg)
        self.assertEqual('PAYMENT_STATUS_CHANGED', body['eventType'])
        self.assertIn('createdAt', body)
        self.assertEqual(self.pg, body['data'])

    def test_simulation_requires_processed_receipt(self):
        with patch.object(a, 'http'), patch.object(a, 'database', return_value=self.db), \
                patch.object(a, 'toss') as inquiry:
            with self.assertRaises(ValueError):
                a.simulate(self.pg['orderId'], self.pg, 'https://test.example', 0)
        inquiry.assert_not_called()

    def test_query_is_read_only_and_scoped(self):
        sql = a.query(self.pg['orderId'])
        self.assertIn('START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY', sql)
        for table in ['ORD_ORDER', 'PAY_PAYMENT_PROCESSING', 'INV_STOCK_COMMITMENT',
                      'PAY_REFUND_REQUEST', 'PAY_PAYMENT_REFUND', 'SCM_SETTLEMENT_REVENUE_LEDGER']:
            self.assertIn(table, sql)
        with self.assertRaises(ValueError):
            a.query('invalid')

    def test_keys_and_urls_checked_before_requests(self):
        with patch.dict(a.os.environ, {'SHOP_TOSS_SECRET_KEY': 'live_sk_fixture'}):
            with self.assertRaises(ValueError):
                a.toss(self.pg['orderId'])
        for url in ['http://example.com', 'https://user:pass@example.com', 'https://example.com?secret=x']:
            with self.assertRaises(ValueError):
                a.receiver(url)

    def test_refund_difference_is_reported(self):
        self.db['refunds'][0]['REFUND_AMT'] = 2000
        self.assertFalse(a.compare(self.pg, self.db)['matches'])

    def test_unprocessed_receipt_is_not_success(self):
        self.assertFalse(a.processed([dict(WEBHOOK_PROCESSING_STATUS_CD='RECEIVED')]))
        self.assertTrue(a.processed([dict(WEBHOOK_PROCESSING_STATUS_CD='IGNORED',
                                        WEBHOOK_PROCESSING_REASON_CD='ALREADY_APPLIED')]))
        self.assertFalse(a.processed([dict(WEBHOOK_PROCESSING_STATUS_CD='NEEDS_REVIEW')]))


if __name__ == '__main__':
    unittest.main()
