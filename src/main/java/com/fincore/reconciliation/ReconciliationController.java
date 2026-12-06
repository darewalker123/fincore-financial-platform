package com.fincore.reconciliation;
import org.springframework.security.access.prepost.PreAuthorize;import org.springframework.security.core.Authentication;import org.springframework.web.bind.annotation.*;import org.springframework.web.multipart.MultipartFile;import java.util.*;import java.util.stream.Collectors;import org.springframework.data.domain.*;import com.fincore.common.PageRequests;
import io.swagger.v3.oas.annotations.Operation;import io.swagger.v3.oas.annotations.security.SecurityRequirement;import io.swagger.v3.oas.annotations.tags.Tag;
@RestController @RequestMapping("/api/v1/reconciliation") @PreAuthorize("hasAnyRole('OPERATIONS','ADMIN')") @SecurityRequirement(name="bearerAuth") @Tag(name="Reconciliation",description="OPERATIONS and ADMIN only")
public class ReconciliationController{
 public record BatchView(UUID id,String status,java.time.Instant createdAt,String originalFilename){}
 public record ResultView(UUID id,UUID externalTransactionId,UUID internalTransactionId,String status,String detail){}
 public record PageView<T>(List<T> content,int page,int size,long totalElements,int totalPages,boolean last){}
 private final ReconciliationService service;public ReconciliationController(ReconciliationService s){service=s;}
 @Operation(summary="Upload and reconcile a CSV",description="OPERATIONS and ADMIN only. Validates and stores a CSV statement, then returns the completed batch. Maximum 5 MB and 10,000 rows.") @PostMapping("/upload") BatchView upload(@RequestParam("file")MultipartFile file,Authentication a){return view(service.upload(file,a.getName()));}
 @Operation(summary="List reconciliation batches",description="Returns a newest-first page of batches.") @GetMapping("/batches") PageView<BatchView> batches(@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="50")int size){Page<BatchView> mapped=service.list(PageRequests.of(page,size)).map(ReconciliationController::view);return new PageView<>(mapped.getContent(),mapped.getNumber(),mapped.getSize(),mapped.getTotalElements(),mapped.getTotalPages(),mapped.isLast());}
 @Operation(summary="Get a reconciliation batch") @GetMapping("/batches/{id}") BatchView batch(@PathVariable UUID id){return view(service.get(id));}
 @Operation(summary="List reconciliation results") @GetMapping("/batches/{id}/results") List<ResultView> results(@PathVariable UUID id){return service.getResults(id).stream().map(x->new ResultView(x.getId(),x.getExternalId(),x.getInternalId(),x.getStatus(),x.getDetail())).toList();}
 @Operation(summary="Get reconciliation report",description="Returns total rows and counts by result status.") @GetMapping("/batches/{id}/report") Map<String,Object> report(@PathVariable UUID id){var b=service.get(id);var rows=service.getResults(id);var counts=rows.stream().collect(Collectors.groupingBy(ReconciliationResult::getStatus,Collectors.counting()));return Map.of("batchId",b.getId(),"status",b.getStatus(),"recordCount",rows.size(),"countsByStatus",counts);}
 private static BatchView view(ReconciliationBatch b){return new BatchView(b.getId(),b.getStatus(),b.getCreatedAt(),b.getOriginalFilename());}
}
