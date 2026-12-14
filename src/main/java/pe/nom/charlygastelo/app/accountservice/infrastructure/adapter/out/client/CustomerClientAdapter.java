package pe.nom.charlygastelo.app.accountservice.infrastructure.adapter.out.client;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import io.github.resilience4j.timelimiter.annotation.TimeLimiter;
import io.reactivex.rxjava3.core.Single;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import pe.nom.charlygastelo.app.accountservice.domain.exception.CustomerNotFoundException;
import pe.nom.charlygastelo.app.accountservice.domain.exception.ServiceUnavailableException;
import pe.nom.charlygastelo.app.accountservice.domain.model.Customer;
import pe.nom.charlygastelo.app.accountservice.domain.port.client.CustomerClientPort;
import pe.nom.charlygastelo.app.accountservice.infrastructure.adapter.out.client.dto.CustomerResponse;
import pe.nom.charlygastelo.app.accountservice.infrastructure.adapter.out.client.mapper.CustomerClientMapper;
import pe.nom.charlygastelo.app.accountservice.infrastructure.adapter.out.security.InternalTokenManager;

@Component
@Slf4j
public class CustomerClientAdapter implements CustomerClientPort {
    private final InternalTokenManager internalTokenManager;
    private final WebClient webClient;
    private final CustomerClientMapper mapper;

    public CustomerClientAdapter(WebClient.Builder builder,
                                 @Value("${client.customer-service.base-url}") String baseUrl,
                                 CustomerClientMapper clientMapper,
                                 InternalTokenManager internalTokenManager) {
        this.webClient = builder.baseUrl(baseUrl).build();
        this.mapper = clientMapper;
        this.internalTokenManager = internalTokenManager;
    }

    @CircuitBreaker(name = "customer-service", fallbackMethod = "fallbackAccount")
    @TimeLimiter(name = "customer-service")
    @Retry(name = "customer-service")
    @Override
    public Single<Customer> getById(String customerId) {
        String token = internalTokenManager.getToken();
        log.info("[CustomerClient] getById: customerId {} token {}",customerId, token);
        return Single.fromPublisher(
                webClient.get()
                        .uri("/internal/customers/{id}", customerId)
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .retrieve()
                        .bodyToMono(CustomerResponse.class)
                )

                // 1. Convertir 404 → CustomerNotFoundException
                .onErrorResumeNext(e -> {
                    if (e instanceof WebClientResponseException.NotFound) {
                        return Single.error(new CustomerNotFoundException(
                                "Customer not found: " + customerId
                        ));
                    }
                    return Single.error(e);
                })

                // 2. Servicio caído → CustomerServiceUnavailableException
                .onErrorResumeNext(e -> {
                    if (e instanceof WebClientRequestException) {
                        return Single.error(new ServiceUnavailableException(
                                "Customer service no disponible"
                        ));
                    }
                    return Single.error(e);
                })

                // 3. Mapear al dominio
                .map(mapper::toCustomerDomain);
    }

    private Single<Customer> fallbackGetById(String customerId, Throwable throwable) {
        return Single.error(new ServiceUnavailableException("Customer service no disponible"));
    }
}
