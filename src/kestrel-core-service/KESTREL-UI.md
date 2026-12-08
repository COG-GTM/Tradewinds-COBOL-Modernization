# Kestrel Bank UI and REST API (Java 21)

The Kestrel Bank teller UI is served by `kestrel-core-service` at `/`. It's plain HTML/CSS/JS in
`src/main/resources/static`, with no build step. The REST API in `com.kestrelbank.core.api` is served
on the same port. It matches the legacy Liberty JAX-RS resources
(`src/webui/.../bankliberty/api/json/*Resource.java`): ids are zero-padded strings and errors are
`{"errorMessage": "..."}`. Every request runs the named CICS business program through the port
seam (`ProgramGateway` → `CicsTaskRunner`). The OpenAPI 3 spec is at `/v3/api-docs` (YAML at
`/v3/api-docs.yaml`), and its source is `src/main/resources/openapi.yaml`.

| Endpoint | Program |
|---|---|
| `GET/PUT/DELETE /customer/{id}`, `POST /customer` | INQCUST / UPDCUST / DELCUS / CRECUST |
| `GET/PUT/DELETE /account/{n}`, `POST /account` | INQACC / UPDACC / DELACC / CREACC |
| `GET /account/retrieveByCustomerNumber/{c}` | INQACCCU |
| `PUT /account/debit/{n}`, `PUT /account/credit/{n}` (`origin`: `TELLER` or `PAYMENT`) | DBCRFUN |
| `PUT /account/transfer/{n}` (`targetAccount`, `amount`) | XFRFUN |
| `GET /sortCode`, `GET /companyName` | GETSCODE / GETCOMPY |
| `GET /processedTransaction[?limit&offset&accountNumber]` | PROCTRAN read (as in Liberty) |

A program that isn't merged yet answers `501 {"errorMessage":"Program X has no Java port yet"}`.

## Run it

```bash
scripts/run-kestrel-ui.sh h2                 # in-memory H2, canonical seed loaded at start
scripts/run-kestrel-ui.sh postgres --reset   # local Docker kestrel-pg on 5434, canonical seed reloaded
# open http://127.0.0.1:8080/   (KESTREL_UI_PORT to change the port)
```

## Smoke test (Playwright)

```bash
(cd src/kestrel-core-service && mvn -q -B -DskipTests package)
cd src/kestrel-core-service/ui-tests && npm ci && npx playwright install chromium
npx playwright test                                  # starts the jar on H2 at 127.0.0.1:8099
KESTREL_UI_URL=http://127.0.0.1:8080 npx playwright test   # against a running app (fresh seed)
```

## Demo numbers (same as the legacy console)

These are the same numbers as the legacy COBOL console (`legacy-console/README.md`), so the
before and after views show the same results side by side. Sort code **987654**. All values come
from the canonical seed at the pinned clock.

| Step | Input | Expected result (legacy console = Java UI) |
|---|---|---|
| 1. Customer lookup | customer **0000000002** | `INQCUST` success `Y`; `INQACCCU` lists 4 accounts: 00000005 ISA, 00000006 SAVING, 00000007 CURRENT, 00000008 LOAN |
| 2. Account view | account **00000007** (CURRENT) | available = actual = **311,740.02**, overdraft limit 100 |
| 3. Transfer | from **00000007** to **00000006**, amount **250.00** | `XFRFUN` success `Y`; 00000007: 311,740.02 → **311,490.02**; 00000006: 81,255.02 → **81,505.02**; one PROCTRAN row inserted |
| 4. (optional) Credit | account **00000005**, amount **100.00**, teller | `DBCRFUN` success `Y`; balance 211,072.75 → **211,172.75** |
| 5. (optional) Refusal | account **00000008** (LOAN), amount 100.00, payment origin | `DBCRFUN` success `N`, fail code **4** (payments not allowed on LOAN/MORTGAGE) → HTTP 400 |
| (optional) Random customer | customer **0000000000** | `INQCUST` random-customer selector (seed 42 → customer 0000000001) |

Insufficient funds (Java UI only): **Debit / credit**, account **00000006**, amount **100000.00**,
Debit, channel *Payment interface*. `DBCRFUN` returns fail code **3** → HTTP 400
`Insufficient funds in account 00000006`. Legacy `XFRFUN` doesn't check the available balance
(an account can go negative through a transfer), so the REST transfer keeps that behaviour and
the insufficient-funds refusal comes from the payment-interface debit.

To reproduce the numbers above, restart on H2 (or use `postgres --reset`) before each recording.
