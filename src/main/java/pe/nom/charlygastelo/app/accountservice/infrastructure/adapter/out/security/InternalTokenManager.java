package pe.nom.charlygastelo.app.accountservice.infrastructure.adapter.out.security;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.time.Instant;

@Component
public class InternalTokenManager {

    private final WebClient webClient;

    private volatile String token;
    private volatile Instant expiresAt;

    public InternalTokenManager(
            WebClient.Builder builder,
            @Value("${client.auth-service.base-url}") String baseUrl
    ) {
        this.webClient = builder.baseUrl(baseUrl).build();
    }

    @PostConstruct
    public void init() {
        refreshToken();
    }

    public String getToken() {
        if (Instant.now().isAfter(expiresAt)) {
            refreshToken();
        }
        return token;
    }

    private void refreshToken() {
        String newToken = webClient.post()
                .uri("/internal/auth/token")
                .header("X-Service-Name", "account-service")
                .retrieve()
                .bodyToMono(String.class)
                .block();

        this.token = newToken;
        this.expiresAt = Instant.now().plus(Duration.ofMinutes(30));
    }
}
