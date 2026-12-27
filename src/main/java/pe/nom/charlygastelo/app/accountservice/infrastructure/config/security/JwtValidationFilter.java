package pe.nom.charlygastelo.app.accountservice.infrastructure.config.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.List;

@Slf4j
@RequiredArgsConstructor
@Component("jwtValidationFilter")
public class JwtValidationFilter implements WebFilter {

    private final AntPathMatcher matcher = new AntPathMatcher();
    private final SecurityPermitPathsProperties securityPermitPathsProperties;
    private final JwtParser jwtParser;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String path = exchange.getRequest().getPath().toString();
        log.debug("path requested {}", path);

        if (isPublicPath(path)) {
            return chain.filter(exchange);
        }

        String authHeader = exchange.getRequest()
                .getHeaders()
                .getFirst(HttpHeaders.AUTHORIZATION);

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            log.info("No bearer");
            return unauthorized(exchange);
        }

        String token = authHeader.substring(7);
        Claims claims;
        try {
            Jws<Claims> parsedToken = jwtParser.parseSignedClaims(token);
            if (!"RS256".equals(parsedToken.getHeader().getAlgorithm())) {
                return unauthorized(exchange);
            }
            claims = parsedToken.getPayload();
        } catch (JwtException | IllegalArgumentException exception) {
            log.debug("JWT validation failed: {}", exception.getClass().getSimpleName());
            return unauthorized(exchange);
        }

        Object userIdClaim = claims.get("userId");
        String userId = userIdClaim instanceof String value ? value : claims.getSubject();
        Object customerIdClaim = claims.get("customerId");
        String customerId = customerIdClaim instanceof String value ? value : null;
        Object rolesClaim = claims.get("roles");

        if (userId == null || claims.getExpiration() == null || !(rolesClaim instanceof List<?> roles)
                || roles.stream().anyMatch(role -> !(role instanceof String))) {
            return unauthorized(exchange);
        }

        List<String> roleNames = roles.stream().map(String.class::cast).toList();
        UserPrincipal principal = new UserPrincipal(userId, customerId, roleNames);
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                        principal,
                        null,
                        roleNames.stream()
                                .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                                .toList()
                );
        SecurityContextImpl context = new SecurityContextImpl(authentication);

        return chain.filter(exchange)
                .contextWrite(ReactiveSecurityContextHolder.withSecurityContext(Mono.just(context)));
    }

    private boolean isPublicPath(String path) {

        for (String pattern : securityPermitPathsProperties.getPermitPaths()) {
            if (matcher.match(pattern, path)) {
                log.debug("public path found {}", path);
                return true;
            }
        }

        return false;
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        return exchange.getResponse().setComplete();
    }
}
