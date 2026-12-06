package com.fincore.account;

import com.fincore.audit.AuditService;
import com.fincore.common.ApiException;
import com.fincore.user.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

@Service
public class AccountService {
    private final AccountRepository accounts;
    private final UserRepository users;
    private final AuditService audit;

    public AccountService(AccountRepository accounts, UserRepository users, AuditService audit) {
        this.accounts = accounts;
        this.users = users;
        this.audit = audit;
    }

    @Transactional
    public Account changeStatus(String accountNumber, String newStatus, String actorEmail) {
        var actor = users.findByEmailIgnoreCase(actorEmail)
                .orElseThrow(() -> ApiException.notFound("User not found"));
        Account account = accounts.lockByAccountNumber(accountNumber)
                .orElseThrow(() -> ApiException.notFound("Account not found"));

        String currentStatus = account.getStatus();
        validateStatusChange(currentStatus, newStatus, account.getBalance());
        if (currentStatus.equals(newStatus)) return account;

        account.changeStatus(newStatus);
        audit.record(actor.getId(), "ACCOUNT_STATUS_CHANGED", "ACCOUNT", accountNumber,
                "{\"from\":\"" + currentStatus + "\",\"to\":\"" + newStatus + "\"}");
        return account;
    }

    static void validateStatusChange(String currentStatus, String newStatus, java.math.BigDecimal balance) {
        if (!Set.of("ACTIVE", "FROZEN", "CLOSED").contains(newStatus)) {
            throw ApiException.badRequest("Account status must be ACTIVE, FROZEN, or CLOSED");
        }
        if (currentStatus.equals(newStatus)) return;
        if ("CLOSED".equals(currentStatus)) {
            throw new ApiException(HttpStatus.CONFLICT, "A closed account cannot be reopened");
        }
        if ("CLOSED".equals(newStatus) && balance.signum() != 0) {
            throw new ApiException(HttpStatus.CONFLICT, "Transfer the remaining balance before closing the account");
        }
    }
}
