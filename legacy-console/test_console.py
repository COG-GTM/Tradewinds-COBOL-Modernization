#!/usr/bin/env python3
"""Legacy console checks (stdlib unittest, no server needed).

1. Every baseline transcript of the console's programs (INQCUST, INQACCCU, INQACC,
   XFRFUN, DBCRFUN) that uses the default env and no setup SQL is replayed through
   the console's own execution path on a freshly reset console database; COMMAREA
   out, abend and DB changes must equal the recorded transcript.
2. The documented demo flow (README) gives the documented balances.

  python3 legacy-console/test_console.py
"""
import glob
import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import server  # noqa: E402

PROGRAMS = ('INQCUST', 'INQACCCU', 'INQACC', 'XFRFUN', 'DBCRFUN')


def transcripts():
    for prog in PROGRAMS:
        for path in sorted(glob.glob(os.path.join(server.ROOT, 'baseline', 'transcripts', prog, '*.json'))):
            t = json.load(open(path))
            if t.get('setup_sql') or t.get('env', {}) != server.harness.DEFAULT_ENV:
                continue
            yield path, t


class ConsoleTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        subprocess.run([os.path.join(server.ROOT, 'legacy', 'ensure-build.sh')], check=True, stdout=sys.stderr)
        cls.tmp = tempfile.mkdtemp(prefix='kestrel-console-')
        server.DB = os.path.join(cls.tmp, 'console.db')

    def test_transcripts_through_console(self):
        cases = list(transcripts())
        self.assertGreater(len(cases), 20)
        for path, t in cases:
            with self.subTest(case=os.path.relpath(path, server.ROOT)):
                server.reset({})
                step = server.run(t['program'], t['commarea_in'], t['flow'])
                self.assertIsNone(step['runtime_stderr'])
                self.assertEqual(step['commarea_out'], t['commarea_out'])
                self.assertEqual(step['abend'], t['abend'])
                expected = {k: v for k, v in t['db_delta'].items() if v['inserted'] or v['updated'] or v['deleted']}
                self.assertEqual(step['db_delta'], expected)
        print('\nconsole transcript replay: %d cases matched' % len(cases))

    def test_demo_flow(self):
        server.reset({})
        cust = server.customer({'customer': '2', 'bms': True})
        self.assertEqual((cust[0]['commarea_out']['INQCUST-CUSTNO'], cust[0]['success']), (2, 'Y'))
        accs = {a['COMM-ACCNO']: a['COMM-ACC-TYPE'] for a in cust[1]['commarea_out']['ACCOUNT-DETAILS']}
        self.assertEqual(accs, {5: 'ISA', 6: 'SAVING', 7: 'CURRENT', 8: 'LOAN'})
        self.assertIn('0000000002', [f['text'] for f in cust[2]['screen']['fields']])
        acc = server.account({'account': '00000007', 'bms': True})
        self.assertEqual(acc[0]['commarea_out']['INQACC-AVAIL-BAL'], 311740.02)
        self.assertIn('+0000311740.02', [f['text'] for f in acc[1]['screen']['fields']])
        steps = server.transfer({'from': '7', 'to': '6', 'amount': '250.00'})
        xfr = steps[2]
        self.assertEqual((xfr['program'], xfr['success']), ('XFRFUN', 'Y'))
        after = {s['commarea_out']['INQACC-ACCNO']: s['commarea_out']['INQACC-AVAIL-BAL'] for s in steps[3:]}
        self.assertEqual(after, {7: 311490.02, 6: 81505.02})
        refused = server.dbcr({'account': '8', 'amount': '100.00', 'origin': 'payment'})[0]
        self.assertEqual((refused['success'], refused['fail_code']), ('N', '4'))
        credit = server.dbcr({'account': '5', 'amount': '100.00'})[0]
        self.assertEqual((credit['success'], credit['commarea_out']['COMM-AV-BAL']), ('Y', 211172.75))
        server.reset({})
        self.assertEqual(server.account({'account': '7'})[0]['commarea_out']['INQACC-AVAIL-BAL'], 311740.02)

    def test_last_customer_selector_lists_its_accounts(self):
        server.reset({})
        cust = server.customer({'customer': '9999999999'})
        self.assertEqual(cust[0]['success'], 'Y')
        self.assertEqual(cust[1]['commarea_out']['CUSTOMER-NUMBER'], cust[0]['commarea_out']['INQCUST-CUSTNO'])
        self.assertEqual(cust[1]['commarea_out']['CUSTOMER-FOUND'], 'Y')

    def test_input_validation(self):
        for fn, body in ((server.customer, {'customer': 'abc'}), (server.account, {'account': '123456789'}),
                         (server.transfer, {'from': '7', 'to': '6', 'amount': '1.234'}),
                         (server.dbcr, {'account': '0', 'amount': '1'})):
            with self.subTest(body=body), self.assertRaises(server.BadRequest):
                fn(body)


if __name__ == '__main__':
    unittest.main(verbosity=1)
