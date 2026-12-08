package com.kestrelbank.core.cics;

import com.kestrelbank.core.support.CicsRandom;
import com.kestrelbank.core.support.EnqueueManager;
import com.kestrelbank.core.support.TaskClock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;

/**
 * One CICS task: EIBTASKN, the task's virtual clock and RANDOM generator, its unit of work
 * (SYNCPOINT / SYNCPOINT ROLLBACK), ENQs held, the event trace and {@link #link LINK}.
 * Created by {@link CicsTaskRunner}; programs receive it through {@link ProgramRequest#task()}.
 */
public final class TaskContext {

    private final TaskEnvironment env;
    private final TaskClock clock;
    private final CicsRandom random;
    private final ProgramRegistry registry;
    private final PlatformTransactionManager txManager;
    private final EnqueueManager enqueues;
    private final Set<String> heldEnqueues = new HashSet<>();
    private final List<List<String>> events = new ArrayList<>();
    private TransactionStatus unitOfWork;
    private String currentProgram;

    TaskContext(TaskEnvironment env, ProgramRegistry registry, PlatformTransactionManager txManager,
            EnqueueManager enqueues) {
        this.env = env;
        this.clock = new TaskClock(env.fixedTime());
        this.random = new CicsRandom(env.randomSeed());
        this.registry = registry;
        this.txManager = txManager;
        this.enqueues = enqueues;
    }

    public long taskNumber() {
        return env.taskNumber();
    }

    public TaskEnvironment environment() {
        return env;
    }

    /** ASKTIME / FORMATTIME / DELAY and pinned FUNCTION CURRENT-DATE. */
    public TaskClock clock() {
        return clock;
    }

    /** FUNCTION RANDOM(seed) / FUNCTION RANDOM, harness-compatible. */
    public CicsRandom random() {
        return random;
    }

    /** Program currently executing in this task (EIBPROG equivalent). */
    public String currentProgram() {
        return currentProgram;
    }

    /**
     * {@code EXEC CICS LINK PROGRAM(name) COMMAREA(commarea) LENGTH(length)}: runs the program in
     * this task and unit of work. The legacy trace records the program and COMMAREA length. An abend
     * in the linked program propagates as {@link CicsAbend} unless caught; an unknown program
     * raises PGMIDERR as abend AEI0.
     */
    public ProgramResult link(String program, Commarea commarea, int length) {
        CicsProgram target = registry.find(program)
                .orElseThrow(() -> new CicsAbend("AEI0", currentProgram));
        event("LINK", program, String.valueOf(length));
        return call(target, program, commarea);
    }

    ProgramResult call(CicsProgram target, String program, Commarea commarea) {
        String caller = currentProgram;
        currentProgram = program;
        try {
            return target.execute(new ProgramRequest(program, commarea, this));
        } finally {
            currentProgram = caller;
        }
    }

    /** {@code EXEC CICS ENQ RESOURCE(name)}; held until SYNCPOINT, ROLLBACK or end of task. */
    public void enq(String resource) {
        if (heldEnqueues.add(resource)) {
            enqueues.acquire(resource);
        }
    }

    /** {@code EXEC CICS DEQ RESOURCE(name)}. */
    public void deq(String resource) {
        if (heldEnqueues.remove(resource)) {
            enqueues.release(resource);
        }
    }

    /** {@code EXEC CICS SYNCPOINT}: commit the unit of work and start a new one. */
    public void syncpoint() {
        txManager.commit(unitOfWork);
        releaseEnqueues();
        begin();
    }

    /** {@code EXEC CICS SYNCPOINT ROLLBACK}: back out the unit of work and start a new one. */
    public void rollback() {
        txManager.rollback(unitOfWork);
        releaseEnqueues();
        event("ROLLBACK", currentProgram);
        begin();
    }

    /** Records a trace event, same tag and string fields as the legacy harness trace. */
    public void event(String... fields) {
        events.add(List.of(fields));
    }

    public List<List<String>> events() {
        return List.copyOf(events);
    }

    void begin() {
        unitOfWork = txManager.getTransaction(new DefaultTransactionDefinition());
    }

    void end(boolean commit) {
        try {
            if (commit) {
                txManager.commit(unitOfWork);
            } else {
                txManager.rollback(unitOfWork);
            }
        } finally {
            releaseEnqueues();
        }
    }

    private void releaseEnqueues() {
        heldEnqueues.forEach(enqueues::release);
        heldEnqueues.clear();
    }
}
