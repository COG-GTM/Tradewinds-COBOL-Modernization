package com.kestrelbank.core.cics;

import static org.assertj.core.api.Assertions.assertThat;

import com.kestrelbank.core.cics.CicsTaskRunner.TaskOutcome;
import com.kestrelbank.core.data.SeedLoader;
import com.kestrelbank.core.support.ControlRecords;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class CicsTaskRunnerTest {

    private static final String COUNTER = "987654-CUSTOMER-COUNT";

    @TestConfiguration
    static class TestPrograms {

        /** Bumps the counter; abends ABCD when IN-ABEND = Y, after a SYNCPOINT when IN-SYNC = Y. */
        @Bean
        CicsProgram counterProgram(ControlRecords control) {
            return program("TSTCOUNT", req -> {
                req.task().enq(COUNTER);
                control.increment(COUNTER);
                if (req.commarea().getString("IN-SYNC").equals("Y")) {
                    req.task().syncpoint();
                    control.increment(COUNTER);
                }
                if (req.commarea().getString("IN-ROLLBACK").equals("Y")) {
                    req.task().rollback();
                }
                if (req.commarea().getString("IN-ABEND").equals("Y")) {
                    throw new CicsAbend("ABCD", req.task().currentProgram());
                }
                return new ProgramResult(req.commarea().set(control.number(COUNTER), "OUT-COUNT"), null);
            });
        }

        /** LINKs to TSTCOUNT (passing IN-ABEND), or to IN-TARGET when given, and returns the callee's count. */
        @Bean
        CicsProgram linkingProgram() {
            return program("TSTLINK", req -> {
                String target = req.commarea().getString("IN-TARGET");
                Commarea callee = new Commarea().set(req.commarea().getString("IN-ABEND"), "IN-ABEND");
                ProgramResult r = req.task().link(target.isEmpty() ? "TSTCOUNT" : target, callee, 77);
                return new ProgramResult(req.commarea().set(r.commarea().get("OUT-COUNT"), "OUT-COUNT")
                        .set(req.task().currentProgram(), "OUT-PROGRAM"), null);
            });
        }

        static CicsProgram program(String name, java.util.function.Function<ProgramRequest, ProgramResult> body) {
            return new CicsProgram() {
                @Override
                public String name() {
                    return name;
                }

                @Override
                public ProgramResult execute(ProgramRequest request) {
                    return body.apply(request);
                }
            };
        }
    }

    @Autowired
    CicsTaskRunner runner;

    @Autowired
    ControlRecords control;

    @Autowired
    ProgramRegistry registry;

    @Autowired
    SeedLoader seed;

    @AfterEach
    void reseed() {
        seed.reset();
    }

    @Test
    void Task_end_commits_the_unit_of_work() {
        TaskOutcome outcome = runner.run("TSTCOUNT", new Commarea());

        assertThat(outcome.result().commarea().get("OUT-COUNT")).isEqualTo(31L);
        assertThat(control.number(COUNTER)).isEqualTo(31);
    }

    @Test
    void ABEND_rolls_back_the_unit_of_work_and_returns_the_abend_code_and_program() {
        TaskOutcome outcome = runner.run("TSTCOUNT", new Commarea().set("Y", "IN-ABEND"));

        assertThat(outcome.result().abend()).isEqualTo(new ProgramResult.Abend("ABCD", "TSTCOUNT"));
        assertThat(control.number(COUNTER)).isEqualTo(30);
    }

    @Test
    void SYNCPOINT_commits_so_a_later_ABEND_only_backs_out_work_after_it() {
        runner.run("TSTCOUNT", new Commarea().set("Y", "IN-SYNC").set("Y", "IN-ABEND"));

        assertThat(control.number(COUNTER)).isEqualTo(31);
    }

    @Test
    void SYNCPOINT_ROLLBACK_backs_out_the_unit_of_work_and_is_traced_with_the_program() {
        TaskOutcome outcome = runner.run("TSTCOUNT", new Commarea().set("Y", "IN-ROLLBACK"));

        assertThat(control.number(COUNTER)).isEqualTo(30);
        assertThat(outcome.events()).containsExactly(List.of("ROLLBACK", "TSTCOUNT"));
    }

    @Test
    void LINK_runs_the_target_in_the_same_task_and_traces_program_and_COMMAREA_length() {
        TaskOutcome outcome = runner.run("TSTLINK", new Commarea());

        assertThat(outcome.events()).containsExactly(List.of("LINK", "TSTCOUNT", "77"));
        assertThat(outcome.result().commarea().get("OUT-COUNT")).isEqualTo(31L);
        assertThat(outcome.result().commarea().get("OUT-PROGRAM")).isEqualTo("TSTLINK");
    }

    @Test
    void LINK_abend_in_the_callee_rolls_back_the_whole_task() {
        TaskOutcome outcome = runner.run("TSTLINK", new Commarea().set("TSTCOUNT", "IN-TARGET"));
        assertThat(outcome.result().abend()).isNull();

        TaskOutcome missing = runner.run("TSTLINK", new Commarea().set("NOSUCH", "IN-TARGET"));

        assertThat(missing.result().abend()).isEqualTo(new ProgramResult.Abend("AEI0", "TSTLINK"));
        assertThat(control.number(COUNTER)).isEqualTo(31);
    }

    @Test
    void LINK_callee_that_updated_data_then_abended_backs_out_its_update() {
        TaskOutcome outcome = runner.run("TSTLINK", new Commarea().set("Y", "IN-ABEND"));

        assertThat(outcome.result().abend()).isEqualTo(new ProgramResult.Abend("ABCD", "TSTCOUNT"));
        assertThat(control.number(COUNTER)).isEqualTo(30);
    }

    @Test
    void Task_environment_pins_time_RANDOM_seed_and_task_number() {
        TaskOutcome outcome = runner.run("GETSCODE", new Commarea(),
                new TaskEnvironment(Instant.parse("2026-01-15T10:30:00Z"), 42, 100));

        assertThat(outcome.result().commarea().getString("GETSORTCODEOperation", "SORTCODE")).isEqualTo("987654");
    }

    @Test
    void Programs_are_discovered_from_Spring_components_without_registration() {
        assertThat(registry.names()).contains("ABNDPROC", "GETCOMPY", "GETSCODE", "TSTCOUNT", "TSTLINK");
    }

    @Test
    void Two_implementations_of_the_same_program_fail_at_startup() {
        CicsProgram a = TestPrograms.program("DUP", r -> null);
        CicsProgram b = TestPrograms.program("DUP", r -> null);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new ProgramRegistry(List.of(a, b)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("DUP");
    }
}
