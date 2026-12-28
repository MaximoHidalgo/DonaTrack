package com.donatrack.web.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Filtro de limitación de tasa de solicitudes (Rate Limiting) basado en IP y Token Bucket. Utiliza
 * Bucket4j respaldado por una caché en memoria Caffeine con expiración LRU y TTL.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 30)
public class RateLimitingFilter extends OncePerRequestFilter {

  private static final Logger log = LoggerFactory.getLogger(RateLimitingFilter.class);

  private static final String ERROR_PAYLOAD =
      "{\"status\":429,\"error\":\"RATE_LIMIT_EXCEEDED\",\"message\":\"Demasiadas solicitudes. Por"
          + " favor, reintente en unos instantes.\",\"mensaje\":\"Demasiadas solicitudes. Por"
          + " favor, reintente en unos instantes.\"}";

  private final boolean enabled;
  private final int requestsPerMinute;

  private final Cache<String, Bucket> bucketCache =
      Caffeine.newBuilder().expireAfterAccess(10, TimeUnit.MINUTES).maximumSize(10_000).build();

  public RateLimitingFilter(
      @Value("${donatrack.rate-limit.enabled:true}") boolean enabled,
      @Value("${donatrack.rate-limit.requests-per-minute:60}") int requestsPerMinute) {
    this.enabled = enabled;
    if (requestsPerMinute <= 0) {
      log.warn(
          "Configuración inválida donatrack.rate-limit.requests-per-minute={}. Se aplicará mínimo"
              + " seguro de 1 rpm.",
          requestsPerMinute);
    }
    this.requestsPerMinute = Math.max(1, requestsPerMinute);
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    if (!enabled) {
      return true;
    }
    String path = request.getServletPath();
    if (path == null || path.isEmpty()) {
      path = request.getRequestURI();
    }
    return isStaticOrActuator(path);
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {

    String clientIp = resolveClientIp(request);
    Bucket bucket = bucketCache.get(clientIp, key -> createNewBucket());

    ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);

    response.setHeader("X-Rate-Limit-Limit", String.valueOf(requestsPerMinute));

    if (probe.isConsumed()) {
      response.setHeader("X-Rate-Limit-Remaining", String.valueOf(probe.getRemainingTokens()));
      filterChain.doFilter(request, response);
    } else {
      log.warn(
          "Rate limit excedido para IP [{}] en endpoint [{}]", clientIp, request.getRequestURI());
      long waitSeconds =
          Math.max(1, TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill()));
      response.setHeader("X-Rate-Limit-Remaining", "0");
      response.setHeader("Retry-After", String.valueOf(waitSeconds));
      response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
      response.setContentType(MediaType.APPLICATION_JSON_VALUE);
      response.setCharacterEncoding(StandardCharsets.UTF_8.name());
      response.getWriter().write(ERROR_PAYLOAD);
      response.getWriter().flush();
    }
  }

  /** Crea un nuevo bucket con cuota de recarga greedy por minuto. */
  private Bucket createNewBucket() {
    Bandwidth limit =
        Bandwidth.builder()
            .capacity(requestsPerMinute)
            .refillGreedy(requestsPerMinute, Duration.ofMinutes(1))
            .build();
    return Bucket.builder().addLimit(limit).build();
  }

  /**
   * Extrae y sanitiza la IP del cliente evaluando X-Forwarded-For con fallback a getRemoteAddr().
   */
  private String resolveClientIp(HttpServletRequest request) {
    String remoteAddr = sanitizeIpLiteral(request.getRemoteAddr());
    if (isTrustedProxy(remoteAddr)) {
      String xForwardedFor = request.getHeader("X-Forwarded-For");
      if (xForwardedFor != null && !xForwardedFor.isBlank()) {
        String[] parts = xForwardedFor.split(",");
        String fallbackTrustedHop = null;
        for (int i = parts.length - 1; i >= 0; i--) {
          String candidate = sanitizeIpLiteral(parts[i]);
          if (candidate == null) {
            continue;
          }
          if (!isTrustedProxy(candidate)) {
            return candidate;
          }
          if (fallbackTrustedHop == null) {
            fallbackTrustedHop = candidate;
          }
        }
        if (fallbackTrustedHop != null) {
          return fallbackTrustedHop;
        }
      }
    }
    return remoteAddr != null ? remoteAddr : "unknown";
  }

  private static String sanitizeIpLiteral(String raw) {
    if (raw == null) {
      return null;
    }
    String trimmed = raw.trim();
    if (trimmed.isEmpty() || trimmed.length() > 45) {
      return null;
    }
    for (int i = 0; i < trimmed.length(); i++) {
      char c = trimmed.charAt(i);
      boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
      if (!hex && c != '.' && c != ':') {
        return null;
      }
    }
    return trimmed;
  }

  private static boolean isTrustedProxy(String ip) {
    if (ip == null) {
      return false;
    }
    if (ip.equals("::1")
        || ip.equals("0:0:0:0:0:0:0:1")
        || ip.startsWith("127.")
        || ip.startsWith("10.")
        || ip.startsWith("192.168.")) {
      return true;
    }
    if (ip.startsWith("172.")) {
      int secondDot = ip.indexOf('.', 4);
      if (secondDot > 4) {
        try {
          int secondOctet = Integer.parseInt(ip.substring(4, secondDot));
          return secondOctet >= 16 && secondOctet <= 31;
        } catch (NumberFormatException ignored) {
          return false;
        }
      }
    }
    return false;
  }

  /**
   * Identifica si la ruta corresponde a recursos estáticos o endpoints de observabilidad/actuator.
   */
  private boolean isStaticOrActuator(String path) {
    if (path == null) {
      return false;
    }
    return path.startsWith("/css/")
        || path.startsWith("/js/")
        || path.startsWith("/assets/")
        || path.startsWith("/slds-icons/")
        || path.startsWith("/img/")
        || path.startsWith("/remitos/")
        || path.startsWith("/fotos/")
        || path.startsWith("/actuator")
        || path.startsWith("/error")
        || path.equals("/favicon.ico")
        || path.equals("/favicon.svg")
        || path.equals("/healthcheck");
  }

  // Package-private para facilitar aserciones y tests
  Cache<String, Bucket> getBucketCache() {
    return bucketCache;
  }
}
