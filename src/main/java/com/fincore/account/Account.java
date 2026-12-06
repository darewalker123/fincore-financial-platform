package com.fincore.account;
import com.fincore.user.User;import jakarta.persistence.*;import java.math.BigDecimal;import java.time.Instant;import java.util.UUID;
@Entity @Table(name="accounts")
public class Account {
 @Id private UUID id;@Column(name="account_number",nullable=false,unique=true,length=24)private String accountNumber;
 @ManyToOne(fetch=FetchType.LAZY)@JoinColumn(name="owner_id",nullable=false)private User owner;
 @Column(name="account_type",nullable=false,length=20)private String accountType;@Column(nullable=false,length=20)private String status;
 @Column(nullable=false,length=3)private String currency;@Column(nullable=false,precision=19,scale=2)private BigDecimal balance;
 @Column(name="created_at",nullable=false)private Instant createdAt;
 protected Account(){}
 public Account(String number,User owner,String type){id=UUID.randomUUID();accountNumber=number;this.owner=owner;accountType=type;status="ACTIVE";currency="INR";balance=BigDecimal.ZERO.setScale(2);createdAt=Instant.now();}
 public UUID getId(){return id;}public String getAccountNumber(){return accountNumber;}public User getOwner(){return owner;}public String getAccountType(){return accountType;}public String getStatus(){return status;}public String getCurrency(){return currency;}public BigDecimal getBalance(){return balance;}
 void changeStatus(String status){this.status=status;}
 public void credit(BigDecimal amount){balance=balance.add(amount);}public void debit(BigDecimal amount){balance=balance.subtract(amount);}
}
