package com.donatrack.web.gateway;

import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * Gateway HTTP hacia el webhook orquestador de chatbot en n8n. Utiliza {@link RestClient.Builder}
 * gestionado por Spring Boot para propagar trazas distribuidas W3C/Zipkin y permitir aislamiento
 * mediante mocks en pruebas automatizadas.
 */
@Service
public class ChatbotGateway {

  private final RestClient restClient;
  private final String internalApiKey;

  @Autowired
  public ChatbotGateway(
      RestClient.Builder restClientBuilder,
      @Value("${donatrack.n8n-url:${N8N_URL:http://localhost:5678}}") String n8nUrl,
      @Value(
              "${donatrack.internal-api-key:${INTERNAL_API_KEY:donatrack-internal-key-change-in-prod}}")
          String internalApiKey) {
    SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
    requestFactory.setConnectTimeout(Duration.ofSeconds(3));
    requestFactory.setReadTimeout(Duration.ofSeconds(25));
    this.restClient =
        restClientBuilder
            .clone()
            .baseUrl(n8nUrl != null ? n8nUrl : "http://localhost:5678")
            .requestFactory(requestFactory)
            .build();
    this.internalApiKey = internalApiKey != null ? internalApiKey : "";
  }

  public Map<String, Object> enviarMensaje(Map<String, Object> n8nPayload) {
    return restClient
        .post()
        .uri("/webhook/chatbot")
        .contentType(MediaType.APPLICATION_JSON)
        .header("x-internal-api-key", internalApiKey)
        .body(n8nPayload)
        .retrieve()
        .body(new ParameterizedTypeReference<Map<String, Object>>() {});
  }
}
