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

/** Liberty {@code /customer} resource. */
@RestController
@RequestMapping("/customer")
public class CustomerController {

    private final CustomerApiService customers;

    public CustomerController(CustomerApiService customers) {
        this.customers = customers;
    }

    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> get(@PathVariable long id) {
        return customers.inquire(id);
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@RequestBody CustomerApiService.CustomerRequest request) {
        return customers.create(request);
    }

    @PutMapping("/{id}")
    public ResponseEntity<Map<String, Object>> update(@PathVariable long id,
            @RequestBody CustomerApiService.CustomerRequest request) {
        return customers.update(id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String, Object>> delete(@PathVariable long id) {
        return customers.delete(id);
    }
}
