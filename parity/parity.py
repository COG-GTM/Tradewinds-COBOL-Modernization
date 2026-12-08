#!/usr/bin/env python3
"""Kestrel Bank parity harness (called by run-parity.sh).

For every case it (a) replays the legacy COBOL through the GnuCOBOL harness, (b) runs
the same COMMAREA input and setup through the Java seam on freshly seeded H2 and/or
PostgreSQL databases, (c) compares commarea_out, abend, db_delta and trace field by
field (missing fields are differences) and (d) writes parity/results/*.json and
parity/report/fsdemo4-parity-report.html.

Case sources: every legacy transcript in baseline/transcripts (modes "link" and
"term", replayed live) plus any parity/cases/<kind>/*.json in the same format; cases
whose mode the legacy harness cannot run (e.g. "rest") use the outputs recorded in the
case file as the legacy result. The Java side dispatches by mode to a
ParityCaseExecutor bean; a mode or program without one is NOT-PORTED.
"""
import argparse
import datetime
import glob
import html
import json
import os
import shutil
import sqlite3
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
sys.path.insert(0, os.path.join(ROOT, 'legacy', 'tools'))
import cobcopy  # noqa: E402
import harness  # noqa: E402

SERVICE = os.path.join(ROOT, 'src', 'kestrel-core-service')
RESULTS = os.path.join(HERE, 'results')
REPORT = os.path.join(HERE, 'report', 'fsdemo4-parity-report.html')
COMPARED = ('commarea_out', 'abend', 'db_delta', 'trace')
LEGACY_MODES = ('link', 'term')
STATUSES = ('MATCH', 'DIFF', 'NOT_PORTED', 'ERROR')
DB_LABEL = {'h2': 'H2', 'postgres': 'PostgreSQL'}
PARITY_SCHEMA = {'h2': 'KESTREL_PARITY', 'postgres': 'kestrel_parity'}  # each database's unquoted case
PARITY_URL = {
    'h2': lambda: 'jdbc:h2:mem:kestrel_parity;DB_CLOSE_DELAY=-1;INIT=CREATE SCHEMA IF NOT EXISTS %s\\;SET SCHEMA %s'
                  % (PARITY_SCHEMA['h2'], PARITY_SCHEMA['h2']),
    'postgres': lambda: '%s%scurrentSchema=%s' % (
        os.environ.get('KESTREL_PARITY_PG_URL', 'jdbc:postgresql://localhost:5434/kestrel'),
        '&' if '?' in os.environ.get('KESTREL_PARITY_PG_URL', '') else '?', PARITY_SCHEMA['postgres']),
}


def load_cases(program):
    files = sorted(glob.glob(os.path.join(ROOT, 'baseline', 'transcripts', '*', '*.json')))
    files += sorted(glob.glob(os.path.join(HERE, 'cases', '*', '*.json')))
    cases = []
    for f in files:
        t = json.load(open(f))
        if program and t['program'] != program.upper():
            continue
        t['id'] = os.path.relpath(f, ROOT)
        cases.append(t)
    return cases


def legacy_result(t):
    """Legacy outputs for a case: live harness replay, which must still match the recording."""
    if t.get('mode', 'link') not in LEGACY_MODES:
        return {k: t.get(k) for k in COMPARED}, None
    try:
        act = harness.run_case(t)
    except Exception as e:  # noqa: BLE001 - any harness failure is a runner error
        return None, 'legacy harness failed: %r' % e
    drift = []
    for k in harness.COMPARED:
        drift += harness.diff(t.get(k), act.get(k), k)
    if act.get('runtime_stderr'):
        return None, 'legacy run failed: ' + act['runtime_stderr'][-500:]
    if drift:
        return None, 'legacy replay no longer matches the recorded transcript: ' + '; '.join(drift[:5])
    return {k: act.get(k) for k in COMPARED}, None


def sql_literal(v):
    if v is None:
        return 'NULL'
    if isinstance(v, (int, float)):
        return repr(v)
    return "'" + str(v).replace("'", "''") + "'"


def sql_condition(col, v):
    return '%s IS NULL' % col if v is None else '%s = %s' % (col, sql_literal(v))


