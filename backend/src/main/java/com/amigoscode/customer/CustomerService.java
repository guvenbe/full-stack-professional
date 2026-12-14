package com.amigoscode.customer;

import com.amigoscode.audit.AuditLogService;
import com.amigoscode.customer.event.CustomerEvent;
import com.amigoscode.customer.event.CustomerEventOutbox;
import com.amigoscode.customer.event.CustomerEventType;
import com.amigoscode.exception.DuplicateResourceException;
import com.amigoscode.exception.RequestValidationException;
import com.amigoscode.exception.ResourceNotFoundException;
import com.amigoscode.s3.S3Buckets;
import com.amigoscode.s3.S3Service;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/**
 * Facade over DAO + S3 + outbox for the customer use cases.
 * <p>
 * Transactions: the mutating methods are {@code @Transactional}, so the customer
 * row change and the outbox row (the Kafka event to be sent) commit or roll back
 * together: Transactional Outbox pattern. Queries are {@code readOnly = true}:
 * a hint that lets Hibernate skip dirty checking/flushes and lets the JDBC driver
 * and pool route to read-only connections.
 */
@Service
public class CustomerService {

    private final CustomerDao customerDao;
    private final CustomerDTOMapper customerDTOMapper;
    private final PasswordEncoder passwordEncoder;
    private final S3Service s3Service;
    private final S3Buckets s3Buckets;
    private final CustomerEventOutbox customerEventOutbox;
    private final AuditLogService auditLogService;

    public CustomerService(@Qualifier("jdbc") CustomerDao customerDao,
                           CustomerDTOMapper customerDTOMapper,
                           PasswordEncoder passwordEncoder,
                           S3Service s3Service,
                           S3Buckets s3Buckets,
                           CustomerEventOutbox customerEventOutbox,
                           AuditLogService auditLogService) {
        this.customerDao = customerDao;
        this.customerDTOMapper = customerDTOMapper;
        this.passwordEncoder = passwordEncoder;
        this.s3Service = s3Service;
        this.s3Buckets = s3Buckets;
        this.customerEventOutbox = customerEventOutbox;
        this.auditLogService = auditLogService;
    }

    @Transactional(readOnly = true)
    public List<CustomerDTO> getAllCustomers() {
        return customerDao.selectAllCustomers()
                .stream()
                .map(customerDTOMapper)
                .toList();
    }

    @Transactional(readOnly = true)
    public CustomerDTO getCustomer(Integer id) {
        return customerDao.selectCustomerById(id)
                .map(customerDTOMapper)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "customer with id [%s] not found".formatted(id)
                ));
    }

    @Transactional
    public void addCustomer(CustomerRegistrationRequest customerRegistrationRequest) {
        String email = customerRegistrationRequest.email();
        // REQUIRES_NEW: committed immediately, survives a rollback of this method
        auditLogService.record("CUSTOMER_REGISTRATION_ATTEMPT", "email=" + email);

        // check if email exists
        if (customerDao.existsCustomerWithEmail(email)) {
            throw new DuplicateResourceException(
                    "email already taken"
            );
        }

        // add
        Customer customer = new Customer(
                customerRegistrationRequest.name(),
                customerRegistrationRequest.email(),
                passwordEncoder.encode(customerRegistrationRequest.password()),
                customerRegistrationRequest.age(),
                customerRegistrationRequest.gender());

        Integer id = customerDao.insertCustomer(customer);
        // same transaction as the INSERT above → both commit or neither does
        customerEventOutbox.append(CustomerEvent.of(
                CustomerEventType.CUSTOMER_REGISTERED, id, customer.getName(), customer.getEmail()));
    }

    @Transactional
    public void deleteCustomerById(Integer customerId) {
        // load (not just exists-check) so the event can carry name/email
        Customer customer = customerDao.selectCustomerById(customerId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "customer with id [%s] not found".formatted(customerId)
                ));
        customerDao.deleteCustomerById(customerId);
        customerEventOutbox.append(CustomerEvent.of(
                CustomerEventType.CUSTOMER_DELETED, customerId, customer.getName(), customer.getEmail()));
    }

    private void checkIfCustomerExistsOrThrow(Integer customerId) {
        if (!customerDao.existsCustomerById(customerId)) {
            throw new ResourceNotFoundException(
                    "customer with id [%s] not found".formatted(customerId)
            );
        }
    }

    @Transactional
    public void updateCustomer(Integer customerId,
                               CustomerUpdateRequest updateRequest) {
        // The loaded customer carries its version; the DAO update fails with
        // OptimisticLockingFailureException (→ HTTP 409) if someone else updated
        // the row in the meantime.
        Customer customer = customerDao.selectCustomerById(customerId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "customer with id [%s] not found".formatted(customerId)
                ));

        boolean changes = false;

        if (updateRequest.name() != null && !updateRequest.name().equals(customer.getName())) {
            customer.setName(updateRequest.name());
            changes = true;
        }

        if (updateRequest.age() != null && !updateRequest.age().equals(customer.getAge())) {
            customer.setAge(updateRequest.age());
            changes = true;
        }

        if (updateRequest.email() != null && !updateRequest.email().equals(customer.getEmail())) {
            if (customerDao.existsCustomerWithEmail(updateRequest.email())) {
                throw new DuplicateResourceException(
                        "email already taken"
                );
            }
            customer.setEmail(updateRequest.email());
            changes = true;
        }

        if (!changes) {
           throw new RequestValidationException("no data changes found");
        }

        customerDao.updateCustomer(customer);
        customerEventOutbox.append(CustomerEvent.of(
                CustomerEventType.CUSTOMER_UPDATED, customerId, customer.getName(), customer.getEmail()));
    }

    public void uploadCustomerProfileImage(Integer customerId,
                                           MultipartFile file) {
        checkIfCustomerExistsOrThrow(customerId);
        String profileImageId = UUID.randomUUID().toString();
        try {
            s3Service.putObject(
                    s3Buckets.getCustomer(),
                    "profile-images/%s/%s".formatted(customerId, profileImageId),
                    file.getBytes()
            );
        } catch (IOException e) {
            throw new RuntimeException("failed to upload profile image", e);
        }
        customerDao.updateCustomerProfileImageId(profileImageId, customerId);
    }

    @Transactional(readOnly = true)
    public byte[] getCustomerProfileImage(Integer customerId) {
        var customer = customerDao.selectCustomerById(customerId)
                .map(customerDTOMapper)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "customer with id [%s] not found".formatted(customerId)
                ));

        if (customer.profileImageId() == null || customer.profileImageId().isBlank()) {
            throw new ResourceNotFoundException(
                    "customer with id [%s] profile image not found".formatted(customerId));
        }

        return s3Service.getObject(
                s3Buckets.getCustomer(),
                "profile-images/%s/%s".formatted(customerId, customer.profileImageId())
        );
    }
}

