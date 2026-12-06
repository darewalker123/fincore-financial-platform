package com.fincore.account;
import com.fincore.common.ApiException;import com.fincore.common.PageRequests;import com.fincore.user.UserRepository;import com.fincore.audit.AuditService;import jakarta.validation.Valid;import jakarta.validation.constraints.*;import org.springframework.security.access.prepost.PreAuthorize;import org.springframework.security.core.Authentication;import org.springframework.web.bind.annotation.*;import java.util.*;
import org.springframework.data.domain.*;
import io.swagger.v3.oas.annotations.Operation;import io.swagger.v3.oas.annotations.security.SecurityRequirement;import io.swagger.v3.oas.annotations.tags.Tag;
@RestController @RequestMapping("/api/v1/accounts") @SecurityRequirement(name="bearerAuth") @Tag(name="Accounts")
public class AccountController{
 public record CreateRequest(@Pattern(regexp="SAVINGS|CURRENT")String accountType){}
 public record StatusRequest(@NotBlank @Pattern(regexp="ACTIVE|FROZEN|CLOSED")String status){}
 public record AccountView(String accountNumber,String accountType,String status,String currency,java.math.BigDecimal balance){}
 public record PageView<T>(List<T> content,int page,int size,long totalElements,int totalPages,boolean last){}
 private final AccountRepository accounts;private final UserRepository users;private final AuditService audit;private final AccountService accountService;
 public AccountController(AccountRepository a,UserRepository u,AuditService audit,AccountService accountService){accounts=a;users=u;this.audit=audit;this.accountService=accountService;}
 @Operation(summary="Open an account",description="Creates a SAVINGS or CURRENT INR account owned by the authenticated customer.")
 @PostMapping AccountView create(@Valid @RequestBody CreateRequest r,Authentication auth){var owner=users.findByEmailIgnoreCase(auth.getName()).orElseThrow(()->ApiException.notFound("User not found"));String n;do{n="FC"+UUID.randomUUID().toString().replace("-","").substring(0,16).toUpperCase();}while(accounts.findByAccountNumber(n).isPresent());Account a=accounts.save(new Account(n,owner,r.accountType()));audit.record(owner.getId(),"ACCOUNT_CREATED","ACCOUNT",n,"{\"type\":\""+r.accountType()+"\"}");return view(a);}
 @Operation(summary="List my accounts",description="Returns a page of accounts owned by the authenticated customer.")
 @GetMapping PageView<AccountView> list(@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="50")int size,Authentication auth){Page<Account> results=accounts.findByOwner_EmailIgnoreCase(auth.getName(),PageRequests.of(page,size));Page<AccountView> mapped=results.map(AccountController::view);return pageView(mapped);}
 @Operation(summary="Get my account") @GetMapping("/{number}") AccountView get(@PathVariable String number,Authentication auth){return view(owned(number,auth));}
 @Operation(summary="Get account balance") @GetMapping("/{number}/balance") Map<String,Object> balance(@PathVariable String number,Authentication auth){Account a=owned(number,auth);return Map.of("accountNumber",a.getAccountNumber(),"currency",a.getCurrency(),"balance",a.getBalance());}
 @Operation(summary="Change account status",description="OPERATIONS and ADMIN only. Closing requires a zero balance; CLOSED accounts cannot be reopened.") @PatchMapping("/{number}/status") @PreAuthorize("hasAnyRole('OPERATIONS','ADMIN')") AccountView changeStatus(@PathVariable String number,@Valid @RequestBody StatusRequest request,Authentication auth){return view(accountService.changeStatus(number,request.status(),auth.getName()));}
 private Account owned(String n,Authentication a){return accounts.findByAccountNumberAndOwner_EmailIgnoreCase(n,a.getName()).orElseThrow(()->ApiException.notFound("Account not found"));}
 static <T> PageView<T> pageView(Page<T> page){return new PageView<>(page.getContent(),page.getNumber(),page.getSize(),page.getTotalElements(),page.getTotalPages(),page.isLast());}
 static AccountView view(Account a){return new AccountView(a.getAccountNumber(),a.getAccountType(),a.getStatus(),a.getCurrency(),a.getBalance());}
}
