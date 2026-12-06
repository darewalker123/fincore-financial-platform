package com.fincore.reconciliation;
import org.springframework.data.jpa.repository.JpaRepository;import java.util.*;
interface BatchRepository extends JpaRepository<ReconciliationBatch,UUID>{org.springframework.data.domain.Page<ReconciliationBatch> findAllByOrderByCreatedAtDesc(org.springframework.data.domain.Pageable pageable);}
interface ExternalRepository extends JpaRepository<ExternalTransaction,UUID>{List<ExternalTransaction> findByBatchIdOrderByRowNumber(UUID id);}
interface ResultRepository extends JpaRepository<ReconciliationResult,UUID>{List<ReconciliationResult> findByBatchId(UUID id);}
