package com.carbook.rides.client;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class ContributionsRestClientTest {

    private MockRestServiceServer mockServer;
    private ContributionsRestClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://contributions-service:8000");
        mockServer = MockRestServiceServer.bindTo(builder).build();
        client = new ContributionsRestClient(builder.build());
    }

    @Test
    void requestQuotePropagatesCorrelationIdAndParsesResponse() {
        mockServer.expect(requestTo("http://contributions-service:8000/api/v1/contributions/quote"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Correlation-Id", "corr-123"))
                .andExpect(jsonPath("$.correlationId").value("corr-123"))
                .andExpect(jsonPath("$.passengerId").value("student-ana"))
                .andExpect(jsonPath("$.baseContributionCents").value(100))
                .andRespond(withSuccess("""
                        {
                          "passengerId": "student-ana",
                          "quotedAmountCents": 100,
                          "walletExists": true,
                          "currentBalanceCents": 500
                        }
                        """, MediaType.APPLICATION_JSON));

        ContributionQuoteResponse response = client.requestQuote("corr-123", "student-ana", 182.4, 100);

        assertThat(response.passengerId()).isEqualTo("student-ana");
        assertThat(response.quotedAmountCents()).isEqualTo(100);
        assertThat(response.walletExists()).isTrue();
        assertThat(response.currentBalanceCents()).isEqualTo(500);
        mockServer.verify();
    }

    @Test
    void requestQuoteThrowsQuoteNotFoundOn404() {
        mockServer.expect(requestTo("http://contributions-service:8000/api/v1/contributions/quote"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> client.requestQuote("corr-404", "missing-student", 150.0, 100))
                .isInstanceOf(QuoteNotFoundException.class);
        mockServer.verify();
    }

    @Test
    void requestQuoteThrows503OnServerError() {
        mockServer.expect(requestTo("http://contributions-service:8000/api/v1/contributions/quote"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> client.requestQuote("corr-503", "student-ana", 150.0, 100))
                .isInstanceOf(DownstreamServiceUnavailableException.class);
        mockServer.verify();
    }
}
