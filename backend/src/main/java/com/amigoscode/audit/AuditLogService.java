package com.amigoscode.audit;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Propagation example. REQUIRES_NEW suspends the caller's transaction and runs
 * record() in its own, separately committed transaction (on a second pooled
 * connection). So the audit row is kept even when the caller later rolls back:
 * "someone tried to register X" stays on record although the registration failed.
 * <p>
 * Note: this only works because the call goes through the Spring proxy, i.e. from
 * another bean. A this.record(...) call from inside this class would ignore the annotation.
 */
@Service
public class AuditLogService {

    private final JdbcClient jdbcClient;

    public AuditLogService(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String action, String details) {
        // JdbcClient (Spring 6.1+): fluent alternative to JdbcTemplate
        jdbcClient.sql("INSERT INTO audit_log (action, details) VALUES (:action, :details)")
                .param("action", action)
                .param("details", details)
                .update();
    }
}
