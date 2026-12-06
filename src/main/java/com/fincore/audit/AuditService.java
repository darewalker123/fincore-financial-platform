package com.fincore.audit;
import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.stereotype.Service;import java.util.UUID;
@Service public class AuditService{
 private final JdbcTemplate jdbc;public AuditService(JdbcTemplate jdbc){this.jdbc=jdbc;}
 public void record(UUID actor,String action,String entityType,String entityId,String safeMetadata){jdbc.update("INSERT INTO audit_logs(id,actor_id,action,entity_type,entity_id,metadata) VALUES (?, ?, ?, ?, ?, ?::jsonb)",UUID.randomUUID(),actor,action,entityType,entityId,safeMetadata==null?"{}":safeMetadata);}
}
