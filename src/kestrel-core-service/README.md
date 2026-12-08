# Kestrel Bank core service (Java 21 / Spring Boot 3)

Java port of Kestrel Bank's legacy COBOL CICS core banking programs
(`src/base/cobol_src`). Behaviour is defined by the legacy harness transcripts in
`baseline/transcripts` and checked by `parity/run-parity.sh`. Standalone Maven
module (not part of the root pom).

## Build and test

```bash
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 PATH=$JAVA_HOME/bin:$PATH
mvn -B test                         # H2 (default profile `h2`)
docker run -d --name kestrel-pg -e POSTGRES_PASSWORD=kestrel -e POSTGRES_DB=kestrel -p 127.0.0.1:5434:5432 postgres:16
mvn -B test -Pkestrel-postgres      # same tests on PostgreSQL 16
```

PostgreSQL connection: `KESTREL_DB_URL` (default `jdbc:postgresql://localhost:5434/kestrel`),
`KESTREL_DB_USER` (`postgres`), `KESTREL_DB_PASSWORD` (local demo password `kestrel`).
If Maven Central rate-limits, add a `mirrorOf central` entry for
`https://maven-central.storage-download.googleapis.com/maven2/` to `~/.m2/settings.xml`.

Flyway (`db/migration`) creates CUSTOMER, ACCOUNT, PROCTRAN and CONTROL with the
columns of `baseline/seed/schema-legacy-harness.sql`; `SeedLoader` then loads
`baseline/seed/seed.sql` (packaged as `classpath:kestrel-seed/seed.sql`), the seed
the legacy harness itself generates, so Java and COBOL start from identical data.

## The port seam

```java
public interface CicsProgram {
    String name();                                   // legacy program name, e.g. "INQCUST"
    ProgramResult execute(ProgramRequest request);   // request: program, Commarea, TaskContext
}
record ProgramResult(Commarea commarea, Abend abend) // abend = {code, program} or null
```

* `Commarea` holds the COMMAREA as the same named-field tree the transcripts use
  (copybook names, groups as nested maps, OCCURS as lists, numbers as numbers).
* `ProgramRegistry` collects every `CicsProgram` Spring bean; two beans with the same
  `name()` fail startup.
* `CicsTaskRunner.run(program, commarea[, TaskEnvironment])` is a CICS task: it opens
  the unit of work, runs the program, commits at task end; a `CicsAbend` rolls the
  unit of work back and is returned as `ProgramResult.abend`.
* `TaskContext` (from `request.task()`) is the EXEC CICS API:

| Legacy | Java |
|---|---|
| `EXEC CICS LINK PROGRAM(p) COMMAREA(c) LENGTH(n)` | `task.link(p, commarea, n)` (same task and unit of work; unknown program abends `AEI0`) |
| `EXEC CICS ABEND ABCODE(x)` | `throw new CicsAbend(x, task.currentProgram())` |
| `EXEC CICS SYNCPOINT` / `SYNCPOINT ROLLBACK` | `task.syncpoint()` / `task.rollback()` |
| `EXEC CICS ENQ` / `DEQ RESOURCE(r)` | `task.enq(r)` / `task.deq(r)` (released at syncpoint, rollback, task end) |
| `ASKTIME`/`FORMATTIME` | `task.clock().now()` / `today()` (`TaskClock`: fixed instant + virtual delay) |
| `EXEC CICS DELAY` | `task.clock().delay(duration)` (advances virtual time, never sleeps) |
| `FUNCTION CURRENT-DATE` | `task.clock().currentDate()` (pinned to task start, whole seconds, unaffected by DELAY) |
| `FUNCTION RANDOM(n)` / `FUNCTION RANDOM` | `task.random().random(n)` reseeds with `new Random(seed + n)`; `.random()` continues the current sequence (seeded with `seed` at task start). Both return the next `nextDouble()` as a `BigDecimal` truncated to 9 decimals (runtime `rnd_out`) |
| `EIBTASKN` | `task.taskNumber()` |
| CONTROL rows / customer control record | `ControlRecords` (`number`, `increment`, `setNumber`, ...) |
| DB2 `INSERT INTO PROCTRAN` | `ProcTranWriter.write(task.clock(), ...)` |
| CUSTOMER VSAM file, ACCOUNT / PROCTRAN tables | `CustomerRepository`, `AccountRepository`, `ProcTranRepository` (Spring JDBC) |
| trace events compared by parity (`LINK`, `ROLLBACK`, `ABNDFILE`, ...) | `task.event(tag, fields...)` |

