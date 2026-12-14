package com.amigoscode.customer;

import com.amigoscode.exception.DelegatedAuthEntryPoint;
import com.amigoscode.exception.ResourceNotFoundException;
import com.amigoscode.jwt.JWTAuthenticationFilter;
import com.amigoscode.jwt.JWTUtil;
import com.amigoscode.security.CorsConfig;
import com.amigoscode.security.SecurityConfig;
import com.amigoscode.security.SecurityFilterChainConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Web slice test: only the MVC layer + our real security configuration are
 * loaded (no database, no Kafka). The service is replaced with a Mockito mock.
 * <p>
 * Boot 4: {@code @MockBean} is gone, use Spring Framework's {@code @MockitoBean}.
 * MockMvcTester is the AssertJ-flavoured MockMvc API (Spring 6.2+).
 */
@WebMvcTest(CustomerController.class)
@Import({
        SecurityConfig.class,
        SecurityFilterChainConfig.class,
        CorsConfig.class,
        DelegatedAuthEntryPoint.class,
        JWTAuthenticationFilter.class,
        JWTUtil.class
})
class CustomerControllerTest {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JWTUtil jwtUtil;

    @MockitoBean
    private CustomerService customerService;

    @MockitoBean
    private CustomerUserDetailsService userDetailsService;

    private static final CustomerDTO ALEX = new CustomerDTO(
            1, "Alex", "alex@amigoscode.com", Gender.MALE, 21,
            List.of("ROLE_USER"), "alex@amigoscode.com", null);

    @Test
    void getCustomersWithoutAuthenticationIsForbidden() {
        assertThat(mvc.get().uri("/api/v1/customers"))
                .hasStatus(403);
    }

    @Test
    @WithMockUser // pretend a user is already authenticated, bypassing JWT
    void getCustomersReturnsJsonList() {
        when(customerService.getAllCustomers()).thenReturn(List.of(ALEX));

        MvcTestResult result = mvc.get().uri("/api/v1/customers").exchange();

        assertThat(result)
                .hasStatusOk()
                .hasContentType(MediaType.APPLICATION_JSON)
                .bodyJson()
                .extractingPath("$[0].email").isEqualTo("alex@amigoscode.com");
        assertThat(result).bodyJson()
                .extractingPath("$[0].roles").asArray().containsExactly("ROLE_USER");
    }

    @Test
    void getCustomerWithRealJwtIsAuthenticatedByOurFilter() {
        // a token signed with the configured jwt.secret, checked by JWTAuthenticationFilter
        Customer alex = new Customer(1, "Alex", "alex@amigoscode.com", "hash", 21, Gender.MALE);
        when(userDetailsService.loadUserByUsername("alex@amigoscode.com")).thenReturn(alex);
        when(customerService.getCustomer(1)).thenReturn(ALEX);
        String token = jwtUtil.issueToken("alex@amigoscode.com", "ROLE_USER");

        assertThat(mvc.get().uri("/api/v1/customers/1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.name").isEqualTo("Alex");
    }

    @Test
    void registrationIsPublicAndReturnsJwtInAuthorizationHeader() {
        MvcTestResult result = mvc.post().uri("/api/v1/customers")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name":"Jamila","email":"jamila@amigoscode.com",
                         "password":"password","age":19,"gender":"FEMALE"}
                        """)
                .exchange();

        assertThat(result).hasStatusOk();
        String token = result.getResponse().getHeader(HttpHeaders.AUTHORIZATION);
        assertThat(jwtUtil.getSubject(token)).isEqualTo("jamila@amigoscode.com");
        verify(customerService).addCustomer(new CustomerRegistrationRequest(
                "Jamila", "jamila@amigoscode.com", "password", 19, Gender.FEMALE));
    }

    @Test
    @WithMockUser
    void unknownCustomerIs404WithApiErrorBody() {
        when(customerService.getCustomer(99))
                .thenThrow(new ResourceNotFoundException("customer with id [99] not found"));

        assertThat(mvc.get().uri("/api/v1/customers/99"))
                .hasStatus(404)
                .bodyJson()
                .extractingPath("$.message").isEqualTo("customer with id [99] not found");
    }

    @Test
    @WithMockUser
    void concurrentModificationIsMappedTo409() {
        doThrow(new OptimisticLockingFailureException("stale version"))
                .when(customerService).updateCustomer(eq(1), any());

        assertThat(mvc.put().uri("/api/v1/customers/1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name":"New name"}
                        """))
                .hasStatus(409)
                .bodyJson()
                .extractingPath("$.statusCode").isEqualTo(409);
    }
}
