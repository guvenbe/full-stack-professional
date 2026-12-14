package com.amigoscode.customer;

import com.amigoscode.AbstractIntegrationTest;
import com.amigoscode.customer.event.CustomerEvent;
import com.amigoscode.customer.event.CustomerEventOutbox;
import com.amigoscode.customer.event.CustomerEventType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

/**
 * Teaching examples for database transactions, against a real PostgreSQL.
 * <p>
 * The relay is switched off so outbox rows stay put while we inspect them.
 * (The spy bean + property give this class its own cached Spring context.)
 */
@TestPropertySource(properties = "app.outbox.relay.enabled=false")
class CustomerTransactionsIT extends AbstractIntegrationTest {

    @Autowired
    private CustomerService customerService;

    @Autowired
    @Qualifier("jdbc")
    private CustomerDao customerDao;


    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    // A spy wraps the real bean: it behaves normally unless we stub a method.
    // We spy CustomerEventOutbox, NOT OutboxRepository: the repository is a
    // @Transactional (CGLIB-proxied) bean, so doThrow().when(repo).insert(..) would
    // call through the proxy's transaction interceptor (MANDATORY → no tx → boom)
    // and leave an unfinished stubbing behind that poisons the following tests.
    @MockitoSpyBean
    private CustomerEventOutbox customerEventOutbox;

    // ---------------------------------------------------------------- atomicity

    @Test
    void whenOutboxInsertFails_customerInsertIsRolledBack_butAuditRowSurvives() {
        // Given: writing the outbox row will blow up
        doThrow(new DataIntegrityViolationException("simulated outbox failure"))
                .when(customerEventOutbox).append(any());
        CustomerRegistrationRequest request = new CustomerRegistrationRequest(
                "Rolled Back", "rollback-" + UUID.randomUUID() + "@amigoscode.com",
                "password", 30, Gender.MALE);

        // When
        assertThatThrownBy(() -> customerService.addCustomer(request))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Then: the customer INSERT, which had already succeeded, was rolled back too
        assertThat(countCustomersWithEmail(request.email())).isZero();

        // ...while the audit row, written with REQUIRES_NEW, was committed on its own
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM audit_log WHERE action = 'CUSTOMER_REGISTRATION_ATTEMPT' AND details = ?",
                Integer.class, "email=" + request.email()))
                .isEqualTo(1);
    }

    @Test
    void whenCustomerInsertFails_outboxRowWrittenEarlierInTheSameTransactionIsRolledBack() {
        // Programmatic transaction (TransactionTemplate) to control the order:
        // first the outbox row, THEN a customer insert that violates NOT NULL.
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        CustomerEvent event = CustomerEvent.of(CustomerEventType.CUSTOMER_REGISTERED, -1, "x", "x@x.com");

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            customerEventOutbox.append(event);                                 // succeeds...
            customerDao.insertCustomer(new Customer(null, "no-name@x.com",     // ...fails: name is NOT NULL
                    "password", 20, Gender.FEMALE));
        })).isInstanceOf(DataAccessException.class);

        // the outbox row did not survive
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM outbox_event WHERE id = ?", Integer.class, event.eventId()))
                .isZero();
    }

    @Test
    void successfulRegistrationCommitsCustomerAndOutboxRowTogether() {
        CustomerRegistrationRequest request = new CustomerRegistrationRequest(
                "Committed", "commit-" + UUID.randomUUID() + "@amigoscode.com", "password", 30, Gender.FEMALE);

        customerService.addCustomer(request);

        Integer id = jdbcTemplate.queryForObject(
                "SELECT id FROM customer WHERE email = ?", Integer.class, request.email());
        List<String> payloads = jdbcTemplate.queryForList(
                "SELECT payload->>'type' FROM outbox_event WHERE aggregate_id = ?", String.class, String.valueOf(id));
        assertThat(payloads).containsExactly("CUSTOMER_REGISTERED");
    }

    // -------------------------------------------------------------- propagation

    @Test
    void outboxInsertRequiresAnExistingTransaction() {
        // Propagation.MANDATORY: calling it outside a transaction is a bug, so it fails fast
        CustomerEvent event = CustomerEvent.of(CustomerEventType.CUSTOMER_UPDATED, 1, "a", "a@a.com");

        assertThatThrownBy(() -> customerEventOutbox.append(event))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void readOnlyTransactionRejectsWrites() {
        // readOnly=true is passed down to the JDBC connection; PostgreSQL then refuses writes
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);

        assertThatThrownBy(() -> readOnly.executeWithoutResult(status ->
                jdbcTemplate.update("INSERT INTO audit_log (action) VALUES ('should fail')")))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("read-only transaction");
    }

    // --------------------------------------------------------- optimistic locking

    @Test
    void concurrentUpdatesOfTheSameCustomer_oneWins_oneGetsOptimisticLockingFailure() throws Exception {
        // Given
        Integer id = customerDao.insertCustomer(new Customer(
                "Original", "concurrent-" + UUID.randomUUID() + "@amigoscode.com", "password", 40, Gender.MALE));
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        // both threads must have READ the row before either one WRITES it
        CyclicBarrier bothHaveRead = new CyclicBarrier(2);

        // When: two transactions read version 0 and then both try to update
        CompletableFuture<Void> alice = CompletableFuture.runAsync(() -> tx.executeWithoutResult(s -> {
            Customer c = customerDao.selectCustomerById(id).orElseThrow();
            await(bothHaveRead);
            c.setName("Alice was here");
            customerDao.updateCustomer(c);
        }));
        CompletableFuture<Void> bob = CompletableFuture.runAsync(() -> tx.executeWithoutResult(s -> {
            Customer c = customerDao.selectCustomerById(id).orElseThrow();
            await(bothHaveRead);
            c.setName("Bob was here");
            customerDao.updateCustomer(c);
        }));

        // Then exactly one of them fails. (Under READ COMMITTED, the second UPDATE
        // waits for the first one's row lock, then re-checks "version = 0", which
        // no longer matches → 0 rows updated → OptimisticLockingFailureException.)
        List<Throwable> failures = java.util.stream.Stream.of(alice, bob)
                .map(f -> {
                    try {
                        f.get(10, TimeUnit.SECONDS);
                        return null;
                    } catch (Exception e) {
                        return e.getCause();
                    }
                })
                .filter(java.util.Objects::nonNull)
                .toList();

        assertThat(failures)
                .singleElement()
                .isInstanceOf(OptimisticLockingFailureException.class);

        Customer after = customerDao.selectCustomerById(id).orElseThrow();
        assertThat(after.getVersion()).isEqualTo(1);
        assertThat(after.getName()).isIn("Alice was here", "Bob was here");
    }

    private int countCustomersWithEmail(String email) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM customer WHERE email = ?", Integer.class, email);
    }

    private static void await(CyclicBarrier barrier) {
        try {
            barrier.await(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
