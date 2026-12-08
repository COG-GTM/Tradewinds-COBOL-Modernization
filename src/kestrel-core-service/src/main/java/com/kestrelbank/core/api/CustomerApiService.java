package com.kestrelbank.core.api;

import static com.kestrelbank.core.api.LegacyFormat.ERROR;
import static com.kestrelbank.core.api.LegacyFormat.isoDate;

import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.support.SortCode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

/**
 * Liberty CustomerResource on the port seam: GET = INQCUST, POST = CRECUST, PUT = UPDCUST,
 * DELETE = DELCUS. Business rules (titles, date of birth limits, credit check, account cascade)
 * stay in the programs; this class only maps JSON to COMMAREAs and program outcomes to HTTP.
 */
@Service
public class CustomerApiService {

    private static final Pattern ISO_DATE = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})");

    private final ProgramGateway programs;

    public CustomerApiService(ProgramGateway programs) {
        this.programs = programs;
    }

    public record CustomerRequest(String sortCode, String customerName, String customerAddress, String dateOfBirth,
            Integer customerCreditScore) {
    }

    public ResponseEntity<Map<String, Object>> inquire(long id) {
        if (id < 0) {
            return ResponseEntity.status(404).body(Map.of(ERROR, "Customer number cannot be negative"));
        }
        Commarea c = programs.commarea("INQCUST");
        c.set(SortCode.VALUE, "INQCUST-SCODE");
        c.set(id, "INQCUST-CUSTNO");
        Commarea out = programs.call("INQCUST", c);
        if (!"Y".equals(out.getString("INQCUST-INQ-SUCCESS"))) {
            return "1".equals(out.getString("INQCUST-INQ-FAIL-CD"))
                    ? ResponseEntity.status(404).body(Map.of(ERROR, "Customer " + id + " not found"))
                    : ResponseEntity.status(500).body(Map.of(ERROR, "Failed to read customer " + id));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sortCode", out.getString("INQCUST-SCODE").trim());
        body.put("id", String.format("%010d", out.getNumber("INQCUST-CUSTNO").longValue()));
        body.put("customerName", out.getString("INQCUST-NAME").trim());
        body.put("customerAddress", out.getString("INQCUST-ADDR").trim());
        body.put("dateOfBirth", String.format("%04d-%02d-%02d",
                out.getNumber("INQCUST-DOB", "INQCUST-DOB-YYYY").intValue(),
                out.getNumber("INQCUST-DOB", "INQCUST-DOB-MM").intValue(),
                out.getNumber("INQCUST-DOB", "INQCUST-DOB-DD").intValue()));
        body.put("customerCreditScore", String.valueOf(out.getNumber("INQCUST-CREDIT-SCORE").intValue()));
        body.put("customerCreditScoreReviewDate", String.format("%04d-%02d-%02d",
                out.getNumber("INQCUST-CS-REVIEW-DT", "INQCUST-CS-REVIEW-YYYY").intValue(),
                out.getNumber("INQCUST-CS-REVIEW-DT", "INQCUST-CS-REVIEW-MM").intValue(),
                out.getNumber("INQCUST-CS-REVIEW-DT", "INQCUST-CS-REVIEW-DD").intValue()));
        return ResponseEntity.ok(body);
    }

    public ResponseEntity<Map<String, Object>> create(CustomerRequest r) {
        ResponseEntity<Map<String, Object>> invalid = validate(r, true);
        if (invalid != null) {
            return invalid;
        }
        Matcher dob = ISO_DATE.matcher(r.dateOfBirth());
        if (!dob.matches()) {
            return ResponseEntity.status(400).body(Map.of(ERROR, "Date of Birth " + r.dateOfBirth() + " is not valid"));
        }
        Commarea c = programs.commarea("CRECUST");
        c.set("CUST", "COMM-EYECATCHER");
        c.set(Integer.parseInt(SortCode.VALUE), "COMM-KEY", "COMM-SORTCODE");
        c.set(r.customerName(), "COMM-NAME");
        c.set(r.customerAddress(), "COMM-ADDRESS");
        c.set(Long.parseLong(dob.group(3) + dob.group(2) + dob.group(1)), "COMM-DATE-OF-BIRTH");
        Commarea out = programs.call("CRECUST", c);
        if (!"Y".equals(out.getString("COMM-SUCCESS"))) {
            String title = r.customerName().trim().split(" ")[0];
            return switch (out.getString("COMM-FAIL-CODE")) {
                case "T" -> ResponseEntity.status(400).body(Map.of(ERROR, "Customer title " + title + " is not valid"));
                case "Y" -> ResponseEntity.status(400).body(Map.of(ERROR, "Date of Birth is in the future"));
                case "O" -> ResponseEntity.status(400).body(Map.of(ERROR, "Customer is over 150 years old"));
                case "Z" -> ResponseEntity.status(400)
                        .body(Map.of(ERROR, "Date of Birth " + r.dateOfBirth() + " is not valid"));
                default -> ResponseEntity.status(500).body(Map.of(ERROR, "Failed to create customer"));
            };
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", String.format("%010d", out.getNumber("COMM-KEY", "COMM-NUMBER").longValue()));
        body.put("sortCode", SortCode.VALUE);
        body.put("customerName", r.customerName());
        body.put("customerAddress", r.customerAddress());
        try {
            body.put("dateOfBirth", LegacyFormat.LIBERTY_DATE.format(LocalDate.parse(r.dateOfBirth())));
        } catch (DateTimeParseException e) {
            body.put("dateOfBirth", r.dateOfBirth());
        }
        return ResponseEntity.status(201).body(body);
    }

    public ResponseEntity<Map<String, Object>> update(long id, CustomerRequest r) {
        ResponseEntity<Map<String, Object>> invalid = validate(r, false);
        if (invalid != null) {
            return invalid;
        }
        Commarea c = programs.commarea("UPDCUST");
        c.set("CUST", "COMM-EYE");
        c.set(SortCode.VALUE, "COMM-SCODE");
        c.set(String.format("%010d", id), "COMM-CUSTNO");
        c.set(r.customerName(), "COMM-NAME");
        c.set(r.customerAddress(), "COMM-ADDR");
        Matcher dob = r.dateOfBirth() == null ? null : ISO_DATE.matcher(r.dateOfBirth());
        if (dob != null && dob.matches()) {
            c.set(Long.parseLong(dob.group(3) + dob.group(2) + dob.group(1)), "COMM-DOB");
        }
        if (r.customerCreditScore() != null) {
            c.set(r.customerCreditScore(), "COMM-CREDIT-SCORE");
        }
        Commarea out = programs.call("UPDCUST", c);
        if (!"Y".equals(out.getString("COMM-UPD-SUCCESS"))) {
            return switch (out.getString("COMM-UPD-FAIL-CD")) {
                case "1" -> ResponseEntity.status(404).body(Map.of(ERROR, "Customer " + id + " not found"));
                case "4" -> ResponseEntity.status(400)
                        .body(Map.of(ERROR, "Customer name and address cannot both be blank"));
                case "T" -> ResponseEntity.status(400).body(Map.of(ERROR,
                        "Customer title " + r.customerName().trim().split(" ")[0] + " is not valid"));
                default -> ResponseEntity.status(500).body(Map.of(ERROR, "Failed to update customer " + id));
            };
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", String.format("%010d", out.getNumber("COMM-CUSTNO").longValue()));
        body.put("sortCode", out.getString("COMM-SCODE").trim());
        body.put("customerName", out.getString("COMM-NAME").trim());
        body.put("customerAddress", out.getString("COMM-ADDR").trim());
        body.put("dateOfBirth", isoDate(out.getNumber("COMM-DOB")));
        return ResponseEntity.ok(body);
    }

    public ResponseEntity<Map<String, Object>> delete(long id) {
        if (id < 0) {
            return ResponseEntity.status(404).body(Map.of(ERROR, "Customer number cannot be negative"));
        }
        Commarea c = programs.commarea("DELCUS");
        c.set("CUST", "COMM-EYE");
        c.set(SortCode.VALUE, "COMM-SCODE");
        c.set(String.format("%010d", id), "COMM-CUSTNO");
        Commarea out = programs.call("DELCUS", c);
        if (!"Y".equals(out.getString("COMM-DEL-SUCCESS"))) {
            return "1".equals(out.getString("COMM-DEL-FAIL-CD"))
                    ? ResponseEntity.status(404).body(Map.of(ERROR, "Customer " + id + " not found"))
                    : ResponseEntity.status(500).body(Map.of(ERROR, "Failed to delete customer " + id));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sortCode", out.getString("COMM-SCODE").trim());
        body.put("id", String.format("%010d", out.getNumber("COMM-CUSTNO").longValue()));
        body.put("customerName", out.getString("COMM-NAME").trim());
        body.put("customerAddress", out.getString("COMM-ADDR").trim());
        body.put("dateOfBirth", isoDate(out.getNumber("COMM-DOB")));
        body.put("customerCreditScore", String.valueOf(out.getNumber("COMM-CREDIT-SCORE").intValue()));
        body.put("customerCreditScoreReviewDate", isoDate(out.getNumber("COMM-CS-REVIEW-DATE")));
        return ResponseEntity.ok(body);
    }

    /** Liberty's request checks that never reach the program: missing fields and another bank's sort code. */
    private ResponseEntity<Map<String, Object>> validate(CustomerRequest r, boolean create) {
        String problem = r.customerName() == null ? "Customer name is null"
                : r.sortCode() == null ? "Sort Code is null"
                : !SortCode.VALUE.equals(r.sortCode().trim())
                        ? "Sortcode " + r.sortCode() + " not valid for this bank (" + SortCode.VALUE + ")"
                : r.customerAddress() == null ? "Customer address is null"
                : create && r.dateOfBirth() == null ? "Date of Birth is null"
                : null;
        return problem == null ? null : ResponseEntity.status(400).body(Map.of(ERROR, problem));
    }
}
