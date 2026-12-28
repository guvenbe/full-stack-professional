package com.amigoscode.customer;

import java.util.List;
import java.util.Optional;

/**
 * Strategy pattern: three interchangeable implementations ("jdbc", "jpa", "list")
 * selected at injection time with {@code @Qualifier}. CustomerService uses "jdbc".
 */
public interface CustomerDao {
    List<Customer> selectAllCustomers();
    Optional<Customer> selectCustomerById(Integer customerId);
    /** @return the generated customer id (needed for the CUSTOMER_REGISTERED event) */
    Integer insertCustomer(Customer customer);
    boolean existsCustomerWithEmail(String email);
    boolean existsCustomerById(Integer customerId);
    void deleteCustomerById(Integer customerId);
    /**
     * Updates the non-null fields of {@code update}.
     * @throws org.springframework.dao.OptimisticLockingFailureException if
     *         {@code update.getVersion()} no longer matches the row's version
     */
    void updateCustomer(Customer update);
    Optional<Customer> selectUserByEmail(String email);
    void updateCustomerProfileImageId(String profileImageId, Integer customerId);
}
