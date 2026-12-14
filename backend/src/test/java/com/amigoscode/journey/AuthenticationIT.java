package com.amigoscode.journey;

import com.amigoscode.AbstractIntegrationTest;
import com.amigoscode.auth.AuthenticationRequest;
import com.amigoscode.auth.AuthenticationResponse;
import com.amigoscode.customer.CustomerDTO;
import com.amigoscode.customer.CustomerRegistrationRequest;
import com.amigoscode.jwt.JWTUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AuthenticationIT extends AbstractIntegrationTest {

    private static final String AUTHENTICATION_PATH = "/api/v1/auth";
    private static final String CUSTOMER_PATH = "/api/v1/customers";

    @Autowired
    private JWTUtil jwtUtil;

    @Test
    void canLogin() {
        // Given
        CustomerRegistrationRequest customerRegistrationRequest = CustomerIT.randomRegistrationRequest();
        AuthenticationRequest authenticationRequest = new AuthenticationRequest(
                customerRegistrationRequest.email(),
                customerRegistrationRequest.password()
        );

        // unknown user → 401
        restTestClient.post()
                .uri(AUTHENTICATION_PATH + "/login")
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON)
                .body(authenticationRequest)
                .exchange()
                .expectStatus()
                .isUnauthorized();

        // register
        restTestClient.post()
                .uri(CUSTOMER_PATH)
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON)
                .body(customerRegistrationRequest)
                .exchange()
                .expectStatus()
                .isOk();

        // When
        EntityExchangeResult<AuthenticationResponse> result = restTestClient.post()
                .uri(AUTHENTICATION_PATH + "/login")
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON)
                .body(authenticationRequest)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(AuthenticationResponse.class)
                .returnResult();

        // Then
        String jwtToken = result.getResponseHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        AuthenticationResponse authenticationResponse = result.getResponseBody();
        CustomerDTO customerDTO = authenticationResponse.customerDTO();

        assertThat(jwtUtil.isTokenValid(jwtToken, customerDTO.username())).isTrue();
        assertThat(authenticationResponse.token()).isEqualTo(jwtToken);

        assertThat(customerDTO.email()).isEqualTo(customerRegistrationRequest.email());
        assertThat(customerDTO.age()).isEqualTo(customerRegistrationRequest.age());
        assertThat(customerDTO.name()).isEqualTo(customerRegistrationRequest.name());
        assertThat(customerDTO.username()).isEqualTo(customerRegistrationRequest.email());
        assertThat(customerDTO.gender()).isEqualTo(customerRegistrationRequest.gender());
        assertThat(customerDTO.roles()).isEqualTo(List.of("ROLE_USER"));
    }

    @Test
    void wrongPasswordIsUnauthorized() {
        CustomerRegistrationRequest registration = CustomerIT.randomRegistrationRequest();
        restTestClient.post()
                .uri(CUSTOMER_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .body(registration)
                .exchange()
                .expectStatus()
                .isOk();

        restTestClient.post()
                .uri(AUTHENTICATION_PATH + "/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new AuthenticationRequest(registration.email(), "wrong-password"))
                .exchange()
                .expectStatus()
                .isUnauthorized();
    }
}
