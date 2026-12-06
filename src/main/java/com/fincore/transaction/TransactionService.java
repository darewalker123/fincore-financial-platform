package com.fincore.transaction;

import com.fincore.account.*;import com.fincore.common.ApiException;import com.fincore.ledger.*;import com.fincore.user.*;import com.fincore.audit.AuditService;
import org.springframework.http.HttpStatus;import org.springframework.stereotype.Service;import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import java.math.BigDecimal;import java.nio.charset.StandardCharsets;import java.security.MessageDigest;import java.util.*;

@Service
public class TransactionService{
 private static final String CLEARING="SYS:SETTLEMENT";
 private final AccountRepository accounts;private final TransactionRepository transactions;private final LedgerRepository ledger;private final IdempotencyRepository idempotency;private final UserRepository users;private final JdbcTemplate jdbc;private final AuditService audit;
 public TransactionService(AccountRepository a,TransactionRepository t,LedgerRepository l,IdempotencyRepository i,UserRepository u,JdbcTemplate jdbc,AuditService audit){accounts=a;transactions=t;ledger=l;idempotency=i;users=u;this.jdbc=jdbc;this.audit=audit;}
 @Transactional public FinancialTransaction execute(String type,String source,String destination,BigDecimal amount,String actorEmail,String key){
  validateAmount(amount);User actor=users.findByEmailIgnoreCase(actorEmail).orElseThrow(()->ApiException.notFound("User not found"));
  String hash=hash(type+"|"+source+"|"+destination+"|"+amount.setScale(2).toPlainString()+"|"+actor.getId());
  if(key!=null){if(key.isBlank()||key.length()>120)throw ApiException.badRequest("Invalid X-Idempotency-Key");jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))::text",String.class,key);var old=idempotency.findByKey(key);if(old.isPresent()){if(!old.get().getRequestHash().equals(hash))throw new ApiException(HttpStatus.CONFLICT,"Idempotency key was already used for a different request");return transactions.findById(old.get().getTransactionId()).orElseThrow();}}
  if("TRANSFER".equals(type)&&Objects.equals(source,destination))throw ApiException.badRequest("Source and destination accounts must differ");
  List<String> numbers=new ArrayList<>();if(source!=null)numbers.add(source);if(destination!=null)numbers.add(destination);
  Map<String,Account> locked=new HashMap<>();for(Account a:accounts.lockNumbers(numbers))locked.put(a.getAccountNumber(),a);
  Account from=source==null?null:locked.get(source),to=destination==null?null:locked.get(destination);
  if((source!=null&&from==null)||(destination!=null&&to==null))throw ApiException.notFound("Account not found");
  if(from!=null)authorize(from,actorEmail);if(to!=null)authorize(to,actorEmail);
  if(from!=null)checkActive(from);if(to!=null)checkActive(to);if(from!=null&&to!=null&&!from.getCurrency().equals(to.getCurrency()))throw ApiException.badRequest("Account currencies do not match");
  if(from!=null&&from.getBalance().compareTo(amount)<0)throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,"Insufficient funds");
  if(from!=null)from.debit(amount);if(to!=null)to.credit(amount);
  String currency=from!=null?from.getCurrency():to.getCurrency();
  FinancialTransaction tx=transactions.save(new FinancialTransaction(type,amount,currency,from==null?null:from.getId(),to==null?null:to.getId(),actor.getId()));
  List<LedgerEntry> entries=new ArrayList<>();
  switch(type){case "DEPOSIT"->{entries.add(new LedgerEntry(tx.getId(),CLEARING,"DEBIT",amount));entries.add(new LedgerEntry(tx.getId(),to.getAccountNumber(),"CREDIT",amount));}
   case "WITHDRAWAL"->{entries.add(new LedgerEntry(tx.getId(),from.getAccountNumber(),"DEBIT",amount));entries.add(new LedgerEntry(tx.getId(),CLEARING,"CREDIT",amount));}
   case "TRANSFER"->{entries.add(new LedgerEntry(tx.getId(),from.getAccountNumber(),"DEBIT",amount));entries.add(new LedgerEntry(tx.getId(),to.getAccountNumber(),"CREDIT",amount));}
   default->throw ApiException.badRequest("Unsupported transaction type");}
  BigDecimal debits=entries.stream().filter(e->e.getEntryType().equals("DEBIT")).map(LedgerEntry::getAmount).reduce(BigDecimal.ZERO,BigDecimal::add);
  BigDecimal credits=entries.stream().filter(e->e.getEntryType().equals("CREDIT")).map(LedgerEntry::getAmount).reduce(BigDecimal.ZERO,BigDecimal::add);
  if(debits.compareTo(credits)!=0)throw new IllegalStateException("Ledger transaction is not balanced");ledger.saveAll(entries);
  if(key!=null)idempotency.save(new IdempotencyRecord(key,hash,tx.getId()));audit.record(actor.getId(),type,"TRANSACTION",tx.getId().toString(),"{\"amount\":\""+amount.toPlainString()+"\",\"currency\":\""+currency+"\"}");return tx;
 }
 @Transactional public FinancialTransaction reverse(UUID originalId,String actorEmail,String key){
  User actor=users.findByEmailIgnoreCase(actorEmail).orElseThrow(()->ApiException.notFound("User not found"));
  String requestHash=hash("REVERSAL|"+originalId+"|"+actor.getId());
  if(key!=null){if(key.isBlank()||key.length()>120)throw ApiException.badRequest("Invalid X-Idempotency-Key");jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))::text",String.class,key);var existing=idempotency.findByKey(key);if(existing.isPresent()){if(!existing.get().getRequestHash().equals(requestHash))throw new ApiException(HttpStatus.CONFLICT,"Idempotency key was already used for a different request");return transactions.findById(existing.get().getTransactionId()).orElseThrow();}}
  FinancialTransaction original=transactions.lockById(originalId).orElseThrow(()->ApiException.notFound("Transaction not found"));
  if("REVERSAL".equals(original.getType()))throw new ApiException(HttpStatus.CONFLICT,"A reversal cannot itself be reversed");
  if(!"POSTED".equals(original.getStatus()))throw new ApiException(HttpStatus.CONFLICT,"Only posted transactions can be reversed");
  Account originalSource=original.getSourceAccountId()==null?null:accounts.findById(original.getSourceAccountId()).orElseThrow(()->ApiException.notFound("Account not found"));
  Account originalDestination=original.getDestinationAccountId()==null?null:accounts.findById(original.getDestinationAccountId()).orElseThrow(()->ApiException.notFound("Account not found"));
  if((originalSource==null||!originalSource.getOwner().getEmail().equalsIgnoreCase(actorEmail))&&(originalDestination==null||!originalDestination.getOwner().getEmail().equalsIgnoreCase(actorEmail)))throw ApiException.notFound("Transaction not found");
  var prior=transactions.findByReversalOf(original.getId());if(prior.isPresent()){if(key!=null)idempotency.save(new IdempotencyRecord(key,requestHash,prior.get().getId()));return prior.get();}
  List<String> numbers=new ArrayList<>();if(originalSource!=null)numbers.add(originalSource.getAccountNumber());if(originalDestination!=null)numbers.add(originalDestination.getAccountNumber());
  Map<String,Account> locked=new HashMap<>();for(Account account:accounts.lockNumbers(numbers))locked.put(account.getAccountNumber(),account);
  Account reverseFrom="DEPOSIT".equals(original.getType())?locked.get(originalDestination.getAccountNumber()):"TRANSFER".equals(original.getType())?locked.get(originalDestination.getAccountNumber()):null;
  Account reverseTo="WITHDRAWAL".equals(original.getType())?locked.get(originalSource.getAccountNumber()):"TRANSFER".equals(original.getType())?locked.get(originalSource.getAccountNumber()):null;
  if(reverseFrom!=null)checkActive(reverseFrom);if(reverseTo!=null)checkActive(reverseTo);
  BigDecimal amount=original.getAmount();if(reverseFrom!=null&&reverseFrom.getBalance().compareTo(amount)<0)throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,"Insufficient funds to reverse this transaction");
  if(reverseFrom!=null)reverseFrom.debit(amount);if(reverseTo!=null)reverseTo.credit(amount);
  FinancialTransaction reversal=transactions.save(new FinancialTransaction("REVERSAL",amount,original.getCurrency(),reverseFrom==null?null:reverseFrom.getId(),reverseTo==null?null:reverseTo.getId(),actor.getId(),original.getId()));
  List<LedgerEntry> entries=reversalEntries(reversal.getId(),original.getType(),originalSource==null?null:originalSource.getAccountNumber(),originalDestination==null?null:originalDestination.getAccountNumber(),amount);
  BigDecimal debits=entries.stream().filter(e->"DEBIT".equals(e.getEntryType())).map(LedgerEntry::getAmount).reduce(BigDecimal.ZERO,BigDecimal::add);BigDecimal credits=entries.stream().filter(e->"CREDIT".equals(e.getEntryType())).map(LedgerEntry::getAmount).reduce(BigDecimal.ZERO,BigDecimal::add);
  if(debits.compareTo(credits)!=0)throw new IllegalStateException("Reversal ledger transaction is not balanced");ledger.saveAll(entries);
  if(key!=null)idempotency.save(new IdempotencyRecord(key,requestHash,reversal.getId()));audit.record(actor.getId(),"TRANSACTION_REVERSED","TRANSACTION",reversal.getId().toString(),"{\"reversesTransactionId\":\""+original.getId()+"\",\"amount\":\""+amount.toPlainString()+"\"}");return reversal;
 }
 static List<LedgerEntry> reversalEntries(UUID reversalId,String originalType,String source,String destination,BigDecimal amount){return switch(originalType){case "DEPOSIT"->List.of(new LedgerEntry(reversalId,destination,"DEBIT",amount),new LedgerEntry(reversalId,CLEARING,"CREDIT",amount));case "WITHDRAWAL"->List.of(new LedgerEntry(reversalId,CLEARING,"DEBIT",amount),new LedgerEntry(reversalId,source,"CREDIT",amount));case "TRANSFER"->List.of(new LedgerEntry(reversalId,destination,"DEBIT",amount),new LedgerEntry(reversalId,source,"CREDIT",amount));default->throw ApiException.badRequest("This transaction type cannot be reversed");};}
 private void authorize(Account a,String email){if(!a.getOwner().getEmail().equalsIgnoreCase(email))throw ApiException.notFound("Account not found");}
 private void checkActive(Account a){if(!"ACTIVE".equals(a.getStatus()))throw ApiException.badRequest("Account is not active");}
 static void validateAmount(BigDecimal a){if(a==null||a.signum()<=0||a.scale()>2||a.precision()>19)throw ApiException.badRequest("Amount must be positive and have at most two decimal places");}
 private String hash(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
 @Transactional(readOnly=true) public FinancialTransaction findOwned(UUID id,String email){FinancialTransaction t=transactions.findById(id).orElseThrow(()->ApiException.notFound("Transaction not found"));boolean owned=accounts.findById(Optional.ofNullable(t.getSourceAccountId()).orElse(t.getDestinationAccountId())).map(a->a.getOwner().getEmail().equalsIgnoreCase(email)).orElse(false);if(t.getSourceAccountId()!=null&&t.getDestinationAccountId()!=null)owned=owned||accounts.findById(t.getDestinationAccountId()).map(a->a.getOwner().getEmail().equalsIgnoreCase(email)).orElse(false);if(!owned)throw ApiException.notFound("Transaction not found");return t;}
 @Transactional(readOnly=true) public org.springframework.data.domain.Page<FinancialTransaction> forAccount(String number,String email,org.springframework.data.domain.Pageable pageable){Account a=accounts.findByAccountNumberAndOwner_EmailIgnoreCase(number,email).orElseThrow(()->ApiException.notFound("Account not found"));return transactions.findBySourceAccountIdOrDestinationAccountId(a.getId(),a.getId(),pageable);}
}
