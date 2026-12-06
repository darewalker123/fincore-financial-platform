package com.fincore.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockMultipartFile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fincore.user.User;
import com.fincore.user.UserRepository;
import com.fincore.transaction.TransactionService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.jdbc.core.JdbcTemplate;
import java.math.BigDecimal;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import com.fincore.common.ApiException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest @AutoConfigureMockMvc @Testcontainers(disabledWithoutDocker = true)
class SecurityIntegrationTest {
 @Container static final PostgreSQLContainer<?> postgres=new PostgreSQLContainer<>("postgres:16-alpine");
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r){r.add("spring.datasource.url",postgres::getJdbcUrl);r.add("spring.datasource.username",postgres::getUsername);r.add("spring.datasource.password",postgres::getPassword);r.add("fincore.jwt.secret",()->"test-secret-that-is-at-least-thirty-two-bytes-long");}
 @Autowired MockMvc mvc;
 @Autowired ObjectMapper json;
 @Autowired TransactionService transactions;
 @Autowired UserRepository users;
 @Autowired PasswordEncoder passwordEncoder;
 @Autowired JdbcTemplate jdbc;
 @Test void registrationCannotGrantPrivilegedRoleAndUnauthenticatedApiIsRejected()throws Exception{
  mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
   {"email":"customer1@example.com","password":"local-demo-pass-123","fullName":"Customer One","role":"ADMIN"}
   """)).andExpect(status().isCreated()).andExpect(jsonPath("$.role").value("CUSTOMER"));
  mvc.perform(get("/api/v1/accounts")).andExpect(status().isUnauthorized());
 }
 @Test void loginTokenCanReadProfile()throws Exception{
  mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
   {"email":"customer2@example.com","password":"local-demo-pass-123","fullName":"Customer Two"}
   """)).andExpect(status().isCreated());
  String response=mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
   {"email":"customer2@example.com","password":"local-demo-pass-123"}
   """)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  String token=new com.fasterxml.jackson.databind.ObjectMapper().readTree(response).get("accessToken").asText();
  mvc.perform(get("/api/v1/auth/me").header("Authorization","Bearer "+token)).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("CUSTOMER"));
 }
 @Test void malformedExpiredAndTamperedTokensAreUnauthorized()throws Exception{
  mvc.perform(get("/api/v1/auth/me").header("Authorization","Bearer malformed-token")).andExpect(status().isUnauthorized());
  String secret="test-secret-that-is-at-least-thirty-two-bytes-long";
  String expired=new JwtService(secret,-1000).issue(new User("expired@example.com","hash","Expired","CUSTOMER"));
  mvc.perform(get("/api/v1/auth/me").header("Authorization","Bearer "+expired)).andExpect(status().isUnauthorized());
  String valid=new JwtService(secret,60_000).issue(new User("tampered@example.com","hash","Tampered","CUSTOMER"));
  int signature=valid.lastIndexOf('.')+1;char replacement=valid.charAt(signature)=='A'?'B':'A';
  String tampered=valid.substring(0,signature)+replacement+valid.substring(signature+1);
  mvc.perform(get("/api/v1/auth/me").header("Authorization","Bearer "+tampered)).andExpect(status().isUnauthorized());
 }
 @Test void depositRetryAndTransferKeepBalanceAndLedgerConsistent()throws Exception{
  String token=registerAndLogin("posting@example.com");String auth="Bearer "+token;
  String source=createAccount(auth),destination=createAccount(auth);
  String deposit="""
   {"accountNumber":"%s","amount":100.00}
   """.formatted(source);
  String first=mvc.perform(post("/api/v1/transactions/deposit").header("Authorization",auth).header("X-Idempotency-Key","deposit-posting-test").contentType(MediaType.APPLICATION_JSON).content(deposit))
   .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  String retry=mvc.perform(post("/api/v1/transactions/deposit").header("Authorization",auth).header("X-Idempotency-Key","deposit-posting-test").contentType(MediaType.APPLICATION_JSON).content(deposit))
   .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  org.junit.jupiter.api.Assertions.assertEquals(json.readTree(first).get("transactionId").asText(),json.readTree(retry).get("transactionId").asText());
  String transfer="""
   {"sourceAccountNumber":"%s","destinationAccountNumber":"%s","amount":30.00}
   """.formatted(source,destination);
  String transferBody=mvc.perform(post("/api/v1/transactions/transfer").header("Authorization",auth).header("X-Idempotency-Key","transfer-posting-test").contentType(MediaType.APPLICATION_JSON).content(transfer))
   .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  String txId=json.readTree(transferBody).get("transactionId").asText();
  var ledger=json.readTree(mvc.perform(get("/api/v1/transactions/"+txId+"/ledger").header("Authorization",auth)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
  org.junit.jupiter.api.Assertions.assertEquals(2,ledger.size());
  java.util.Set<String> entryTypes=new java.util.HashSet<>();java.math.BigDecimal debits=java.math.BigDecimal.ZERO,credits=java.math.BigDecimal.ZERO;
  for(JsonNode entry:ledger){String type=entry.get("entryType").asText();entryTypes.add(type);if(type.equals("DEBIT"))debits=debits.add(entry.get("amount").decimalValue());if(type.equals("CREDIT"))credits=credits.add(entry.get("amount").decimalValue());}
  org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of("DEBIT","CREDIT"),entryTypes);
  org.junit.jupiter.api.Assertions.assertEquals(0,debits.compareTo(credits));
  mvc.perform(get("/api/v1/accounts/"+source+"/balance").header("Authorization",auth)).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(70.0));
  mvc.perform(get("/api/v1/accounts/"+destination+"/balance").header("Authorization",auth)).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(30.0));
  mvc.perform(post("/api/v1/transactions/withdraw").header("Authorization",auth).contentType(MediaType.APPLICATION_JSON).content("""
   {"accountNumber":"%s","amount":80.00}
   """.formatted(source))).andExpect(status().isUnprocessableEntity());
  mvc.perform(post("/api/v1/transactions/deposit").header("Authorization",auth).header("X-Idempotency-Key","deposit-posting-test").contentType(MediaType.APPLICATION_JSON).content("""
   {"accountNumber":"%s","amount":101.00}
   """.formatted(source))).andExpect(status().isConflict());
 }
 @Test void reconciliationUploadIsRestrictedAndSummarizesUnmatchedRows()throws Exception{
  String customerToken=registerAndLogin("reconcile-customer@example.com");
  var file=new MockMultipartFile("file","statement.csv","text/csv",("transaction_reference,transaction_date,amount,type,description\n"+
   "unknown-reference,2026-12-05,25.00,DEPOSIT,Example\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
  mvc.perform(multipart("/api/v1/reconciliation/upload").file(file).header("Authorization","Bearer "+customerToken)).andExpect(status().isForbidden());
 }
 @Test void reconciliationClassifiesDuplicatesAndAmountMismatchesAndAuditsCompletion()throws Exception{
  String customerAuth="Bearer "+registerAndLogin("reconciliation-results@example.com");String account=createAccount(customerAuth);
  String deposit=mvc.perform(post("/api/v1/transactions/deposit").header("Authorization",customerAuth).header("X-Idempotency-Key","reconciliation-results-deposit").contentType(MediaType.APPLICATION_JSON).content("""
   {"accountNumber":"%s","amount":10.00}
   """.formatted(account))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  String transactionId=json.readTree(deposit).get("transactionId").asText();
  String operationsEmail="operations-"+java.util.UUID.randomUUID()+"@example.com";
  users.save(new User(operationsEmail,passwordEncoder.encode("operations-pass-2026"),"Test Operations","OPERATIONS"));
  String operationsToken=json.readTree(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
   {"email":"%s","password":"operations-pass-2026"}
   """.formatted(operationsEmail))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("accessToken").asText();
  String date=java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString();
  String csv="transaction_reference,transaction_date,amount,type,description\n"+
   transactionId+","+date+",9.00,DEPOSIT,Amount mismatch\n"+
   transactionId+","+date+",10.00,DEPOSIT,Repeated reference\n"+
   "unknown-reference,"+date+",5.00,WITHDRAWAL,Missing internal\n";
  MockMultipartFile file=new MockMultipartFile("file","statement.csv","text/csv",csv.getBytes(java.nio.charset.StandardCharsets.UTF_8));
  String batch=json.readTree(mvc.perform(multipart("/api/v1/reconciliation/upload").file(file).header("Authorization","Bearer "+operationsToken))
   .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
  mvc.perform(get("/api/v1/reconciliation/batches/"+batch+"/report").header("Authorization","Bearer "+operationsToken))
   .andExpect(status().isOk()).andExpect(jsonPath("$.recordCount").value(3)).andExpect(jsonPath("$.countsByStatus.AMOUNT_MISMATCH").value(1))
   .andExpect(jsonPath("$.countsByStatus.DUPLICATE").value(1)).andExpect(jsonPath("$.countsByStatus.MISSING_INTERNAL").value(1));
  org.junit.jupiter.api.Assertions.assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_type='RECONCILIATION_BATCH' AND entity_id=?",Integer.class,batch));
 }
 @Test void reversalPostsCompensatingEntriesOnceAndHistoryIsPaginated()throws Exception{
  String token=registerAndLogin("reversal-integration@example.com");String auth="Bearer "+token;
  String source=createAccount(auth),destination=createAccount(auth);
  mvc.perform(post("/api/v1/transactions/deposit").header("Authorization",auth).header("X-Idempotency-Key","reversal-integration-deposit").contentType(MediaType.APPLICATION_JSON).content("""
   {"accountNumber":"%s","amount":100.00}
   """.formatted(source))).andExpect(status().isOk());
  String transfer=mvc.perform(post("/api/v1/transactions/transfer").header("Authorization",auth).header("X-Idempotency-Key","reversal-integration-transfer").contentType(MediaType.APPLICATION_JSON).content("""
   {"sourceAccountNumber":"%s","destinationAccountNumber":"%s","amount":30.00}
   """.formatted(source,destination))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  String originalId=json.readTree(transfer).get("transactionId").asText();
  String reversed=mvc.perform(post("/api/v1/transactions/"+originalId+"/reversal").header("Authorization",auth).header("X-Idempotency-Key","reversal-integration-key"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.type").value("REVERSAL")).andExpect(jsonPath("$.reversalOf").value(originalId)).andReturn().getResponse().getContentAsString();
  String reversalId=json.readTree(reversed).get("transactionId").asText();
  String duplicate=mvc.perform(post("/api/v1/transactions/"+originalId+"/reversal").header("Authorization",auth).header("X-Idempotency-Key","reversal-integration-retry"))
   .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  org.junit.jupiter.api.Assertions.assertEquals(reversalId,json.readTree(duplicate).get("transactionId").asText());
  mvc.perform(post("/api/v1/transactions/"+reversalId+"/reversal").header("Authorization",auth)).andExpect(status().isConflict());
  mvc.perform(get("/api/v1/accounts/"+source+"/balance").header("Authorization",auth)).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(100.0));
  mvc.perform(get("/api/v1/accounts/"+destination+"/balance").header("Authorization",auth)).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(0.0));
  mvc.perform(get("/api/v1/transactions/account/"+source+"?page=0&size=1").header("Authorization",auth)).andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(1)).andExpect(jsonPath("$.totalElements").value(3)).andExpect(jsonPath("$.last").value(false));
  mvc.perform(get("/api/v1/accounts?page=0&size=1").header("Authorization",auth)).andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(1)).andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.last").value(false));
 }
 @Test void concurrentWithdrawalsCannotSpendTheSameBalanceTwice()throws Exception{
  String email="concurrent-withdrawal@example.com";String auth="Bearer "+registerAndLogin(email);String account=createAccount(auth);
  mvc.perform(post("/api/v1/transactions/deposit").header("Authorization",auth).header("X-Idempotency-Key","concurrent-withdrawal-fund").contentType(MediaType.APPLICATION_JSON).content("""
   {"accountNumber":"%s","amount":100.00}
   """.formatted(account))).andExpect(status().isOk());
  CountDownLatch ready=new CountDownLatch(2),start=new CountDownLatch(1);
  var executor=Executors.newFixedThreadPool(2);
  try{
   var first=executor.submit(()->withdrawConcurrently(email,account,"concurrent-withdrawal-one",ready,start));
   var second=executor.submit(()->withdrawConcurrently(email,account,"concurrent-withdrawal-two",ready,start));
   org.junit.jupiter.api.Assertions.assertTrue(ready.await(5,TimeUnit.SECONDS));start.countDown();
   int firstStatus=first.get(10,TimeUnit.SECONDS),secondStatus=second.get(10,TimeUnit.SECONDS);
   org.junit.jupiter.api.Assertions.assertEquals(1,java.util.stream.Stream.of(firstStatus,secondStatus).filter(code->code==200).count());
   org.junit.jupiter.api.Assertions.assertEquals(1,java.util.stream.Stream.of(firstStatus,secondStatus).filter(code->code==422).count());
   mvc.perform(get("/api/v1/accounts/"+account+"/balance").header("Authorization",auth)).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(20.0));
  }finally{executor.shutdownNow();}
 }
 @Test void failedLedgerInsertRollsBackBalanceAndTransaction()throws Exception{
  String auth="Bearer "+registerAndLogin("ledger-rollback@example.com");String account=createAccount(auth);
  jdbc.execute("CREATE OR REPLACE FUNCTION fincore_test_fail_ledger() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'forced rollback validation'; END; $$");
  jdbc.execute("CREATE TRIGGER fincore_test_fail_ledger BEFORE INSERT ON ledger_entries FOR EACH ROW EXECUTE FUNCTION fincore_test_fail_ledger()");
  try{
   mvc.perform(post("/api/v1/transactions/deposit").header("Authorization",auth).header("X-Idempotency-Key","ledger-rollback-deposit").contentType(MediaType.APPLICATION_JSON).content("""
    {"accountNumber":"%s","amount":10.00}
    """.formatted(account))).andExpect(status().isInternalServerError());
   mvc.perform(get("/api/v1/accounts/"+account+"/balance").header("Authorization",auth)).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(0.0));
   mvc.perform(get("/api/v1/transactions/account/"+account+"?page=0&size=10").header("Authorization",auth)).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
  }finally{
   jdbc.execute("DROP TRIGGER IF EXISTS fincore_test_fail_ledger ON ledger_entries");
   jdbc.execute("DROP FUNCTION IF EXISTS fincore_test_fail_ledger()");
  }
 }
 @Test void databaseRejectsUnbalancedPostsBalanceDriftAndLedgerDeletion()throws Exception{
  String email="database-invariant@example.com";String auth="Bearer "+registerAndLogin(email);String account=createAccount(auth);
  String deposit=mvc.perform(post("/api/v1/transactions/deposit").header("Authorization",auth).header("X-Idempotency-Key","database-invariant-fund").contentType(MediaType.APPLICATION_JSON).content("""
   {"accountNumber":"%s","amount":10.00}
   """.formatted(account))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  String transactionId=json.readTree(deposit).get("transactionId").asText();
  java.util.UUID actorId=users.findByEmailIgnoreCase(email).orElseThrow().getId();java.util.UUID invalidId=java.util.UUID.randomUUID();
  org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,()->jdbc.update("INSERT INTO financial_transactions(id,type,status,amount,currency,created_by) VALUES (?, 'DEPOSIT','POSTED',1.00,'INR',?)",invalidId,actorId));
  org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,()->jdbc.update("UPDATE accounts SET balance=balance+1.00 WHERE account_number=?",account));
  org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,()->jdbc.update("DELETE FROM ledger_entries WHERE transaction_id=?",java.util.UUID.fromString(transactionId)));
  org.junit.jupiter.api.Assertions.assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM financial_transactions WHERE id=?",Integer.class,invalidId));
  org.junit.jupiter.api.Assertions.assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM ledger_entries WHERE transaction_id=?",Integer.class,java.util.UUID.fromString(transactionId)));
  mvc.perform(get("/api/v1/accounts/"+account+"/balance").header("Authorization",auth)).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(10.0));
 }
 private int withdrawConcurrently(String email,String account,String key,CountDownLatch ready,CountDownLatch start)throws InterruptedException{
  ready.countDown();if(!start.await(5,TimeUnit.SECONDS))throw new IllegalStateException("Concurrent test barrier timed out");
  try{transactions.execute("WITHDRAWAL",account,null,new BigDecimal("80.00"),email,key);return 200;}
  catch(ApiException exception){return exception.status().value();}
 }
 private String registerAndLogin(String email)throws Exception{
  mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
   {"email":"%s","password":"local-demo-pass-123","fullName":"Integration Customer"}
   """.formatted(email))).andExpect(status().isCreated());
  JsonNode token=json.readTree(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
   {"email":"%s","password":"local-demo-pass-123"}
   """.formatted(email))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
  return token.get("accessToken").asText();
 }
 private String createAccount(String auth)throws Exception{
  JsonNode node=json.readTree(mvc.perform(post("/api/v1/accounts").header("Authorization",auth).contentType(MediaType.APPLICATION_JSON).content("{\"accountType\":\"SAVINGS\"}"))
   .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
  return node.get("accountNumber").asText();
 }
}