def portable_setup(stmts):
    """Turn (SQLite-dialect) setup_sql into plain DML by applying it to a scratch copy of
    the seed and emitting the resulting row changes, so H2 and PostgreSQL get the same data."""
    if not stmts:
        return []
    work = tempfile.mkdtemp(prefix='kestrel-setup-')
    try:
        db = os.path.join(work, 'setup.db')
        harness.fresh_db(db)
        before = harness.snapshot(db)
        con = sqlite3.connect(db)
        for s in stmts:
            con.executescript(s)
        con.commit()
        con.close()
        d = harness.delta(before, harness.snapshot(db))
    finally:
        shutil.rmtree(work, ignore_errors=True)
    out = []
    for table, key in harness.TABLES.items():
        for r in d[table]['deleted']:
            cols = key or list(r)
            out.append('DELETE FROM %s WHERE %s' % (table, ' AND '.join(sql_condition(c, r[c]) for c in cols)))
        for u in d[table]['updated']:
            sets = ', '.join('%s = %s' % (c, sql_literal(v[1])) for c, v in u['changes'].items())
            where = ' AND '.join(sql_condition(c, v) for c, v in u['key'].items())
            out.append('UPDATE %s SET %s WHERE %s' % (table, sets, where))
        for r in d[table]['inserted']:
            out.append('INSERT INTO %s (%s) VALUES (%s)' % (table, ', '.join(r), ', '.join(sql_literal(v) for v in r.values())))
    return out


def java_case(t):
    mode = t.get('mode', 'link')
    ci = t.get('commarea_in', {})
    if mode == 'link' and t['program'] in harness.COPYBOOK:
        layout = cobcopy.load(harness.COPYBOOK[t['program']])
        ci = cobcopy.decode(layout, bytes(cobcopy.encode(layout, ci)))
    env = dict(harness.DEFAULT_ENV)
    env.update(t.get('env', {}))
    return {'id': t['id'], 'program': t['program'], 'mode': mode, 'transid': t.get('transid', 'CBSA'), 'env': env,
            'setup_sql': portable_setup(t.get('setup_sql', [])), 'commarea_in': ci}


def run_java(db, cases):
    jars = [j for j in glob.glob(os.path.join(SERVICE, 'target', 'kestrel-core-service*.jar'))
            if not j.endswith('-plain.jar')]
    if not jars:
        return None, 'service jar not built (run parity/run-parity.sh)'
    java = os.path.join(os.environ.get('KESTREL_JAVA_HOME', os.environ.get('JAVA_HOME', '/usr')), 'bin', 'java')
    work = tempfile.mkdtemp(prefix='kestrel-parity-')
    try:
        cin, cout = os.path.join(work, 'cases.json'), os.path.join(work, 'out.json')
        json.dump(cases, open(cin, 'w'))
        # Never the service's own database (KESTREL_DB_URL): parity cleans its schema.
        url = PARITY_URL[db]()
        p = subprocess.run([java, '-jar', jars[0], '--spring.profiles.active=' + db,
                            '--spring.flyway.schemas=' + PARITY_SCHEMA[db], '--spring.flyway.default-schema=' + PARITY_SCHEMA[db],
                            '--spring.main.web-application-type=none', '--spring.main.banner-mode=off',
                            '--spring.flyway.clean-disabled=false', '--logging.level.root=WARN',
                            '--kestrel.parity.cases=' + cin, '--kestrel.parity.out=' + cout],
                           env={**{k: v for k, v in os.environ.items() if k != 'SPRING_APPLICATION_JSON'}, 'SPRING_DATASOURCE_URL': url}, capture_output=True, text=True, timeout=1800)
        if p.returncode != 0 or not os.path.exists(cout):
            return None, 'Java parity runner failed (exit %d): %s' % (p.returncode, (p.stderr + p.stdout).strip()[-1500:])
        return json.load(open(cout)), None
    finally:
        shutil.rmtree(work, ignore_errors=True)


def norm_snapshot(snap):
    return {t: [{c: harness.norm(v) for c, v in r.items()} for r in rows] for t, rows in snap.items()}


