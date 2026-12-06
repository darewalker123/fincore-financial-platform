package com.fincore.transaction;
import jakarta.persistence.*;import java.math.BigDecimal;import java.time.Instant;import java.util.UUID;
@Entity @Table(name="financial_transactions")
public class FinancialTransaction{
 @Id private UUID id;@Column(nullable=false,length=20)private String type;@Column(nullable=false,length=20)private String status;
 @Column(nullable=false,precision=19,scale=2)private BigDecimal amount;@Column(nullable=false,length=3)private String currency;
 @Column(name="source_account_id")private UUID sourceAccountId;@Column(name="destination_account_id")private UUID destinationAccountId;
 @Column(name="reversal_of")private UUID reversalOf;
 @Column(name="created_by",nullable=false)private UUID createdBy;@Column(name="created_at",nullable=false)private Instant createdAt;
 protected FinancialTransaction(){}
 public FinancialTransaction(String type,BigDecimal amount,String currency,UUID source,UUID destination,UUID actor){id=UUID.randomUUID();this.type=type;status="POSTED";this.amount=amount;this.currency=currency;sourceAccountId=source;destinationAccountId=destination;createdBy=actor;createdAt=Instant.now();}
 public FinancialTransaction(String type,BigDecimal amount,String currency,UUID source,UUID destination,UUID actor,UUID reversalOf){this(type,amount,currency,source,destination,actor);this.reversalOf=reversalOf;}
 public UUID getId(){return id;}public String getType(){return type;}public String getStatus(){return status;}public BigDecimal getAmount(){return amount;}public String getCurrency(){return currency;}public UUID getSourceAccountId(){return sourceAccountId;}public UUID getDestinationAccountId(){return destinationAccountId;}public UUID getReversalOf(){return reversalOf;}public Instant getCreatedAt(){return createdAt;}
}
