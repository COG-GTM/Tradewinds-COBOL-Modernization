package com.kestrelbank.core.cics;

import com.kestrelbank.core.KestrelProperties;
import com.kestrelbank.core.support.EnqueueManager;
import org.springframework.stereotype.Component;
import java.util.List;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Starts a CICS task for a top-level program (a transaction or a DPL/REST call): begins the
 * unit of work, runs the program, commits at task end, and on ABEND rolls back and reports the
 * abend code with the COMMAREA as it was when the task abended.
 */
@Component
public class CicsTaskRunner {

    private final ProgramRegistry registry;
    private final PlatformTransactionManager txManager;
    private final EnqueueManager enqueues;
    private final KestrelProperties props;

    public CicsTaskRunner(ProgramRegistry registry, PlatformTransactionManager txManager,
            EnqueueManager enqueues, KestrelProperties props) {
        this.registry = registry;
        this.txManager = txManager;
        this.enqueues = enqueues;
        this.props = props;
    }

    public TaskOutcome run(String program, Commarea commarea) {
        return run(program, commarea, new TaskEnvironment(props.fixedTime(), props.randomSeed(), props.taskNumber()));
    }

    public TaskOutcome run(String program, Commarea commarea, TaskEnvironment env) {
        CicsProgram target = registry.find(program)
                .orElseThrow(() -> new IllegalArgumentException("No Java port for program " + program));
        TaskContext task = new TaskContext(env, registry, txManager, enqueues);
        task.begin();
        ProgramResult result;
        try {
            result = task.call(target, program, commarea);
        } catch (CicsAbend abend) {
            task.end(false);
            return new TaskOutcome(new ProgramResult(commarea,
                    new ProgramResult.Abend(abend.code(), abend.program())), task.events());
        } catch (RuntimeException e) {
            task.end(false);
            throw e;
        }
        task.end(true);
        return new TaskOutcome(result, task.events());
    }

    public record TaskOutcome(ProgramResult result, List<List<String>> events) {
    }
}
