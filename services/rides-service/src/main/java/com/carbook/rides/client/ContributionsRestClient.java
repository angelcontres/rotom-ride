package com.carbook.rides.client;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Synchronous REST client for contributions-service (POST /api/v1/contributions/quote).
 */
@Component
public class ContributionsRestClient implements ContributionQuoteClient {

    private static final String SERVICE_NAME = "contributions-service";
    private static final String QUOTE_PATH = "/api/v1/contributions/quote";

    private final RestClient restClient;

    @Autowired
    public ContributionsRestClient(ClientProperties properties, RestClient.Builder builder) {
        ClientProperties.ContributionsProperties cfg = properties.contributions();
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(cfg.timeoutMs());
        requestFactory.setReadTimeout(cfg.timeoutMs());
        this.restClient = builder
                .baseUrl(cfg.baseUrl())
                .requestFactory(requestFactory)
                .build();
    }

    ContributionsRestClient(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    @CircuitBreaker(name = "contributionsQuoteRest")
    public ContributionQuoteResponse requestQuote(
            String correlationId,
            String passengerId,
            double distanceMeters,
            int baseContributionCents
    ) {
        ContributionQuoteRequest payload = new ContributionQuoteRequest(
                correlationId,
                passengerId,
                distanceMeters,
                baseContributionCents
        );
        try {
            ContributionQuoteResponse response = restClient.post()
                    .uri(QUOTE_PATH)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Correlation-Id", correlationId)
                    .body(payload)
                    .retrieve()
                    .body(ContributionQuoteResponse.class);
            if (response == null) {
                throw new DownstreamServiceUnavailableException(
                        SERVICE_NAME,
                        "Empty quote response from contributions-service",
                        null
                );
            }
            return response;
        } catch (HttpClientErrorException.NotFound ex) {
            throw new QuoteNotFoundException(
                    "Student wallet not found for passengerId=" + passengerId, ex
            );
        } catch (HttpClientErrorException.BadRequest | HttpClientErrorException.UnprocessableEntity ex) {
            throw new DownstreamBadRequestException(
                    "Invalid quote request for contributions-service: " + ex.getStatusCode(), ex
            );
        } catch (RestClientException ex) {
            throw new DownstreamServiceUnavailableException(
                    SERVICE_NAME,
                    "contributions-service unavailable or timed out",
                    ex
            );
        }
    }
}
