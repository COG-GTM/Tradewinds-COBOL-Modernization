package com.kestrelbank.core.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.kestrelbank.core.cics.Commarea;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DeleteAccountProgramTest extends AccountProgramTestSupport {

    @Test
    void deleteAccountReturnsDeletedAccountAndRemovesRow() {
        Map<String, Object> out = runner.run("DELACC", new Commarea().set(2L, "DELACC-ACCNO")).result().commarea()
                .asMap();

        assertThat(out).containsEntry("DELACC-SUCCESS", "").containsEntry("DELACC-DEL-SUCCESS", "Y")
                .containsEntry("DELACC-DEL-FAIL-CD", "").containsEntry("DELACC-CUSTNO", "0000000001")
                .containsEntry("DELACC-SCODE", "987654").containsEntry("DELACC-ACC-TYPE", "SAVING")
                .containsEntry("DELACC-LAST-STMT-DT", 1072021L).containsEntry("DELACC-NEXT-STMT-DT", 1082021L);
        assertThat((BigDecimal) out.get("DELACC-ACTUAL-BAL")).isEqualByComparingTo("329286.06");
        assertThat(accounts.find("987654", "00000002")).isEmpty();
    }

    @Test
    void deleteAccountWritesOdaProcTranRowForActualBalance() {
        runner.run("DELACC", new Commarea().set(2L, "DELACC-ACCNO"));

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT * FROM PROCTRAN WHERE PROCTRAN_NUMBER = '00000002' AND PROCTRAN_TYPE = 'ODA'");
        assertThat(row.get("PROCTRAN_TYPE").toString().trim()).isEqualTo("ODA");
        assertThat(row.get("PROCTRAN_DESC").toString().trim()).isEqualTo("0000000001SAVING  0107202101082021DELETE");
        assertThat(row.get("PROCTRAN_REF").toString().trim()).isEqualTo("000000000100");
        assertThat((BigDecimal) row.get("PROCTRAN_AMOUNT")).isEqualByComparingTo("329286.06");
    }

    @Test
    void deleteAccountNotFoundSetsDelFailCode1() {
        long before = jdbc.queryForObject("SELECT COUNT(*) FROM PROCTRAN", Long.class);

        Map<String, Object> out = runner.run("DELACC", new Commarea().set(99999L, "DELACC-ACCNO")).result()
                .commarea().asMap();

        assertThat(out).isEqualTo(Map.of("DELACC-ACCNO", 99999L, "DELACC-DEL-SUCCESS", "N",
                "DELACC-DEL-FAIL-CD", "1"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PROCTRAN", Long.class)).isEqualTo(before);
    }
}
