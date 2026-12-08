package com.kestrelbank.core.parity;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.kestrelbank.core.cics.ProgramRegistry;
import com.kestrelbank.core.data.SeedLoader;
import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Batch entry point used by parity/run-parity.sh:
 * {@code java -jar kestrel-core-service.jar --kestrel.parity.cases=in.json --kestrel.parity.out=out.json}.
 * Each case starts from a freshly re-seeded database; the output carries the status
 * (OK / NOT_PORTED / ERROR), the COMMAREA out, abend, events and before/after table snapshots.
 */
@Component
@Order(10)
@ConditionalOnProperty("kestrel.parity.cases")
public class ParityRunner implements ApplicationRunner {

    private final List<ParityCaseExecutor> executors;
    private final ProgramRegistry registry;
    private final SeedLoader seed;
    private final DbSnapshot snapshot;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final String casesPath;
    private final String outPath;

    public ParityRunner(List<ParityCaseExecutor> executors, ProgramRegistry registry, SeedLoader seed,
            DbSnapshot snapshot, JdbcTemplate jdbc, TransactionTemplate tx,
            @Value("${kestrel.parity.cases}") String casesPath, @Value("${kestrel.parity.out}") String outPath) {
        this.executors = executors;
        this.registry = registry;
        this.seed = seed;
        this.snapshot = snapshot;
        this.jdbc = jdbc;
        this.tx = tx;
        this.casesPath = casesPath;
        this.outPath = outPath;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        ObjectMapper json = new ObjectMapper()
                .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .enable(SerializationFeature.INDENT_OUTPUT);
        List<ParityCase> cases = json.readValue(new File(casesPath), new TypeReference<>() { });
        Map<String, Object> results = new LinkedHashMap<>();
        for (ParityCase c : cases) {
            results.put(c.id(), runCase(c));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ported_programs", registry.names());
        out.put("results", results);
        json.writeValue(new File(outPath), out);
    }

    private Map<String, Object> runCase(ParityCase c) {
        Map<String, Object> r = new LinkedHashMap<>();
        Optional<ParityCaseExecutor> executor = executors.stream()
                .filter(e -> e.mode().equals(c.mode())).findFirst();
        if (executor.isEmpty() || !executor.get().isPorted(c)) {
            r.put("status", "NOT_PORTED");
            return r;
        }
        try {
            seed.reset();
            tx.executeWithoutResult(s -> c.setupSql().forEach(jdbc::execute));
            r.put("before", snapshot.take());
            r.putAll(executor.get().execute(c));
            r.put("after", snapshot.take());
            r.put("status", "OK");
        } catch (RuntimeException e) {
            r.clear();
            r.put("status", "ERROR");
            r.put("error", e.toString());
        }
        return r;
    }
}
