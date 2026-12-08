#!/usr/bin/env python3
"""Generate the REST parity cases (parity/cases/rest/*.json) from the recorded program transcripts.

Each case sends a transcript's input through the Kestrel REST API (com.kestrelbank.core.api) and
expects, as the legacy result:
  commarea_out.http_status       the HTTP status the Liberty resource maps that program outcome to
  commarea_out.body              the Liberty JSON for the transcript's COMMAREA output
  commarea_out.program_commarea  the program's recorded COMMAREA output (COBOL success / fail code)
  abend, db_delta, trace         copied from the transcript
The REST input must rebuild exactly the transcript's (copybook-normalised) COMMAREA input; a
transcript the API cannot express is a generator error, not a skipped case.

Also writes the copybook-initialised COMMAREAs the API starts from
(src/kestrel-core-service/src/main/resources/kestrel-api/commareas.json).

Usage: python3 parity/gen_rest_cases.py   (re-run after re-recording transcripts)
"""
import copy
import datetime
import glob
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
sys.path.insert(0, os.path.join(ROOT, 'legacy', 'tools'))
import cobcopy  # noqa: E402
import harness  # noqa: E402

SORTCODE = '987654'
OUT = os.path.join(HERE, 'cases', 'rest')
LAYOUTS = os.path.join(ROOT, 'src', 'kestrel-core-service', 'src', 'main', 'resources', 'kestrel-api',
                       'commareas.json')
FLOWS = {
    'INQCUST': 'REST customer inquiry', 'CRECUST': 'REST create customer', 'UPDCUST': 'REST update customer',
    'DELCUS': 'REST delete customer', 'INQACC': 'REST account inquiry', 'INQACCCU': 'REST customer accounts',
    'CREACC': 'REST create account', 'UPDACC': 'REST update account', 'DELACC': 'REST delete account',
    'DBCRFUN': 'REST debit/credit', 'XFRFUN': 'REST transfer', 'GETSCODE': 'REST sort code',
    'GETCOMPY': 'REST company name',
}


def layout(prog):
    lay = cobcopy.load(harness.COPYBOOK[prog])
    return lay


def normalise(prog, ci):
    lay = layout(prog)
    return cobcopy.decode(lay, bytes(cobcopy.encode(lay, ci)))


def num(v):
    return float(v) if str(v).strip() else 0.0


