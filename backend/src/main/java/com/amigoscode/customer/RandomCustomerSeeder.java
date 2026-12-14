package com.amigoscode.customer;

import net.datafaker.Faker;
import net.datafaker.providers.base.Name;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Inserts one random customer at startup so a fresh database is never empty.
 * <p>
 * This used to be a {@code @Bean CommandLineRunner} inside {@code Main}. That
 * broke every slice test ({@code @WebMvcTest}, {@code @JsonTest}, ...), because
 * {@code @SpringBootApplication}'s own {@code @Bean} methods are always loaded,
 * and this one needs a CustomerRepository that slices don't create. As a
 * {@code @Component} it is only picked up by component scanning, which slices filter.
 */
@Component
@ConditionalOnBooleanProperty(name = "app.seed-random-customer", matchIfMissing = true)
public class RandomCustomerSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(RandomCustomerSeeder.class);

    private final CustomerRepository customerRepository;
    private final PasswordEncoder passwordEncoder;

    public RandomCustomerSeeder(CustomerRepository customerRepository, PasswordEncoder passwordEncoder) {
        this.customerRepository = customerRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(String... args) {
        Name name = new Faker().name();
        String firstName = name.firstName();
        String lastName = name.lastName();
        int age = ThreadLocalRandom.current().nextInt(16, 99);
        Gender gender = age % 2 == 0 ? Gender.MALE : Gender.FEMALE;
        String email = firstName.toLowerCase() + "." + lastName.toLowerCase() + "@amigoscode.com";
        customerRepository.save(new Customer(
                firstName + " " + lastName,
                email,
                passwordEncoder.encode("password"),
                age,
                gender));
        log.info("Seeded random customer {}", email);
    }
}
