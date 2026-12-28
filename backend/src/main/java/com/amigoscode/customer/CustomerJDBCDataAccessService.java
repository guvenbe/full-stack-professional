package com.amigoscode.customer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Repository("jdbc")
public class CustomerJDBCDataAccessService implements CustomerDao {

    private static final Logger log = LoggerFactory.getLogger(CustomerJDBCDataAccessService.class);

    private static final String SELECT_COLUMNS =
            "SELECT id, name, email, password, age, gender, profile_image_id, version FROM customer";

    private final JdbcTemplate jdbcTemplate;
    private final CustomerRowMapper customerRowMapper;

    public CustomerJDBCDataAccessService(JdbcTemplate jdbcTemplate,
                                         CustomerRowMapper customerRowMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.customerRowMapper = customerRowMapper;
    }

    @Override
    public List<Customer> selectAllCustomers() {
        var sql = SELECT_COLUMNS + " LIMIT 1000";
        return jdbcTemplate.query(sql, customerRowMapper);
    }

    @Override
    public Optional<Customer> selectCustomerById(Integer id) {
        var sql = SELECT_COLUMNS + " WHERE id = ?";
        return jdbcTemplate.query(sql, customerRowMapper, id)
                .stream()
                .findFirst();
    }

    @Override
    public Integer insertCustomer(Customer customer) {
        // PostgreSQL's RETURNING hands us the generated id in the same round trip
        var sql = """
                INSERT INTO customer(name, email, password, age, gender)
                VALUES (?, ?, ?, ?, ?)
                RETURNING id
                """;
        return jdbcTemplate.queryForObject(
                sql,
                Integer.class,
                customer.getName(),
                customer.getEmail(),
                customer.getPassword(),
                customer.getAge(),
                customer.getGender().name()
        );
    }

    @Override
    public boolean existsCustomerWithEmail(String email) {
        var sql = """
                SELECT count(id)
                FROM customer
                WHERE email = ?
                """;
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, email);
        return count != null && count > 0;
    }

    @Override
    public boolean existsCustomerById(Integer id) {
        var sql = """
                SELECT count(id)
                FROM customer
                WHERE id = ?
                """;
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, id);
        return count != null && count > 0;
    }

    @Override
    public void deleteCustomerById(Integer customerId) {
        var sql = """
                DELETE
                FROM customer
                WHERE id = ?
                """;
        int result = jdbcTemplate.update(sql, customerId);
        log.debug("deleteCustomerById({}) affected {} row(s)", customerId, result);
    }

    /**
     * Optimistic locking, done by hand: one UPDATE that only matches the row if
     * its version is still the one we read, and bumps it. 0 rows updated means
     * somebody else won the race (or the row is gone) → OptimisticLockingFailureException.
     * COALESCE keeps the column's current value for fields left null.
     */
    @Override
    public void updateCustomer(Customer update) {
        Objects.requireNonNull(update.getVersion(),
                "optimistic locking needs the version that was read");
        var sql = """
                UPDATE customer
                SET name    = COALESCE(?, name),
                    email   = COALESCE(?, email),
                    age     = COALESCE(?, age),
                    version = version + 1
                WHERE id = ? AND version = ?
                """;
        int updated = jdbcTemplate.update(
                sql,
                update.getName(),
                update.getEmail(),
                update.getAge(),
                update.getId(),
                update.getVersion()
        );
        if (updated == 0) {
            throw new OptimisticLockingFailureException(
                    "customer [%s] was updated or deleted by another transaction (expected version %s)"
                            .formatted(update.getId(), update.getVersion()));
        }
        update.setVersion(update.getVersion() + 1);
    }

    @Override
    public Optional<Customer> selectUserByEmail(String email) {
        var sql = SELECT_COLUMNS + " WHERE email = ?";
        return jdbcTemplate.query(sql, customerRowMapper, email)
                .stream()
                .findFirst();
    }

    @Override
    public void updateCustomerProfileImageId(String profileImageId,
                                             Integer customerId) {
        var sql = """
                UPDATE customer
                SET profile_image_id = ?
                WHERE id = ?
                """;
        jdbcTemplate.update(sql, profileImageId, customerId);
    }
}
