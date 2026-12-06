package com.fincore.transaction;
import jakarta.persistence.*;import java.time.Instant;import java.util.UUID;
@Entity @Table(name="idempotency_records")
public class IdempotencyRecord{
 @Id private UUID id;@Column(name="idempotency_key",nullable=false,unique=true,length=120)private String key;
 @Column(name="request_hash",nullable=false,length=64)private String requestHash;@Column(name="transaction_id",nullable=false)private UUID transactionId;@Column(name="created_at",nullable=false)private Instant createdAt;
 protected IdempotencyRecord(){}public IdempotencyRecord(String key,String hash,UUID tx){id=UUID.randomUUID();this.key=key;requestHash=hash;transactionId=tx;createdAt=Instant.now();}
 public String getRequestHash(){return requestHash;}public UUID getTransactionId(){return transactionId;}
}