def compare(legacy, legacy_err, java_out, java_err, case_id):
    if legacy_err or java_err:
        return {'status': 'ERROR', 'error': legacy_err or java_err}
    r = java_out['results'].get(case_id)
    if r is None:
        return {'status': 'ERROR', 'error': 'case missing from Java runner output'}
    if r['status'] in ('NOT_PORTED', 'ERROR'):
        return {'status': r['status'], 'error': r.get('error')}
    missing = [k for k in ('commarea_out', 'abend', 'events', 'before', 'after') if k not in r]
    if missing:
        return {'status': 'DIFF', 'diffs': ['Java result is missing %s' % k for k in missing]}
    act = {'commarea_out': r.get('commarea_out'), 'abend': r.get('abend'),
           'db_delta': harness.delta(norm_snapshot(r['before']), norm_snapshot(r['after'])),
           'trace': [e for e in r.get('events', []) if e[0] in harness.TRACE_EVENTS]}
    diffs = []
    for k in COMPARED:
        diffs += harness.diff(legacy.get(k), act.get(k), k)
    return {'status': 'DIFF' if diffs else 'MATCH', 'diffs': diffs, 'java': act}


def git_sha():
    return subprocess.run(['git', 'rev-parse', 'HEAD'], cwd=ROOT, capture_output=True, text=True).stdout.strip()


def flatten(v, path, out):
    if isinstance(v, dict):
        for k, x in v.items():
            flatten(x, '%s.%s' % (path, k) if path else k, out)
    elif isinstance(v, list):
        for i, x in enumerate(v):
            flatten(x, '%s[%d]' % (path, i), out)
    else:
        out[path] = v
    return out


def blank(v):
    return v is None or v == '' or v == 0


def fmt(v):
    return '' if v is None else json.dumps(v) if not isinstance(v, str) else v


MISSING = object()

CSS = """
body{font-family:-apple-system,Segoe UI,Roboto,Helvetica,Arial,sans-serif;margin:0;color:#1d2b27;background:#f4f7f6}
header{background:#123F36;color:#fff;padding:18px 32px;display:flex;align-items:center;gap:16px}
.mark{width:44px;height:44px;border-radius:8px;background:#1B5E50;color:#fff;font-weight:800;font-size:28px;
display:flex;align-items:center;justify-content:center;border:2px solid #fff}
header h1{font-size:20px;margin:0}header p{margin:2px 0 0;opacity:.85;font-size:13px}
main{padding:24px 32px}section{background:#fff;border-radius:8px;padding:16px 20px;margin-bottom:20px;
box-shadow:0 1px 3px rgba(0,0,0,.08)}h2{color:#123F36;font-size:17px;margin:0 0 12px}
table{border-collapse:collapse;width:100%;font-size:13px}th,td{border:1px solid #dfe7e4;padding:5px 8px;text-align:left;vertical-align:top;overflow-wrap:anywhere}
table.fields{table-layout:fixed}table.fields td:first-child,table.fields th:first-child{width:22%}
th{background:#1B5E50;color:#fff}td.num{text-align:right}.tiles{display:flex;gap:12px;flex-wrap:wrap}
.tile{flex:1;min-width:150px;border-left:4px solid #1B5E50;background:#f4f7f6;padding:10px 14px;border-radius:4px}
.tile b{display:block;font-size:22px;color:#123F36}.MATCH{color:#1B5E50;font-weight:700}.DIFF,.ERROR{color:#b3261e;font-weight:700}
.NOT_PORTED{color:#6b7a76}tr.bad td{background:#fdecea}details{margin:6px 0}summary{cursor:pointer;font-weight:600;color:#123F36}
details details{margin-left:18px}code{font-size:12px}.case-desc{color:#55645f;font-weight:400}ul.diffs{color:#b3261e;font-size:12px}
"""


