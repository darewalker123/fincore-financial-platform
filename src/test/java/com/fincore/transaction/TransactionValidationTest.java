package com.fincore.transaction;

import com.fincore.common.ApiException;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TransactionValidationTest {
 @Test void rejectsNonPositiveAmounts() {
  assertThrows(ApiException.class, () -> TransactionService.validateAmount(BigDecimal.ZERO));
  assertThrows(ApiException.class, () -> TransactionService.validateAmount(new BigDecimal("-0.01")));
 }
 @Test void rejectsAmountsWithFractionalCents() {
  assertThrows(ApiException.class, () -> TransactionService.validateAmount(new BigDecimal("1.001")));
  assertDoesNotThrow(() -> TransactionService.validateAmount(new BigDecimal("1.00")));
 }
}
