package com.fincore.account;
import jakarta.persistence.LockModeType;import org.springframework.data.jpa.repository.*;import org.springframework.data.repository.query.Param;import java.util.*;
public interface AccountRepository extends JpaRepository<Account,UUID>{
 org.springframework.data.domain.Page<Account> findByOwner_EmailIgnoreCase(String email,org.springframework.data.domain.Pageable pageable);
 Optional<Account> findByAccountNumberAndOwner_EmailIgnoreCase(String number,String email);
 Optional<Account> findByAccountNumber(String number);
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select a from Account a where a.accountNumber = :number") Optional<Account> lockByAccountNumber(@Param("number") String number);
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select a from Account a where a.accountNumber in :numbers order by a.accountNumber") List<Account> lockNumbers(@Param("numbers") Collection<String> numbers);
}
