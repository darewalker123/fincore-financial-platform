package com.fincore.ledger;
import jakarta.persistence.*;import java.math.BigDecimal;import java.time.Instant;import java.util.UUID;
@Entity @Table(name="ledger_entries")
public class LedgerEntry{
 @Id private UUID id;@Column(name="transaction_id",nullable=false)private UUID transactionId;@Column(name="account_ref",nullable=false)private String accountRef;@Column(name="entry_type",nullable=false)private String entryType;@Column(nullable=false,precision=19,scale=2)private BigDecimal amount;@Column(name="created_at",nullable=false)private Instant createdAt;
 protected LedgerEntry(){}public LedgerEntry(UUID tx,String ref,String type,BigDecimal amount){id=UUID.randomUUID();transactionId=tx;accountRef=ref;entryType=type;this.amount=amount;createdAt=Instant.now();}
 public UUID getId(){return id;}public UUID getTransactionId(){return transactionId;}public String getAccountRef(){return accountRef;}public String getEntryType(){return entryType;}public BigDecimal getAmount(){return amount;}public Instant getCreatedAt(){return createdAt;}
}
