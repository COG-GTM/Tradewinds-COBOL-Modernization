package com.kestrelbank.core.screen;

import com.kestrelbank.core.KestrelProperties;
import com.kestrelbank.core.cics.CicsTaskRunner;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRegistry;
import com.kestrelbank.core.cics.TaskEnvironment;
import com.kestrelbank.core.parity.ParityCase;
import com.kestrelbank.core.parity.ParityCaseExecutor;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Runs a "term" (3270 screen) transcript: the screen program converses once with the recorded
 * terminal input, and {@code commarea_out.screen} carries its screen events like the legacy
 * harness. A screen is NOT-PORTED until it and every business program it LINKs are ported.
 */
@Component
public class TerminalCaseExecutor implements ParityCaseExecutor {

    private static final Set<String> SCREEN_EVENTS = Set.of("SEND_MAP", "FIELD", "SEND_TEXT", "SEND_CONTROL",
            "RECEIVE_MAP", "RETURN_TRANSID", "RETURN_COMMAREA");

    private final ProgramRegistry registry;
    private final CicsTaskRunner runner;
    private final KestrelProperties props;

    public TerminalCaseExecutor(ProgramRegistry registry, CicsTaskRunner runner, KestrelProperties props) {
        this.registry = registry;
        this.runner = runner;
        this.props = props;
    }

    @Override
    public String mode() {
        return "term";
    }

    @Override
    public boolean isPorted(ParityCase parityCase) {
        return registry.find(parityCase.program())
                .filter(ScreenProgram.class::isInstance)
                .map(p -> ((ScreenProgram) p).links().stream().allMatch(l -> registry.find(l).isPresent()))
                .orElse(false);
    }

    @Override
    public Map<String, Object> execute(ParityCase c) {
        Map<String, String> env = c.env() == null ? Map.of() : c.env();
        TaskEnvironment taskEnv = new TaskEnvironment(
                env.containsKey("CBSA_FIXED_TIME") ? Instant.parse(env.get("CBSA_FIXED_TIME")) : props.fixedTime(),
                env.containsKey("CBSA_RANDOM_SEED") ? Long.parseLong(env.get("CBSA_RANDOM_SEED")) : props.randomSeed(),
                env.containsKey("CBSA_TASKN") ? Long.parseLong(env.get("CBSA_TASKN")) : props.taskNumber());
        Commarea input = Commarea.copyOf(c.commareaIn() == null ? Map.of() : c.commareaIn());
        if (c.transid() != null) {
            input.set(c.transid(), "transid");
        }
        CicsTaskRunner.TaskOutcome outcome = runner.run(c.program(), input, taskEnv);
        List<List<String>> screen = outcome.events().stream().filter(e -> SCREEN_EVENTS.contains(e.get(0))).toList();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("commarea_out", Map.of("screen", screen));
        out.put("abend", outcome.result().abend());
        out.put("events", outcome.events());
        return out;
    }
}