def render(cases, legacy, results, dbs, sha, totals, by_program):
    e = html.escape
    out = ['<!doctype html><html><head><meta charset="utf-8"><title>Kestrel Bank parity report</title>',
           '<style>%s</style></head><body>' % CSS,
           '<header><div class="mark">K</div><div><h1>Kestrel Bank &middot; COBOL CICS &rarr; Java 21 parity report</h1>',
           '<p>FS Demo 4 &middot; git %s &middot; generated %s UTC</p></div></header><main>' % (
               e(sha), datetime.datetime.now(datetime.timezone.utc).strftime('%Y-%m-%d %H:%M'))]
    out.append('<section><h2>Totals</h2><div class="tiles">')
    for db in dbs:
        t = totals[db]
        out.append('<div class="tile">%s<b>%d / %d match</b>%d diff &middot; %d not ported &middot; %d error</div>' % (
            DB_LABEL[db], t['MATCH'], t['cases'], t['DIFF'], t['NOT_PORTED'], t['ERROR']))
    out.append('</div></section><section><h2>Per program</h2><table><tr><th rowspan=2>Program</th><th rowspan=2>Cases</th>')
    out.append(''.join('<th colspan=4>%s</th>' % DB_LABEL[db] for db in dbs) + '</tr><tr>')
    out.append(''.join('<th>Match</th><th>Diff</th><th>Not ported</th><th>Error</th>' for _ in dbs) + '</tr>')
    for prog, row in sorted(by_program.items()):
        cells = ''.join(''.join('<td class="num %s">%d</td>' % (s if row[db][s] else '', row[db][s]) for s in STATUSES)
                        for db in dbs)
        out.append('<tr><td>%s</td><td class="num">%d</td>%s</tr>' % (e(prog), row['cases'], cells))
    out.append('</table></section><section><h2>Legacy vs Java outputs per flow</h2>')
    flows = {}
    for t in cases:
        flows.setdefault((t['program'], t.get('flow', '')), []).append(t)
    for (prog, flow), items in sorted(flows.items()):
        st = [results[db][t['id']]['status'] for db in dbs for t in items]
        badge = 'MATCH' if all(s == 'MATCH' for s in st) else 'NOT_PORTED' if all(s == 'NOT_PORTED' for s in st) \
            else 'DIFF' if 'DIFF' in st else 'ERROR' if 'ERROR' in st else 'MIXED'
        out.append('<details><summary>%s / %s &middot; %d case(s) &middot; <span class="%s">%s</span></summary>' % (
            e(prog), e(flow), len(items), badge, badge.replace('_', '-')))
        for t in items:
            res = {db: results[db][t['id']] for db in dbs}
            out.append('<details><summary>%s <span class="case-desc">%s</span> %s</summary>' % (
                e(t.get('case', t['id'])), e(t.get('description', '')),
                ' '.join('<span class="%s">%s: %s</span>' % (r['status'], DB_LABEL[db], r['status'].replace('_', '-'))
                         for db, r in res.items())))
            leg = legacy.get(t['id'])
            if leg is None:
                out.append('<p class="ERROR">%s</p></details>' % e(res[dbs[0]].get('error') or 'no legacy result'))
                continue
            lf = {}
            for k in COMPARED:
                flatten(leg.get(k), k, lf)
            jf = {db: {} for db in dbs}
            for db, r in res.items():
                if 'java' in r:
                    for k in COMPARED:
                        flatten(r['java'].get(k), k, jf[db])
            keys = list(lf) + [k for db in dbs for k in jf[db] if k not in lf]
            out.append('<table class="fields"><tr><th>Output field</th><th>Legacy COBOL</th>%s</tr>' %
                       ''.join('<th>Java %s</th>' % DB_LABEL[db] for db in dbs))
            for k in dict.fromkeys(keys):
                lv = lf.get(k, MISSING)
                cells, bad = [], False
                for db, r in res.items():
                    if 'java' not in r:
                        cells.append('<td class="%s">%s</td>' % (r['status'], r['status'].replace('_', '-')))
                        continue
                    jv = jf[db].get(k, MISSING)
                    bad = bad or jv is MISSING or lv is MISSING or jv != lv or isinstance(jv, bool) != isinstance(lv, bool)
                    cells.append('<td>%s</td>' % ('(missing)' if jv is MISSING else e(fmt(jv))))
                if not bad and lv is not MISSING and blank(lv) and k != 'abend':
                    continue
                out.append('<tr class="%s"><td><code>%s</code></td><td>%s</td>%s</tr>' % (
                    'bad' if bad else '', e(k), '(missing)' if lv is MISSING else e(fmt(lv)), ''.join(cells)))
            out.append('</table>')
            for db, r in res.items():
                if r.get('diffs') or r['status'] == 'ERROR':
                    items_ = r.get('diffs') or [r.get('error')]
                    out.append('<p>%s detail:</p><ul class="diffs">%s</ul>' % (
                        DB_LABEL[db], ''.join('<li><code>%s</code></li>' % e(str(d)) for d in items_)))
            out.append('</details>')
        out.append('</details>')
    out.append('<p style="font-size:12px;color:#55645f">Blank/zero fields that match everywhere are hidden; '
               'every differing or missing field is shown. NOT-PORTED cases have no Java port yet and are never '
               'counted as matches.</p></section></main></body></html>')
    return '\n'.join(out)


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument('--db', choices=('h2', 'postgres', 'both'), default='both')
    ap.add_argument('--program')
    a = ap.parse_args()
    dbs = list(DB_LABEL) if a.db == 'both' else [a.db]
    cases = load_cases(a.program)
    if not cases:
        sys.exit('no cases for program %s' % a.program)
    legacy, legacy_err = {}, {}
    for t in cases:
        legacy[t['id']], legacy_err[t['id']] = legacy_result(t)
    java_cases = []
    for t in cases:
        try:
            java_cases.append(java_case(t))
        except Exception as e:  # noqa: BLE001 - a malformed case is an ERROR for that case only
            legacy[t['id']], legacy_err[t['id']] = None, legacy_err[t['id']] or 'invalid case: %r' % e
    results = {}
    for db in dbs:
        out, err = run_java(db, java_cases)
        results[db] = {t['id']: compare(legacy[t['id']], legacy_err[t['id']], out, err, t['id']) for t in cases}
    sha = git_sha()
    totals = {db: {'cases': len(cases), **{s: sum(r['status'] == s for r in results[db].values()) for s in STATUSES}}
              for db in dbs}
    by_program = {}
    for t in cases:
        row = by_program.setdefault(t['program'], {'cases': 0, **{db: dict.fromkeys(STATUSES, 0) for db in dbs}})
        row['cases'] += 1
        for db in dbs:
            row[db][results[db][t['id']]['status']] += 1
    os.makedirs(RESULTS, exist_ok=True)
    os.makedirs(os.path.dirname(REPORT), exist_ok=True)
    json.dump({'git_sha': sha, 'cases': {t['id']: {'outputs': legacy[t['id']], 'error': legacy_err[t['id']]}
                                         for t in cases}}, open(os.path.join(RESULTS, 'legacy.json'), 'w'), indent=2)
    for db in dbs:
        json.dump({'git_sha': sha, 'db': db, 'totals': totals[db], 'cases': results[db]},
                  open(os.path.join(RESULTS, db + '.json'), 'w'), indent=2)
    json.dump({'git_sha': sha, 'program_filter': a.program, 'totals': totals, 'by_program': by_program},
              open(os.path.join(RESULTS, 'summary.json'), 'w'), indent=2)
    with open(REPORT, 'w') as f:
        f.write(render(cases, legacy, results, dbs, sha, totals, by_program))
    for db in dbs:
        t = totals[db]
        print('%-10s cases=%d match=%d diff=%d not_ported=%d error=%d' % (
            DB_LABEL[db], t['cases'], t['MATCH'], t['DIFF'], t['NOT_PORTED'], t['ERROR']))
    for db in dbs:
        for cid, r in results[db].items():
            if r['status'] in ('DIFF', 'ERROR'):
                print('%s %s %s: %s' % (r['status'], DB_LABEL[db], cid, (r.get('diffs') or [r.get('error')])[:5]))
    print('git=%s report=%s' % (sha, os.path.relpath(REPORT, ROOT)))
    bad = any(r['status'] in ('DIFF', 'ERROR') for db in dbs for r in results[db].values())
    sys.exit(1 if bad else 0)


if __name__ == '__main__':
    main()
