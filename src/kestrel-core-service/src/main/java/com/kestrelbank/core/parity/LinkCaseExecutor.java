package com.kestrelbank.core.parity;

import com.kestrelbank.core.KestrelProperties;
import com.kestrelbank.core.cics.CicsTaskRunner;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRegistry;
import com.kestrelbank.core.cics.TaskEnvironment;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Runs a "link" transcript through {@link CicsTaskRunner} as a top-level CICS task. */
@Component
public class LinkCaseExecutor implements ParityCaseExecutor {

    private final ProgramRegistry registry;
    private final CicsTaskRunner runner;
    private final KestrelProperties props;

    public LinkCaseExecutor(ProgramRegistry registry, CicsTaskRunner runner, KestrelProperties props) {
        this.registry = registry;
        this.runner = runner;
        this.props = props;
    }

    @Override
    public String mode() {
        return "link";
    }

    @Override
    public boolean isPorted(ParityCase parityCase) {
        return registry.find(parityCase.program()).isPresent();
    }

    @Override
    public Map<String, Object> execute(ParityCase c) {
        Map<String, String> env = c.env() == null ? Map.of() : c.env();
        TaskEnvironment taskEnv = new TaskEnvironment(
                env.containsKey("CBSA_FIXED_TIME") ? Instant.parse(env.get("CBSA_FIXED_TIME")) : props.fixedTime(),
                env.containsKey("CBSA_RANDOM_SEED") ? Long.parseLong(env.get("CBSA_RANDOM_SEED")) : props.randomSeed(),
                env.containsKey("CBSA_TASKN") ? Long.parseLong(env.get("CBSA_TASKN")) : props.taskNumber());
        CicsTaskRunner.TaskOutcome outcome = runner.run(c.program(), Commarea.copyOf(c.commareaIn()), taskEnv);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("commarea_out", outcome.result().commarea().asMap());
        out.put("abend", outcome.result().abend());
        out.put("events", outcome.events());
        return out;
    }
}
