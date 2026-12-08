#!/usr/bin/env python3
"""Kestrel Bank - Legacy Core (COBOL / CICS) console.

Every request runs the unmodified COBOL programs (src/base/cobol_src) through the
GnuCOBOL legacy harness (legacy/tools/harness.py run_case, persistent-DB mode)
against one SQLite database seeded from baseline/seed/seed.sql.

  python3 legacy-console/server.py [--port 8090] [--db legacy-console/data/kestrel-legacy.db]
"""
import argparse
import ipaddress
import json
import os
import re
import sys
import tempfile
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
sys.path.insert(0, os.path.join(ROOT, 'legacy', 'tools'))
import bms2cpy  # noqa: E402
import harness  # noqa: E402

SORTCODE = 987654
STATIC = os.path.join(HERE, 'static')
BMS_DIR = os.path.join(ROOT, 'src', 'base', 'bms_src')
LOCK = threading.Lock()
DB = None

SUCCESS_FIELD = {'INQCUST': ('INQCUST-INQ-SUCCESS', 'INQCUST-INQ-FAIL-CD'),
                 'INQACCCU': ('COMM-SUCCESS', 'COMM-FAIL-CODE'),
                 'INQACC': ('INQACC-SUCCESS', None),
                 'XFRFUN': ('COMM-SUCCESS', 'COMM-FAIL-CODE'),
                 'DBCRFUN': ('COMM-SUCCESS', 'COMM-FAIL-CODE')}
MAX_BODY = 64 * 1024
TRANSID = {'BNK1DCS': 'ODCS', 'BNK1DAC': 'ODAC'}


class BadRequest(Exception):
    pass


def number(body, key, digits, allow_zero=False):
    v = str(body.get(key, '')).strip()
    if not re.fullmatch(r'\d{1,%d}' % digits, v) or (int(v) == 0 and not allow_zero):
        raise BadRequest('%s must be 1-%d digits' % (key, digits))
    return int(v)


def amount(body, key):
    v = str(body.get(key, '')).strip()
    if not re.fullmatch(r'[+-]?\d{1,10}(\.\d{1,2})?', v):
        raise BadRequest('%s must be a signed amount with up to 10 integer digits and 2 decimals' % key)
    return float(v)


def run(program, commarea_in, flow, mode='link', transid=None):
    case = {'program': program, 'flow': flow, 'case': 'console', 'description': 'legacy console',
            'mode': mode, 'commarea_in': commarea_in}
    if transid:
        case['transid'] = transid
    t = harness.run_case(case, db=DB)
    step = {'program': program, 'mode': mode, 'commarea_in': commarea_in, 'commarea_out': t['commarea_out'],
            'abend': t['abend'], 'db_delta': {k: v for k, v in t['db_delta'].items()
                                              if v['inserted'] or v['updated'] or v['deleted']},
            'trace': t['trace'], 'env': t['env'], 'runtime_stderr': t.get('runtime_stderr'), 'transid': transid}
    if mode == 'link':
        ok_key, fail_key = SUCCESS_FIELD[program]
        step['success'] = t['commarea_out'].get(ok_key)
        step['fail_code'] = t['commarea_out'].get(fail_key) if fail_key else None
        step['success_field'], step['fail_field'] = ok_key, fail_key
        raw = harness.cobcopy.encode(harness.cobcopy.load(harness.COPYBOOK[program]), t['commarea_out'])
        step['commarea_raw'] = ''.join(chr(b) if 32 <= b < 127 else '\\x%02x' % b for b in raw)
    else:
        step['screen'] = render_screen(t['commarea_out']['screen'])
    return step


_MAPS = {}


