package com.kestrelbank.core.api;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Liberty {@code /processedTransaction} resource. */
@RestController
public class ProcessedTransactionController {

    private final ProcessedTransactionApiService transactions;

    public ProcessedTransactionController(ProcessedTransactionApiService transactions) {
        this.transactions = transactions;
    }

    @GetMapping("/processedTransaction")
    public Map<String, Object> list(@RequestParam(required = false) Integer limit,
            @RequestParam(required = false) Integer offset, @RequestParam(required = false) String accountNumber) {
        return transactions.list(limit, offset, accountNumber);
    }
}
