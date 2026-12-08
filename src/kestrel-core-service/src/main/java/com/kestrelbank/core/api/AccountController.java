package com.kestrelbank.core.api;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Liberty {@code /account} resource, including debit, credit and transfer. */
@RestController
@RequestMapping("/account")
public class AccountController {

    private final AccountApiService accounts;
    private final PaymentApiService payments;

    public AccountController(AccountApiService accounts, PaymentApiService payments) {
        this.accounts = accounts;
        this.payments = payments;
    }

    @GetMapping("/{accountNumber}")
    public ResponseEntity<Map<String, Object>> get(@PathVariable long accountNumber) {
        return accounts.inquire(accountNumber);
    }

    @GetMapping("/retrieveByCustomerNumber/{customerNumber}")
    public ResponseEntity<Map<String, Object>> byCustomer(@PathVariable long customerNumber) {
        return accounts.byCustomer(customerNumber);
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@RequestBody AccountApiService.AccountRequest request) {
        return accounts.create(request);
    }

    @PutMapping("/{accountNumber}")
    public ResponseEntity<Map<String, Object>> update(@PathVariable long accountNumber,
            @RequestBody AccountApiService.AccountRequest request) {
        return accounts.update(accountNumber, request);
    }

    @DeleteMapping("/{accountNumber}")
    public ResponseEntity<Map<String, Object>> delete(@PathVariable long accountNumber) {
        return accounts.delete(accountNumber);
    }

    @PutMapping("/debit/{accountNumber}")
    public ResponseEntity<Map<String, Object>> debit(@PathVariable long accountNumber,
            @RequestBody PaymentApiService.DebitCreditRequest request) {
        return payments.debitCredit(accountNumber, request, true);
    }

    @PutMapping("/credit/{accountNumber}")
    public ResponseEntity<Map<String, Object>> credit(@PathVariable long accountNumber,
            @RequestBody PaymentApiService.DebitCreditRequest request) {
        return payments.debitCredit(accountNumber, request, false);
    }

    @PutMapping("/transfer/{accountNumber}")
    public ResponseEntity<Map<String, Object>> transfer(@PathVariable long accountNumber,
            @RequestBody PaymentApiService.TransferRequest request) {
        return payments.transfer(accountNumber, request);
    }
}