def bms_map(mapset, mapname):
    key = (mapset, mapname)
    if key not in _MAPS:
        fields, cur = [], None
        for st in bms2cpy.statements(os.path.join(BMS_DIR, mapset + '.bms')):
            m = re.match(r'^(\S*)\s+(DFHMSD|DFHMDI|DFHMDF)\s*(.*)$', st)
            if not m:
                continue
            if m.group(2) == 'DFHMDI':
                cur = m.group(1)
            elif m.group(2) == 'DFHMDF' and cur == mapname:
                ops = bms2cpy.parse_ops(m.group(3))
                pos = re.match(r'\((\d+),(\d+)\)', ops.get('POS', ''))
                if not pos:
                    continue
                init = ops.get('INITIAL', '')
                if init.startswith("'") and init.endswith("'"):
                    init = init[1:-1].replace("''", "'")
                fields.append({'name': m.group(1) or None, 'row': int(pos.group(1)), 'col': int(pos.group(2)),
                               'len': int(ops.get('LENGTH', '1')), 'initial': init,
                               'color': ops.get('COLOR', 'GREEN').upper(),
                               'attrb': ops.get('ATTRB', '').strip('()').upper()})
        _MAPS[key] = fields
    return _MAPS[key]


def render_screen(events):
    """24x80 screen: the BMS map's constants plus the FIELD values the program sent."""
    send = next((e for e in events if e[0] == 'SEND_MAP'), None)
    if not send:
        return None
    values = {e[1]: e[2] for e in events if e[0] == 'FIELD'}
    fields = []
    for f in bms_map(send[2], send[1]):
        text = values.get(f['name'], f['initial']) if f['name'] else f['initial']
        fields.append({'name': f['name'], 'row': f['row'], 'col': f['col'] + 1, 'len': f['len'],
                       'text': (text or '')[:f['len']], 'color': f['color'],
                       'input': 'PROT' not in f['attrb'] and 'ASKIP' not in f['attrb']})
    return {'map': send[1], 'mapset': send[2], 'fields': fields}


def customer(body):
    custno = number(body, 'customer', 10, allow_zero=True)
    steps = [run('INQCUST', {'INQCUST-SCODE': str(SORTCODE), 'INQCUST-CUSTNO': custno}, 'customer-lookup')]
    found = steps[0]['commarea_out'].get('INQCUST-CUSTNO') if steps[0]['success'] == 'Y' else None
    steps.append(run('INQACCCU', {'CUSTOMER-NUMBER': found or custno}, 'customer-accounts'))
    if body.get('bms'):
        steps.append(run('BNK1DCS', {'aid': 'ENTER', 'commarea': 'X', 'map_fields': {'CUSTNO': '%010d' % custno}},
                         'customer-screen', mode='term', transid=TRANSID['BNK1DCS']))
    return steps


def account(body):
    accno = number(body, 'account', 8)
    steps = [run('INQACC', {'INQACC-SCODE': SORTCODE, 'INQACC-ACCNO': accno}, 'account-view')]
    if body.get('bms'):
        steps.append(run('BNK1DAC', {'aid': 'ENTER', 'commarea': 'X', 'map_fields': {'ACCNO': '%08d' % accno}},
                         'account-screen', mode='term', transid=TRANSID['BNK1DAC']))
    return steps


def transfer(body):
    frm, to = number(body, 'from', 8), number(body, 'to', 8)
    amt = amount(body, 'amount')
    inq = [{'INQACC-SCODE': SORTCODE, 'INQACC-ACCNO': a} for a in (frm, to)]
    steps = [dict(run('INQACC', c, 'balance-before'), label='before') for c in inq]
    steps.append(run('XFRFUN', {'COMM-FACCNO': frm, 'COMM-FSCODE': SORTCODE, 'COMM-TACCNO': to,
                                'COMM-TSCODE': SORTCODE, 'COMM-AMT': amt}, 'transfer'))
    steps += [dict(run('INQACC', c, 'balance-after'), label='after') for c in inq]
    return steps


def dbcr(body):
    accno = number(body, 'account', 8)
    amt = amount(body, 'amount')
    facil = 496 if body.get('origin') == 'payment' else 0
    return [run('DBCRFUN', {'COMM-ACCNO': '%08d' % accno, 'COMM-AMT': amt, 'COMM-SORTC': SORTCODE,
                            'COMM-ORIGIN': {'COMM-FACILTYPE': facil}}, 'debit-credit')]


def reset(_body):
    fd, part = tempfile.mkstemp(dir=os.path.dirname(DB), suffix='.tmp')
    os.close(fd)
    harness.fresh_db(part)
    os.replace(part, DB)
    return []


ACTIONS = {'customer': customer, 'account': account, 'transfer': transfer, 'dbcr': dbcr, 'reset': reset}


