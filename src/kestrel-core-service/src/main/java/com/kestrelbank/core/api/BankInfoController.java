package com.kestrelbank.core.api;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Liberty {@code /sortCode} (GETSCODE) and {@code /companyName} (GETCOMPY) resources. */
@RestController
public class BankInfoController {

    private final ProgramGateway programs;

    public BankInfoController(ProgramGateway programs) {
        this.programs = programs;
    }

    @GetMapping("/sortCode")
    public Map<String, Object> sortCode() {
        return Map.of("sortCode", programs.call("GETSCODE", programs.commarea("GETSCODE"))
                .getString("GETSORTCODEOperation", "SORTCODE").trim());
    }

    @GetMapping("/companyName")
    public Map<String, Object> companyName() {
        return Map.of("companyName", programs.call("GETCOMPY", programs.commarea("GETCOMPY"))
                .getString("GETCompanyOperation", "company-name").trim());
    }
}