def iso(ddmmyyyy):
    v = int(num(ddmmyyyy))
    return '%04d-%02d-%02d' % (v % 10000, v // 10000 % 100, v // 1000000)


def iso_from_cobol(ddmmyyyy):
    s = '%08d' % int(num(ddmmyyyy))
    return '%s-%s-%s' % (s[4:], s[2:4], s[:2])


def err(status, msg):
    return status, {'errorMessage': msg}


def account(c, f):
    g = lambda p: c[p[0]][p[1]] if isinstance(p, tuple) else c[p]  # noqa: E731
    return {
        'sortCode': '%06d' % int(num(g(f[0]))), 'id': '%08d' % int(num(g(f[1]))),
        'customerNumber': '%010d' % int(num(c[f[2]])), 'accountType': str(c[f[3]]).strip(),
        'availableBalance': num(c[f[4]]), 'actualBalance': num(c[f[5]]), 'interestRate': num(c[f[6]]),
        'overdraft': int(num(c[f[7]])), 'lastStatementDate': iso(c[f[8]]), 'nextStatementDate': iso(c[f[9]]),
        'dateOpened': iso(c[f[10]]),
    }


def fields(prefix, scode='SCODE', accno='ACCNO', custno='CUSTNO', avail='AVAIL-BAL', actual='ACTUAL-BAL',
           rate='INT-RATE', od='OVERDRAFT'):
    return [prefix + scode, prefix + accno, prefix + custno, prefix + 'ACC-TYPE', prefix + avail,
            prefix + actual, prefix + rate, prefix + od, prefix + 'LAST-STMT-DT', prefix + 'NEXT-STMT-DT',
            prefix + 'OPENED']


ACCOUNT_DETAILS = fields('COMM-')
INQACC = fields('INQACC-')
DELACC = fields('DELACC-')
CREACC = [('COMM-KEY', 'COMM-SORTCODE'), ('COMM-KEY', 'COMM-NUMBER'), 'COMM-CUSTNO', 'COMM-ACC-TYPE',
          'COMM-AVAIL-BAL', 'COMM-ACT-BAL', 'COMM-INT-RT', 'COMM-OVERDR-LIM', 'COMM-LAST-STMT-DT',
          'COMM-NEXT-STMT-DT', 'COMM-OPENED']


def request(prog, ci):
    """(method, path, body, commarea the API builds) for a transcript input; mirrors the API services."""
    c = normalise(prog, {})
    if prog == 'INQCUST':
        c.update({'INQCUST-SCODE': SORTCODE, 'INQCUST-CUSTNO': ci['INQCUST-CUSTNO']})
        return 'GET', '/customer/%d' % ci['INQCUST-CUSTNO'], None, c
    if prog == 'CRECUST':
        body = {'sortCode': SORTCODE, 'customerName': ci['COMM-NAME'], 'customerAddress': ci['COMM-ADDRESS'],
                'dateOfBirth': iso_from_cobol(ci['COMM-DATE-OF-BIRTH'])}
        d = body['dateOfBirth']
        c.update({'COMM-EYECATCHER': 'CUST', 'COMM-NAME': body['customerName'],
                  'COMM-ADDRESS': body['customerAddress'], 'COMM-DATE-OF-BIRTH': int(d[8:] + d[5:7] + d[:4])})
        c['COMM-KEY']['COMM-SORTCODE'] = int(SORTCODE)
        return 'POST', '/customer', body, c
    if prog == 'UPDCUST':
        cust = int(ci['COMM-CUSTNO'])
        body = {'sortCode': SORTCODE, 'customerName': ci['COMM-NAME'], 'customerAddress': ci['COMM-ADDR']}
        c.update({'COMM-EYE': 'CUST', 'COMM-SCODE': SORTCODE, 'COMM-CUSTNO': '%010d' % cust,
                  'COMM-NAME': body['customerName'], 'COMM-ADDR': body['customerAddress']})
        if 'COMM-DOB' in ci:
            body['dateOfBirth'] = iso_from_cobol(ci['COMM-DOB'])
            c['COMM-DOB'] = int(body['dateOfBirth'][8:] + body['dateOfBirth'][5:7] + body['dateOfBirth'][:4])
        if 'COMM-CREDIT-SCORE' in ci:
            body['customerCreditScore'] = c['COMM-CREDIT-SCORE'] = ci['COMM-CREDIT-SCORE']
        return 'PUT', '/customer/%d' % cust, body, c
    if prog == 'DELCUS':
        cust = int(ci['COMM-CUSTNO'])
        c.update({'COMM-EYE': 'CUST', 'COMM-SCODE': SORTCODE, 'COMM-CUSTNO': '%010d' % cust})
        return 'DELETE', '/customer/%d' % cust, None, c
    if prog == 'INQACC':
        c.update({'INQACC-SCODE': int(SORTCODE), 'INQACC-ACCNO': ci['INQACC-ACCNO']})
        return 'GET', '/account/%d' % ci['INQACC-ACCNO'], None, c
    if prog == 'INQACCCU':
        c['CUSTOMER-NUMBER'] = ci['CUSTOMER-NUMBER']
        return 'GET', '/account/retrieveByCustomerNumber/%d' % ci['CUSTOMER-NUMBER'], None, c
    if prog == 'CREACC':
        body = {'sortCode': SORTCODE, 'customerNumber': str(ci['COMM-CUSTNO']), 'accountType': ci['COMM-ACC-TYPE'],
                'interestRate': ci['COMM-INT-RT'], 'overdraft': ci['COMM-OVERDR-LIM'],
                'availableBalance': ci['COMM-AVAIL-BAL'], 'actualBalance': ci['COMM-ACT-BAL']}
        c.update({'COMM-EYECATCHER': 'ACCT', 'COMM-CUSTNO': int(body['customerNumber']),
                  'COMM-ACC-TYPE': body['accountType'], 'COMM-INT-RT': body['interestRate'],
                  'COMM-OVERDR-LIM': body['overdraft'], 'COMM-AVAIL-BAL': body['availableBalance'],
                  'COMM-ACT-BAL': body['actualBalance']})
        c['COMM-KEY']['COMM-SORTCODE'] = int(SORTCODE)
        return 'POST', '/account', body, c
    if prog == 'UPDACC':
        body = {'sortCode': SORTCODE, 'accountType': ci['COMM-ACC-TYPE'], 'interestRate': ci['COMM-INT-RATE'],
                'overdraft': ci['COMM-OVERDRAFT']}
        c.update({'COMM-EYE': 'ACCT', 'COMM-SCODE': SORTCODE, 'COMM-ACCNO': ci['COMM-ACCNO'],
                  'COMM-ACC-TYPE': body['accountType'], 'COMM-INT-RATE': body['interestRate'],
                  'COMM-OVERDRAFT': body['overdraft']})
        for k, f in (('availableBalance', 'COMM-AVAIL-BAL'), ('actualBalance', 'COMM-ACTUAL-BAL')):
            if f in ci:
                body[k] = c[f] = ci[f]
        return 'PUT', '/account/%d' % ci['COMM-ACCNO'], body, c
    if prog == 'DELACC':
        c.update({'DELACC-SCODE': SORTCODE, 'DELACC-ACCNO': ci['DELACC-ACCNO']})
        return 'DELETE', '/account/%d' % ci['DELACC-ACCNO'], None, c
    if prog == 'DBCRFUN':
        acc, amt = int(ci['COMM-ACCNO']), ci['COMM-AMT']
        payment = ci['COMM-ORIGIN']['COMM-FACILTYPE'] == 496
        body = {'amount': -amt if amt < 0 else amt, 'origin': 'PAYMENT' if payment else 'TELLER'}
        c.update({'COMM-ACCNO': '%08d' % acc, 'COMM-AMT': -body['amount'] if amt < 0 else body['amount'],
                  'COMM-SORTC': int(SORTCODE)})
        c['COMM-ORIGIN']['COMM-FACILTYPE'] = 496 if payment else 0
        return 'PUT', '/account/%s/%d' % ('debit' if amt < 0 else 'credit', acc), body, c
    if prog == 'XFRFUN':
        body = {'targetAccount': ci['COMM-TACCNO'], 'amount': ci['COMM-AMT']}
        c.update({'COMM-FACCNO': ci['COMM-FACCNO'], 'COMM-FSCODE': int(SORTCODE), 'COMM-TACCNO': body['targetAccount'],
                  'COMM-TSCODE': int(SORTCODE), 'COMM-AMT': body['amount']})
        return 'PUT', '/account/transfer/%d' % ci['COMM-FACCNO'], body, c
    if prog == 'GETSCODE':
        return 'GET', '/sortCode', None, c
    if prog == 'GETCOMPY':
        return 'GET', '/companyName', None, c
    raise ValueError(prog)


def response(prog, ci, body, out, abend):
    """(HTTP status, JSON body) the API returns for the program's recorded output; mirrors the API services."""
    ok = lambda f: out.get(f) == 'Y'  # noqa: E731
    if prog == 'INQCUST':
        cust = ci['INQCUST-CUSTNO']
        if not ok('INQCUST-INQ-SUCCESS'):
            return err(404, 'Customer %d not found' % cust) if out['INQCUST-INQ-FAIL-CD'] == '1' \
                else err(500, 'Failed to read customer %d' % cust)
        dob, rev = out['INQCUST-DOB'], out['INQCUST-CS-REVIEW-DT']
        return 200, {
            'sortCode': str(out['INQCUST-SCODE']).strip(), 'id': '%010d' % int(num(out['INQCUST-CUSTNO'])),
            'customerName': out['INQCUST-NAME'].strip(), 'customerAddress': out['INQCUST-ADDR'].strip(),
            'dateOfBirth': '%04d-%02d-%02d' % (dob['INQCUST-DOB-YYYY'], dob['INQCUST-DOB-MM'], dob['INQCUST-DOB-DD']),
            'customerCreditScore': str(int(num(out['INQCUST-CREDIT-SCORE']))),
            'customerCreditScoreReviewDate': '%04d-%02d-%02d' % (
                rev['INQCUST-CS-REVIEW-YYYY'], rev['INQCUST-CS-REVIEW-MM'], rev['INQCUST-CS-REVIEW-DD'])}
    if prog == 'CRECUST':
        if not ok('COMM-SUCCESS'):
            title = body['customerName'].strip().split(' ')[0]
            return {'T': err(400, 'Customer title %s is not valid' % title),
                    'Y': err(400, 'Date of Birth is in the future'),
                    'O': err(400, 'Customer is over 150 years old'),
                    'Z': err(400, 'Date of Birth %s is not valid' % body['dateOfBirth'])}.get(
                out['COMM-FAIL-CODE'], err(500, 'Failed to create customer'))
        d = datetime.date.fromisoformat(body['dateOfBirth'])
        return 201, {'id': '%010d' % int(num(out['COMM-KEY']['COMM-NUMBER'])), 'sortCode': SORTCODE,
                     'customerName': body['customerName'], 'customerAddress': body['customerAddress'],
                     'dateOfBirth': '%s %d, %d' % (d.strftime('%b'), d.day, d.year)}
    if prog == 'UPDCUST':
        cust = int(ci['COMM-CUSTNO'])
        if not ok('COMM-UPD-SUCCESS'):
            return {'1': err(404, 'Customer %d not found' % cust),
                    '4': err(400, 'Customer name and address cannot both be blank'),
                    'T': err(400, 'Customer title %s is not valid' % body['customerName'].strip().split(' ')[0])}.get(
                out['COMM-UPD-FAIL-CD'], err(500, 'Failed to update customer %d' % cust))
        return 200, {'id': '%010d' % int(num(out['COMM-CUSTNO'])), 'sortCode': str(out['COMM-SCODE']).strip(),
                     'customerName': out['COMM-NAME'].strip(), 'customerAddress': out['COMM-ADDR'].strip(),
                     'dateOfBirth': iso(out['COMM-DOB'])}
    if prog == 'DELCUS':
        cust = int(ci['COMM-CUSTNO'])
        if not ok('COMM-DEL-SUCCESS'):
            return err(404, 'Customer %d not found' % cust) if out['COMM-DEL-FAIL-CD'] == '1' \
                else err(500, 'Failed to delete customer %d' % cust)
        return 200, {'sortCode': str(out['COMM-SCODE']).strip(), 'id': '%010d' % int(num(out['COMM-CUSTNO'])),
                     'customerName': out['COMM-NAME'].strip(), 'customerAddress': out['COMM-ADDR'].strip(),
                     'dateOfBirth': iso(out['COMM-DOB']),
                     'customerCreditScore': str(int(num(out['COMM-CREDIT-SCORE']))),
                     'customerCreditScoreReviewDate': iso(out['COMM-CS-REVIEW-DATE'])}
    if prog == 'INQACC':
        if not ok('INQACC-SUCCESS'):
            return err(404, 'Account %d not found' % ci['INQACC-ACCNO'])
        return 200, account(out, INQACC)
    if prog == 'INQACCCU':
        cust = ci['CUSTOMER-NUMBER']
        if not ok('COMM-SUCCESS'):
            return err(404, 'Customer number %d cannot be found.' % cust) if out['CUSTOMER-FOUND'] == 'N' \
                else err(500, 'Accounts for customer %d cannot be accessed' % cust)
        n = int(num(out['NUMBER-OF-ACCOUNTS']))
        return 200, {'customerNumber': '%010d' % cust, 'numberOfAccounts': n,
                     'accounts': [account(a, ACCOUNT_DETAILS) for a in out['ACCOUNT-DETAILS'][:n]]}
    if prog == 'CREACC':
        cust = int(body['customerNumber'])
        if not ok('COMM-SUCCESS'):
            return {'1': err(404, 'Customer number %d cannot be found.' % cust),
                    'A': err(400, 'Account type %s is not supported.' % body['accountType']),
                    '8': err(400, 'Customer number %d cannot have more than ten accounts.' % cust)}.get(
                out['COMM-FAIL-CODE'], err(500, 'Failed to create account'))
        return 201, account(out, CREACC)
    if prog == 'UPDACC':
        if not ok('COMM-SUCCESS'):
            return err(400, 'Account type must not be blank') \
                if not body['accountType'].strip() else err(404, 'Failed to read account %d' % ci['COMM-ACCNO'])
        return 200, account(out, ACCOUNT_DETAILS)
    if prog == 'DELACC':
        acc = ci['DELACC-ACCNO']
        if not ok('DELACC-DEL-SUCCESS'):
            return err(404, 'Account %d not found' % acc) if out['DELACC-DEL-FAIL-CD'] == '1' \
                else err(500, 'Failed to delete account %d' % acc)
        return 200, account(out, DELACC)
    if prog == 'DBCRFUN':
        acc, debit = int(ci['COMM-ACCNO']), ci['COMM-AMT'] < 0
        if not ok('COMM-SUCCESS'):
            return {'1': err(404, 'Account %d not found' % acc),
                    '3': err(400, 'Insufficient funds in account %08d' % acc),
                    '4': err(400, 'Payments cannot be made to or from LOAN or MORTGAGE accounts')}.get(
                out['COMM-FAIL-CODE'], err(500, 'Failed to %s account %d' % ('debit' if debit else 'credit', acc)))
        return 200, {'sortCode': SORTCODE, 'id': '%08d' % acc, 'availableBalance': num(out['COMM-AV-BAL']),
                     'actualBalance': num(out['COMM-ACT-BAL']), 'interestRate': RATES['%08d' % acc]}
    if prog == 'XFRFUN':
        frm, to = ci['COMM-FACCNO'], ci['COMM-TACCNO']
        if abend:
            return err(400, 'Source and target accounts must be different') if abend['code'] == 'SAME' \
                else err(500, 'Program XFRFUN abended with code %s' % abend['code'])
        if not ok('COMM-SUCCESS'):
            return {'1': err(404, 'Source account number %d cannot be found.' % frm),
                    '2': err(404, 'Target account number %d cannot be found.' % to),
                    '4': err(400, 'Amount to transfer must be positive')}.get(
                out['COMM-FAIL-CODE'], err(500, 'Failed to transfer from account %d to account %d' % (frm, to)))
        return 200, {'sortCode': SORTCODE, 'id': '%08d' % to, 'availableBalance': num(out['COMM-TAVBAL']),
                     'actualBalance': num(out['COMM-TACTBAL']), 'interestRate': RATES['%08d' % to],
                     'sourceAccount': {'id': '%08d' % frm, 'availableBalance': num(out['COMM-FAVBAL']),
                                       'actualBalance': num(out['COMM-FACTBAL'])}}
    if prog == 'GETSCODE':
        return 200, {'sortCode': out['GETSORTCODEOperation']['SORTCODE'].strip()}
    if prog == 'GETCOMPY':
        return 200, {'companyName': out['GETCompanyOperation']['company-name'].strip()}
    raise ValueError(prog)


# Account interest rates from the canonical seed (DBCRFUN and XFRFUN never change them; Liberty echoes the rate).
RATES = {m.group(1): float(m.group(2)) for m in re.finditer(
    r"INSERT INTO ACCOUNT \(.*?\) VALUES \('ACCT', '\d+', '\d+', '(\d{8})', '[^']*', ([\d.]+),",
    open(os.path.join(ROOT, 'baseline', 'seed', 'seed.sql')).read())}


def main():
    os.makedirs(OUT, exist_ok=True)
    os.makedirs(os.path.dirname(LAYOUTS), exist_ok=True)
    with open(LAYOUTS, 'w', newline='\n') as f:
        json.dump({p: normalise(p, {}) for p in FLOWS}, f, indent=2)
        f.write('\n')
    for old in glob.glob(os.path.join(OUT, '*.json')):
        os.remove(old)
    n = 0
    for prog in FLOWS:
        for path in sorted(glob.glob(os.path.join(ROOT, 'baseline', 'transcripts', prog, '*.json'))):
            t = json.load(open(path))
            ci = t['commarea_in']
            method, url, body, built = request(prog, ci)
            if built != normalise(prog, ci):
                sys.exit('%s: REST request does not rebuild the transcript COMMAREA input:\n%s\n%s'
                         % (path, json.dumps(built), json.dumps(normalise(prog, ci))))
            status, rbody = response(prog, ci, body, t['commarea_out'], t['abend'])
            case = {
                'program': prog, 'flow': FLOWS[prog], 'case': 'rest-' + t['case'],
                'description': 'REST %s %s: %s' % (method, url, t['description']),
                'runtime': 'recorded-transcript', 'mode': 'rest',
                'source_transcript': os.path.relpath(path, ROOT), 'env': t['env'],
                'commarea_in': {'method': method, 'path': url, 'body': body},
                'commarea_out': {'http_status': status, 'body': rbody,
                                 'program_commarea': copy.deepcopy(t['commarea_out'])},
                'abend': t['abend'], 'db_delta': t['db_delta'], 'trace': t['trace'],
            }
            if t.get('setup_sql'):
                case['setup_sql'] = t['setup_sql']
            with open(os.path.join(OUT, '%s-%s.json' % (prog, t['case'])), 'w', newline='\n') as f:
                json.dump(case, f, indent=2)
                f.write('\n')
            n += 1
    print('wrote %d REST parity cases to %s' % (n, os.path.relpath(OUT, ROOT)))


if __name__ == '__main__':
    main()
