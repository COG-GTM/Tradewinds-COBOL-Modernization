package com.kestrelbank.core.abend;

import static org.assertj.core.api.Assertions.assertThat;

import com.kestrelbank.core.cics.CicsTaskRunner;
import com.kestrelbank.core.cics.CicsTaskRunner.TaskOutcome;
import com.kestrelbank.core.cics.Commarea;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class AbendProgramTest {

    @Autowired
    CicsTaskRunner runner;

    @Autowired
    AbendFile abendFile;

    @AfterEach
    void clearAbendFile() {
        abendFile.clear();
    }

    static Map<String, Object> abendInfo(long utime, String freeform) {
        Map<String, Object> key = new LinkedHashMap<>();
        key.put("ABND-UTIME-KEY", utime);
        key.put("ABND-TASKNO-KEY", 42);
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("ABND-VSAM-KEY", key);
        c.put("ABND-APPLID", "CBSAHARN");
        c.put("ABND-TRANID", "ODCS");
        c.put("ABND-DATE", "15.01.2026");
        c.put("ABND-TIME", "10:30:00");
        c.put("ABND-CODE", "HWPT");
        c.put("ABND-PROGRAM", "INQCUST");
        c.put("ABND-RESPCODE", 13);
        c.put("ABND-RESP2CODE", 80);
        c.put("ABND-SQLCODE", 0);
        c.put("ABND-FREEFORM", freeform);
        return c;
    }

    @Test
    void ABNDPROC_writes_the_COMMAREA_image_to_ABNDFILE_exactly_as_the_legacy_trace_shows() {
        TaskOutcome outcome = runner.run("ABNDPROC", Commarea.copyOf(abendInfo(123456789, "harness test abend")));

        assertThat(outcome.events()).containsExactly(List.of("ABNDFILE", "ABNDPROC",
                "\\x00\\x00\\x00\\x124Vx\\x9c0042CBSAHARNODCS15.01.202610:30:00HWPTINQCUST "
                        + "+00000013+00000080+00000000harness test abend"));
        assertThat(abendFile.records()).hasSize(1);
        assertThat(abendFile.records().get(0)).hasSize(8 + 4 + 8 + 4 + 10 + 8 + 4 + 8 + 3 * 9 + 600);
    }

    @Test
    void ABNDPROC_returns_the_COMMAREA_unchanged_and_does_not_abend() {
        Map<String, Object> in = abendInfo(123456789, "harness test abend");

        TaskOutcome outcome = runner.run("ABNDPROC", Commarea.copyOf(in));

        assertThat(outcome.result().commarea().asMap()).isEqualTo(in);
        assertThat(outcome.result().abend()).isNull();
    }

    @Test
    void ABNDPROC_repeated_key_is_written_and_traced_again_as_the_harness_does_not_model_DUPREC() {
        runner.run("ABNDPROC", Commarea.copyOf(abendInfo(1, "first")));
        TaskOutcome second = runner.run("ABNDPROC", Commarea.copyOf(abendInfo(1, "second")));

        assertThat(second.events()).hasSize(1);
        assertThat(second.result().abend()).isNull();
        assertThat(abendFile.records()).hasSize(2);
        assertThat(new String(abendFile.records().get(1))).contains("second");
    }

    @Test
    void ABNDPROC_response_codes_are_SIGN_LEADING_SEPARATE_and_negative_keys_pack_with_sign_D() {
        Map<String, Object> in = abendInfo(-5, "");
        in.put("ABND-SQLCODE", -805);

        TaskOutcome outcome = runner.run("ABNDPROC", Commarea.copyOf(in));

        assertThat(outcome.events().get(0).get(2))
                .startsWith("\\x00\\x00\\x00\\x00\\x00\\x00\\x00]0042")
                .endsWith("+00000013+00000080-00000805");
    }
}
