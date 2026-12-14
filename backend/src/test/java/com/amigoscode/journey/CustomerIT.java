package com.amigoscode.journey;

import com.amigoscode.AbstractIntegrationTest;
import com.amigoscode.customer.CustomerDTO;
import com.amigoscode.customer.CustomerRegistrationRequest;
import com.amigoscode.customer.CustomerUpdateRequest;
import com.amigoscode.customer.Gender;
import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;

import java.io.IOException;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;

class CustomerIT extends AbstractIntegrationTest {

    private static final Random RANDOM = new Random();
    private static final String CUSTOMER_PATH = "/api/v1/customers";
    private static final ParameterizedTypeReference<List<CustomerDTO>> CUSTOMER_LIST =
            new ParameterizedTypeReference<>() {
            };

    @Test
    void canRegisterCustomer() {
        // create registration request
        CustomerRegistrationRequest request = randomRegistrationRequest();

        // send a post request
        String jwtToken = register(request);

        // get all customers
        List<CustomerDTO> allCustomers = getAllCustomers(jwtToken);

        int id = idOf(allCustomers, request.email());

        // make sure that customer is present
        CustomerDTO expectedCustomer = new CustomerDTO(
                id,
                request.name(),
                request.email(),
                request.gender(),
                request.age(),
                List.of("ROLE_USER"),
                request.email(),
                null
        );

        assertThat(allCustomers).contains(expectedCustomer);

        // get customer by id
        restTestClient.get()
                .uri(CUSTOMER_PATH + "/{id}", id)
                .accept(MediaType.APPLICATION_JSON)
                .header(AUTHORIZATION, "Bearer " + jwtToken)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(CustomerDTO.class)
                .isEqualTo(expectedCustomer);
    }

    @Test
    void canDeleteCustomer() {
        CustomerRegistrationRequest request = randomRegistrationRequest();
        CustomerRegistrationRequest request2 = new CustomerRegistrationRequest(
                request.name(), request.email() + ".uk", "password", request.age(), request.gender()
        );

        // create customer 1, then customer 2 (whose token we use)
        register(request);
        String jwtToken = register(request2);

        int id = idOf(getAllCustomers(jwtToken), request.email());

        // customer 2 deletes customer 1
        restTestClient.delete()
                .uri(CUSTOMER_PATH + "/{id}", id)
                .header(AUTHORIZATION, "Bearer " + jwtToken)
                .accept(MediaType.APPLICATION_JSON)
                .exchange()
                .expectStatus()
                .isOk();

        // customer 2 gets customer 1 by id
        restTestClient.get()
                .uri(CUSTOMER_PATH + "/{id}", id)
                .accept(MediaType.APPLICATION_JSON)
                .header(AUTHORIZATION, "Bearer " + jwtToken)
                .exchange()
                .expectStatus()
                .isNotFound();
    }

    @Test
    void canUpdateCustomer() {
        CustomerRegistrationRequest request = randomRegistrationRequest();
        String jwtToken = register(request);
        int id = idOf(getAllCustomers(jwtToken), request.email());

        // update customer
        String newName = "Ali";
        CustomerUpdateRequest updateRequest = new CustomerUpdateRequest(newName, null, null);

        restTestClient.put()
                .uri(CUSTOMER_PATH + "/{id}", id)
                .accept(MediaType.APPLICATION_JSON)
                .header(AUTHORIZATION, "Bearer " + jwtToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(updateRequest)
                .exchange()
                .expectStatus()
                .isOk();

        // get customer by id
        CustomerDTO updatedCustomer = restTestClient.get()
                .uri(CUSTOMER_PATH + "/{id}", id)
                .accept(MediaType.APPLICATION_JSON)
                .header(AUTHORIZATION, "Bearer " + jwtToken)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(CustomerDTO.class)
                .returnResult()
                .getResponseBody();

        CustomerDTO expected = new CustomerDTO(
                id,
                newName,
                request.email(),
                request.gender(),
                request.age(),
                List.of("ROLE_USER"),
                request.email(),
                null
        );

        assertThat(updatedCustomer).isEqualTo(expected);
    }

    @Test
    void registeringTheSameEmailTwiceIsAConflict() {
        CustomerRegistrationRequest request = randomRegistrationRequest();
        register(request);

        restTestClient.post()
                .uri(CUSTOMER_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .exchange()
                .expectStatus()
                .isEqualTo(409);
    }

    @Test
    void canUploadAndDownloadProfilePictures() throws IOException {
        CustomerRegistrationRequest request = randomRegistrationRequest();
        String jwtToken = register(request);

        CustomerDTO customerDTO = getAllCustomers(jwtToken).stream()
                .filter(customer -> customer.email().equals(request.email()))
                .findFirst()
                .orElseThrow();

        assertThat(customerDTO.profileImageId()).isNullOrEmpty();

        Resource image = new ClassPathResource(
                "%s.jpeg".formatted(request.gender().name().toLowerCase())
        );

        MultipartBodyBuilder bodyBuilder = new MultipartBodyBuilder();
        bodyBuilder.part("file", image);

        // When we upload the image (RestTestClient: a MultiValueMap body + multipart content type)
        restTestClient.post()
                .uri(CUSTOMER_PATH + "/{customerId}/profile-image", customerDTO.id())
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(bodyBuilder.build())
                .header(AUTHORIZATION, "Bearer " + jwtToken)
                .exchange()
                .expectStatus()
                .isOk();

        // Then the profile image id should be populated
        String profileImageId = restTestClient.get()
                .uri(CUSTOMER_PATH + "/{id}", customerDTO.id())
                .accept(MediaType.APPLICATION_JSON)
                .header(AUTHORIZATION, "Bearer " + jwtToken)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(CustomerDTO.class)
                .returnResult()
                .getResponseBody()
                .profileImageId();

        assertThat(profileImageId).isNotBlank();

        // download image for customer
        byte[] downloadedImage = restTestClient.get()
                .uri(CUSTOMER_PATH + "/{customerId}/profile-image", customerDTO.id())
                .accept(MediaType.IMAGE_JPEG)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(byte[].class)
                .returnResult()
                .getResponseBody();

        assertThat(downloadedImage).isEqualTo(image.getContentAsByteArray());
    }

    // ---------- helpers ----------

    static CustomerRegistrationRequest randomRegistrationRequest() {
        String name = FAKER.name().fullName();
        String email = FAKER.name().lastName() + "-" + UUID.randomUUID() + "@amigoscode.com";
        int age = RANDOM.nextInt(1, 100);
        Gender gender = age % 2 == 0 ? Gender.MALE : Gender.FEMALE;
        return new CustomerRegistrationRequest(name, email, "password", age, gender);
    }

    /** Registers the customer and returns the JWT from the Authorization header. */
    private String register(CustomerRegistrationRequest request) {
        return restTestClient.post()
                .uri(CUSTOMER_PATH)
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .exchange()
                .expectStatus()
                .isOk()
                .returnResult()
                .getResponseHeaders()
                .getFirst(AUTHORIZATION);
    }

    private List<CustomerDTO> getAllCustomers(String jwtToken) {
        return restTestClient.get()
                .uri(CUSTOMER_PATH)
                .accept(MediaType.APPLICATION_JSON)
                .header(AUTHORIZATION, "Bearer " + jwtToken)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(CUSTOMER_LIST)
                .returnResult()
                .getResponseBody();
    }

    private static int idOf(List<CustomerDTO> customers, String email) {
        return customers.stream()
                .filter(customer -> customer.email().equals(email))
                .map(CustomerDTO::id)
                .findFirst()
                .orElseThrow();
    }
}