Determinism defaults (`application.properties`): `kestrel.fixed-time`,
`kestrel.random-seed`, `kestrel.task-number`, the equivalents of the harness's
`CBSA_FIXED_TIME`, `CBSA_RANDOM_SEED`, `CBSA_TASKN`. Parity passes each transcript's
own values.

### Adding a program (wave 2)

Add files only under your own package; no shared file needs editing:

| Package | Programs |
|---|---|
| `com.kestrelbank.core.customer` | INQCUST, CRECUST, CRDTAGY1-5, UPDCUST, DELCUS |
| `com.kestrelbank.core.account` | INQACC, INQACCCU, CREACC, UPDACC, DELACC |
| `com.kestrelbank.core.payment` | DBCRFUN, XFRFUN |
| `com.kestrelbank.core.screen` | BNKMENU, BNK1* (plus a `ParityCaseExecutor` for mode `term`) |
| `com.kestrelbank.core.api` | REST controllers over the registry (plus a `ParityCaseExecutor` for mode `rest`) |

```java
package com.kestrelbank.core.account;

@Component
public class InquireAccountProgram implements CicsProgram {
    public String name() { return "INQACC"; }
    public ProgramResult execute(ProgramRequest req) {
        Commarea c = req.commarea();
        long accno = c.getNumber("INQACC-ACCNO").longValueExact();
        // ... read via AccountRepository, set output fields with c.set(value, "FIELD") ...
        return new ProgramResult(c, null);
    }
}
```

Name tests after the legacy rule they prove (`INQACC_account_not_found_sets_success_N`)
and keep the worked examples as templates: `bank/GetCompanyProgram` (GETCOMPY),
`bank/GetSortcodeProgram` (GETSCODE), `abend/AbendProgram` (ABNDPROC, incl. the
ABNDFILE record image and trace).

## Parity

```bash
parity/run-parity.sh --db h2 --program INQACC     # one program, H2 only
parity/run-parity.sh                              # every transcript, H2 and PostgreSQL
```

The script builds the legacy harness and this jar, replays each transcript through the
GnuCOBOL harness, runs the same input through `ParityRunner` (`--kestrel.parity.cases`)
on a freshly migrated and re-seeded database per case (always its own `KESTREL_PARITY`
schema: in-memory H2, or `KESTREL_PARITY_PG_URL`, default `jdbc:postgresql://localhost:5434/kestrel`,
never `KESTREL_DB_URL`, because parity cleans that schema), and compares `commarea_out`,
`abend`, `db_delta` and `trace` strictly. Results go to `parity/results/*.json` and the
Kestrel-branded report `parity/report/fsdemo4-parity-report.html`. Statuses: MATCH,
DIFF, NOT-PORTED (no Java program or no executor for the mode; never a match), ERROR
(runner failure). Exit code is non-zero on any DIFF or ERROR.

Plugging in new case kinds: a Java `ParityCaseExecutor` bean handles one `mode`
(`LinkCaseExecutor` handles `link`), and extra cases in transcript format can be
dropped in `parity/cases/<kind>/*.json`; for modes the legacy harness cannot replay
(e.g. `rest`) the outputs recorded in the case file are the legacy result.

## Decisions taken / open

* ABNDFILE is kept in memory (`AbendFile`), not a table; like the legacy
  harness runtime every WRITE is stored and traced; DUPREC on a repeated key is not modelled.
* GETCOMPY returns the legacy literal company name unchanged for parity.