def status():
    import sqlite3
    db = sqlite3.connect(DB)
    try:
        counts = {t: db.execute('SELECT COUNT(*) FROM %s' % t).fetchone()[0]
                  for t in ('CUSTOMER', 'ACCOUNT', 'PROCTRAN')}
    finally:
        db.close()
    return {'db': os.path.relpath(DB, ROOT), 'counts': counts, 'env': harness.DEFAULT_ENV,
            'sortcode': SORTCODE}


class Handler(BaseHTTPRequestHandler):
    timeout = 30
    def _send(self, code, body, ctype='application/json'):
        data = body if isinstance(body, bytes) else json.dumps(body).encode()
        self.send_response(code)
        self.send_header('Content-Type', ctype)
        self.send_header('Content-Length', str(len(data)))
        self.send_header('Cache-Control', 'no-store')
        self.send_header('X-Frame-Options', 'DENY')
        self.end_headers()
        self.wfile.write(data)

    def _host_allowed(self):
        host = (self.headers.get('Host') or '').rsplit(':', 1)[0].strip('[]').lower()
        return not ipaddress.ip_address(self.server.server_address[0]).is_loopback or host in ('localhost', '127.0.0.1', '::1')

    def do_GET(self):
        path = self.path.split('?')[0]
        if path.startswith('/api/') and not self._host_allowed():
            return self._send(403, {'errorMessage': 'Host not allowed'})
        if path == '/api/status':
            with LOCK:
                return self._send(200, status())
        files = {'/': ('index.html', 'text/html; charset=utf-8'),
                 '/console.js': ('console.js', 'text/javascript; charset=utf-8'),
                 '/console.css': ('console.css', 'text/css; charset=utf-8')}
        if path not in files:
            return self._send(404, {'errorMessage': 'not found'})
        name, ctype = files[path]
        with open(os.path.join(STATIC, name), 'rb') as f:
            self._send(200, f.read(), ctype)

    def do_POST(self):
        name = self.path.split('?')[0].rsplit('/', 1)[-1]
        if not self.path.startswith('/api/') or name not in ACTIONS:
            return self._send(404, {'errorMessage': 'not found'})
        if not self._host_allowed():
            return self._send(403, {'errorMessage': 'Host not allowed'})
        if (self.headers.get('Content-Type') or '').split(';')[0].strip() != 'application/json':
            return self._send(415, {'errorMessage': 'Content-Type must be application/json'})
        length = int(self.headers.get('Content-Length') or 0)
        if not 0 <= length <= MAX_BODY:
            return self._send(413, {'errorMessage': 'request body too large'})
        try:
            body = json.loads(self.rfile.read(length) or b'{}')
            if not isinstance(body, dict):
                raise BadRequest('request body must be a JSON object')
            with LOCK:
                steps = ACTIONS[name](body)
                st = status()
        except (BadRequest, ValueError) as e:
            return self._send(400, {'errorMessage': str(e)})
        except Exception as e:  # e.g. harness subprocess timeout: answer instead of dropping the connection
            return self._send(500, {'errorMessage': '%s: %s' % (type(e).__name__, e)})
        self._send(200, {'action': name, 'steps': steps, 'status': st})

    def log_message(self, fmt, *args):
        sys.stderr.write('[legacy-console] %s\n' % (fmt % args).encode('unicode_escape').decode('ascii'))


def main():
    global DB
    ap = argparse.ArgumentParser()
    ap.add_argument('--host', default=os.environ.get('HOST', '127.0.0.1'))
    ap.add_argument('--port', type=int, default=int(os.environ.get('PORT', '8090')))
    ap.add_argument('--db', default=os.environ.get('LEGACY_CONSOLE_DB', os.path.join(HERE, 'data', 'kestrel-legacy.db')))
    ap.add_argument('--reset', action='store_true', help='re-seed the database before starting')
    a = ap.parse_args()
    DB = os.path.abspath(a.db)
    os.makedirs(os.path.dirname(DB), exist_ok=True)
    if a.reset or not os.path.exists(DB):
        reset({})
    print('Kestrel Bank - Legacy Core console on http://%s:%d (db %s)' % (a.host, a.port, DB), flush=True)
    ThreadingHTTPServer((a.host, a.port), Handler).serve_forever()


if __name__ == '__main__':
    main()
