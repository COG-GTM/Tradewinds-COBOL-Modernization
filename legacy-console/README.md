# Kestrel Bank — Legacy Core (COBOL / CICS) console — the "BEFORE" view

A 3270-style green-screen web console that drives Kestrel Bank's **unmodified legacy COBOL
programs** through the GnuCOBOL harness in [`legacy/`](../legacy). Nothing is simulated: every
button press executes the real compiled program (`run.sh` rebuilds `legacy/` at startup if sources changed; restart after editing COBOL) (`harness.run_case`, the harness's
single-case entry point) against a persistent SQLite database seeded from the canonical
[`baseline/seed/seed.sql`](../baseline/seed/seed.sql) — the same seed the Java 21 service uses,
so both consoles show the same numbers side by side.

```bash
legacy-console/run.sh                 # builds legacy/ if needed, serves http://localhost:8090
legacy-console/run.sh --port 9000     # other port
legacy-console/run.sh --reset         # re-seed the database before starting
HOST=0.0.0.0 legacy-console/run.sh    # listen on all interfaces (default 127.0.0.1; no auth, demo only)
python3 legacy-console/test_console.py
```

Requirements: GnuCOBOL 3.1 (`cobc` plus libcob headers, e.g. Debian/Ubuntu `gnucobol3`), gcc, SQLite
development headers (`libsqlite3-dev`), sqlite3, python3 (stdlib only — no pip installs).
The API only answers `Host: localhost` / `127.0.0.1` while bound to loopback (DNS-rebinding guard).

## Flows

| PF key | Flow | COBOL programs executed |
|---|---|---|
| PF1 | Customer lookup by customer number | `INQCUST`, then `INQACCCU` (account list); optional BMS screen `BNK1DCS` |
| PF2 | Account view by account number | `INQACC`; optional BMS screen `BNK1DAC` |
| PF3 | Transfer between two accounts | `INQACC` ×2 (before), `XFRFUN`, `INQACC` ×2 (after) |
| PF4 | Debit / credit (teller, or payment-API origin) | `DBCRFUN` |
| PF5 | Reset seed | re-creates the DB from `baseline/seed/seed.sql` |
| PF6 | Toggle BMS 3270 screen rendering | `BNK1DCS` / `BNK1DAC` in terminal mode (SEND MAP rendered 80×24) |

For every program executed the console shows: program name, invocation (`EXEC CICS LINK` or
3270 terminal), the decoded output COMMAREA fields, the program's own success flag and fail code,
the database changes (rows inserted / updated / deleted per table), and a collapsible raw view
(the output COMMAREA re-encoded to bytes from the decoded fields with `legacy/tools/cobcopy.py`, plus
the full harness record).

Determinism matches the recorded baseline: the clock is pinned with
`COB_CURRENT_DATE` / `CBSA_FIXED_TIME=2026-01-15T10:30:00Z`, `CBSA_RANDOM_SEED=42`,
`CBSA_TASKN=100` (the harness defaults). The database lives in `legacy-console/data/`
(git-ignored); one request runs at a time.

## Demo numbers (use the same in the Java UI recording)

Sort code **987654**. All values below are from the canonical seed at the pinned clock.

| Step | Input | Expected legacy result |
|---|---|---|
| 1. Customer lookup | customer **0000000002** | `INQCUST` success `Y`; `INQACCCU` lists 4 accounts: 00000005 ISA, 00000006 SAVING, 00000007 CURRENT, 00000008 LOAN |
| 2. Account view | account **00000007** (CURRENT) | available = actual = **311,740.02**, overdraft limit 100 |
| 3. Transfer | from **00000007** to **00000006**, amount **250.00** | `XFRFUN` success `Y`; 00000007: 311,740.02 → **311,490.02**; 00000006: 81,255.02 → **81,505.02**; one PROCTRAN row inserted |
| 4. (optional) Credit | account **00000005**, amount **100.00**, teller | `DBCRFUN` success `Y`; balance 211,072.75 → **211,172.75** |
| 5. (optional) Refusal | account **00000008** (LOAN), amount 100.00, payment origin | `DBCRFUN` success `N`, fail code **4** (payments not allowed on LOAN/MORTGAGE) |
| (optional) Random customer | customer **0000000000** | `INQCUST` random-customer selector (`FUNCTION RANDOM`, seed 42 → customer 0000000001); `INQACCCU` lists that customer's accounts |

Press **PF5 Reset seed** before each recording so the numbers above are reproduced exactly.

## Legacy rules surfaced by the console

| Rule | Source |
|---|---|
| Transfer: amount ≤ 0 → `COMM-SUCCESS=N`, fail code `4` | `src/base/cobol_src/XFRFUN.cbl:290-291` |
| Transfer: from = to account → abend `SAME` | `XFRFUN.cbl:316`, `:348` |
| Transfer: from account not found → `1`; other SQL error on the from account → `3` | `XFRFUN.cbl:968`, `:970` |
| Transfer: to account not found → `2` | `XFRFUN.cbl:1103` |
| Transfer: no overdraft / available-balance check — the from balance may go negative (999,999.00 from 00000007 gives -688,258.98) | `XFRFUN.cbl` (no balance test before the UPDATE) |
| Debit/credit: account not found → `1`; other SQL error → `2` | `src/base/cobol_src/DBCRFUN.cbl:284`, `:286` |
| Debit/credit: payment origin (`COMM-FACILTYPE=496`) on LOAN / MORTGAGE → `4` (debit and credit) | `DBCRFUN.cbl:335`, `:373` |
| Debit/credit: payment-origin debit beyond available balance → `3`; teller debits are not checked | `DBCRFUN.cbl:347` |
| Customer not found → `INQCUST-INQ-SUCCESS=N`, fail code `1` | `src/base/cobol_src/INQCUST.cbl:319`, `:347` |
| Account list: customer not found → `CUSTOMER-FOUND=N`, fail code `1` | `src/base/cobol_src/INQACCCU.cbl:217` |

## Files

- `run.sh` — one-command start (`legacy/ensure-build.sh`, then `server.py`).
- `server.py` — stdlib `http.server` app; builds the COMMAREA, calls `harness.run_case(case, db=...)`.
- `static/` — the green-screen UI (no build step, no external assets).
- `test_console.py` — replays every default-env baseline transcript of the five programs through
  the console path and checks the demo numbers above.
