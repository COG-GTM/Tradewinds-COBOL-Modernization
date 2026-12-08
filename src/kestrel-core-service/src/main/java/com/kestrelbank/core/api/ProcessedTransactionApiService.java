package com.kestrelbank.core.api;

import com.kestrelbank.core.data.ProcTran;
import com.kestrelbank.core.data.ProcTranRepository;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Liberty ProcessedTransactionResource: the PROCTRAN audit trail in date/time order. Liberty read the
 * table directly (no CICS program), so this does too; the type-specific fields are decoded from
 * PROCTRAN_DESC exactly as web.db2.ProcessedTransaction did.
 */
@Service
public class ProcessedTransactionApiService {

    private final ProcTranRepository proctran;

    public ProcessedTransactionApiService(ProcTranRepository proctran) {
        this.proctran = proctran;
    }

    /** {@code accountNumber} narrows the list to one account (additive filter used by the Kestrel UI). */
    public Map<String, Object> list(Integer limit, Integer offset, String accountNumber) {
        List<ProcTran> rows = new ArrayList<>(proctran.findAll().stream()
                .filter(p -> accountNumber == null || p.number().trim().equals(accountNumber.trim())
                        || "TFR".equals(p.type()) && p.description() != null && p.description().length() >= 40
                                && p.description().substring(32, 40).equals(accountNumber.trim()))
                .sorted(Comparator.comparing(ProcTran::date).thenComparing(ProcTran::time))
                .toList());
        int from = Math.min(offset == null ? 0 : Math.max(offset, 0), rows.size());
        int to = Math.min(rows.size(), from + (limit == null ? 250_000 : Math.max(limit, 0)));
        List<Map<String, Object>> records = new ArrayList<>();
        for (ProcTran p : rows.subList(from, to)) {
            records.add(record(p));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("numberOfProcessedTransactionRecords", records.size());
        body.put("processedTransactions", records);
        body.put("success", "Y");
        return body;
    }

    /** DDMMYYYY as Liberty's DateFormat; DELACC/DELCUS write 00000000 for an account with no statement date. */
    private static String libertyDate(String ddmmyyyy) {
        if (!ddmmyyyy.matches("\\d{8}") || ddmmyyyy.equals("00000000")) {
            return null;
        }
        return LegacyFormat.LIBERTY_DATE.format(LocalDate.of(Integer.parseInt(ddmmyyyy.substring(4)),
                Integer.parseInt(ddmmyyyy.substring(2, 4)), Integer.parseInt(ddmmyyyy.substring(0, 2))));
    }

    private static Map<String, Object> record(ProcTran p) {
        String desc = p.description() == null ? "" : p.description();
        String time = p.time() == null ? "" : p.time().trim();
        LocalTime at = time.length() == 6 ? LocalTime.of(Integer.parseInt(time.substring(0, 2)),
                Integer.parseInt(time.substring(2, 4)), Integer.parseInt(time.substring(4))) : LocalTime.MIDNIGHT;
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("sortCode", p.sortcode());
        r.put("accountNumber", p.number());
        r.put("amount", p.amount().setScale(2, java.math.RoundingMode.HALF_UP));
        r.put("timestamp", LegacyFormat.LIBERTY_DATE_TIME.format(p.date().atTime(at)));
        r.put("description", desc.trim());
        r.put("type", p.type());
        r.put("reference", p.ref());
        String type = p.type() == null ? "" : p.type();
        if (List.of("IDA", "ODA", "ICA", "OCA").contains(type) && desc.length() >= 34) {
            r.put("accountType", desc.substring(10, 18));
            r.put("lastStatement", libertyDate(desc.substring(18, 26)));
            r.put("nextStatement", libertyDate(desc.substring(26, 34)));
            r.put("customer", desc.substring(0, 10));
        }
        if (List.of("IDC", "ODC", "ICC", "OCC").contains(type) && desc.length() >= 40) {
            // Liberty sets the fields on a lenient Calendar, so 00/00/0000 (no birth date) rolls back instead of failing.
            r.put("dateOfBirth", LegacyFormat.LIBERTY_DATE.format(LocalDate.of(Integer.parseInt(desc.substring(36, 40)), 1, 1)
                    .plusMonths(Integer.parseInt(desc.substring(33, 35)) - 1L)
                    .plusDays(Integer.parseInt(desc.substring(30, 32)) - 1L)));
            r.put("customerName", desc.substring(16, 30));
            r.put("customer", desc.substring(6, 16));
        }
        if ("TFR".equals(type) && desc.length() >= 40) {
            r.put("targetAccount", desc.substring(32, 40));
            r.put("targetSortcode", desc.substring(26, 32));
        }
        return r;
    }
}
