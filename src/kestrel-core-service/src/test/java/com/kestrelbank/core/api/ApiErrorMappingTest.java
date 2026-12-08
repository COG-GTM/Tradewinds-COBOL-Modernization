package com.kestrelbank.core.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramResult;
import com.kestrelbank.core.data.AccountRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Program outcome -> HTTP mapping, independent of which program ports are merged. */
@WebMvcTest(controllers = {AccountController.class, CustomerController.class, BankInfoController.class})
@Import({AccountApiService.class, PaymentApiService.class, CustomerApiService.class, ApiExceptionHandler.class})
class ApiErrorMappingTest {

    @Autowired
    MockMvc mvc;

    @MockBean
    ProgramGateway programs;

    @MockBean
    AccountRepository accounts;

    @Test
    void Unported_program_is_501_errorMessage() throws Exception {
        when(programs.commarea(any())).thenReturn(new Commarea());
        when(programs.call(eq("GETSCODE"), any())).thenThrow(new ProgramGateway.ProgramNotPortedException("GETSCODE"));
        mvc.perform(get("/sortCode")).andExpect(status().is(501))
                .andExpect(jsonPath("$.errorMessage").value("Program GETSCODE has no Java port yet"));
    }

    @Test
    void XFRFUN_SAME_abend_is_400_and_any_other_abend_500() throws Exception {
        when(programs.commarea(any())).thenReturn(new Commarea());
        when(programs.call(eq("XFRFUN"), any())).thenThrow(new ProgramGateway.ProgramAbendException("XFRFUN",
                new ProgramResult.Abend("SAME", "XFRFUN")));
        mvc.perform(put("/account/transfer/3").contentType(MediaType.APPLICATION_JSON)
                .content("{\"targetAccount\":3,\"amount\":10}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorMessage").value("Source and target accounts must be different"));
        when(programs.call(eq("XFRFUN"), any())).thenThrow(new ProgramGateway.ProgramAbendException("XFRFUN",
                new ProgramResult.Abend("HROL", "XFRFUN")));
        mvc.perform(put("/account/transfer/3").contentType(MediaType.APPLICATION_JSON)
                .content("{\"targetAccount\":4,\"amount\":10}")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.errorMessage").value("Program XFRFUN abended with code HROL"));
    }

    @Test
    void DBCRFUN_fail_codes_map_to_documented_statuses() throws Exception {
        when(programs.commarea(any())).thenAnswer(i -> new Commarea());
        String[][] cases = {{"1", "404", "Account 76 not found"}, {"2", "500", "Failed to debit account 76"},
            {"3", "400", "Insufficient funds in account 00000076"},
            {"4", "400", "Payments cannot be made to or from LOAN or MORTGAGE accounts"}};
        for (String[] c : cases) {
            when(programs.call(eq("DBCRFUN"), any()))
                    .thenReturn(new Commarea().set("N", "COMM-SUCCESS").set(c[0], "COMM-FAIL-CODE"));
            mvc.perform(put("/account/debit/76").contentType(MediaType.APPLICATION_JSON).content("{\"amount\":600}"))
                    .andExpect(status().is(Integer.parseInt(c[1]))).andExpect(jsonPath("$.errorMessage").value(c[2]));
        }
    }

    @Test
    void Missing_fields_are_rejected_before_any_program_runs() throws Exception {
        mvc.perform(put("/account/transfer/1").contentType(MediaType.APPLICATION_JSON).content("{\"amount\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorMessage").value("Target account and amount are required"));
        mvc.perform(put("/account/debit/1").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorMessage").value("Amount is null"));
        mvc.perform(put("/customer/1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"customerName\":\"Mr A B See\",\"customerAddress\":\"1 Road\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorMessage").value("Sort Code is null"));
    }

    @Test
    void Out_of_range_amounts_and_overlong_account_numbers_are_rejected_before_any_program_runs() throws Exception {
        mvc.perform(put("/account/credit/1").contentType(MediaType.APPLICATION_JSON).content("{\"amount\":1e999999}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorMessage").value("Amount is out of range"));
        mvc.perform(put("/account/transfer/1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"targetAccount\":2,\"amount\":9999999999.995}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorMessage").value("Amount is out of range"));
        mvc.perform(put("/account/transfer/1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"targetAccount\":2,\"amount\":1e-999999}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorMessage").value("Amount is out of range"));
        mvc.perform(put("/account/debit/123456789").contentType(MediaType.APPLICATION_JSON).content("{\"amount\":1}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorMessage").value("Account 123456789 not found"));
        mvc.perform(put("/account/transfer/1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"targetAccount\":123456789,\"amount\":1}")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorMessage").value("Target account number 123456789 cannot be found."));
        mvc.perform(put("/account/1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"sortCode\":\"987654\",\"accountType\":\"SAVING\",\"interestRate\":-1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorMessage").value("Interest rate cannot be greater than 9999.99%."));
        mvc.perform(put("/account/1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"sortCode\":\"987654\",\"accountType\":\"SAVING\",\"interestRate\":1.234}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorMessage")
                        .value("Interest rate cannot have more than 2 decimal places. 1.234"));
    }

    @Test
    void INQACCCU_query_failure_is_500_not_404() throws Exception {
        when(programs.commarea(any())).thenAnswer(i -> new Commarea());
        when(programs.call(eq("INQACCCU"), any())).thenReturn(new Commarea().set("N", "COMM-SUCCESS")
                .set("N", "CUSTOMER-FOUND").set("2", "COMM-FAIL-CODE"));
        mvc.perform(get("/account/retrieveByCustomerNumber/2")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.errorMessage").value("Accounts for customer 2 cannot be accessed"));
        when(programs.call(eq("INQACCCU"), any())).thenReturn(new Commarea().set("N", "COMM-SUCCESS")
                .set("N", "CUSTOMER-FOUND").set("1", "COMM-FAIL-CODE"));
        mvc.perform(get("/account/retrieveByCustomerNumber/2")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorMessage").value("Customer number 2 cannot be found."));
    }
}
