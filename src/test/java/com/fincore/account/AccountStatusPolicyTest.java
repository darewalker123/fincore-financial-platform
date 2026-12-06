package com.fincore.account;

import com.fincore.common.ApiException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AccountStatusPolicyTest {
    @Test
    void allowsClosingAnAccountWithZeroBalance() {
        assertDoesNotThrow(() -> AccountService.validateStatusChange(
                "ACTIVE", "CLOSED", new BigDecimal("0.00")));
    }

    @Test
    void preventsClosingAnAccountWithRemainingBalance() {
        ApiException error = assertThrows(ApiException.class, () -> AccountService.validateStatusChange(
                "ACTIVE", "CLOSED", new BigDecimal("0.01")));

        assertEquals(409, error.status().value());
    }

    @Test
    void preventsReopeningAClosedAccount() {
        ApiException error = assertThrows(ApiException.class, () -> AccountService.validateStatusChange(
                "CLOSED", "ACTIVE", BigDecimal.ZERO));

        assertEquals(409, error.status().value());
    }
}
