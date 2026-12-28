package com.donatrack.web.security;

import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RateLimitingConfigEdgeCasesTest {

  @Test
  @DisplayName(
      "Cambio de config requests-per-minute=0 o negativo sanea a 1 rpm sin lanzar HTTP 500")
  void configRpmCeroONegativoSaneaA1Rpm() throws Exception {
    RateLimitingFilter filterCero = new RateLimitingFilter(true, 0);
    RateLimitingFilter filterNeg = new RateLimitingFilter(true, -15);
    FilterChain passThrough = (req, res) -> ((MockHttpServletResponse) res).setStatus(200);

    MockHttpServletRequest req1 = new MockHttpServletRequest("GET", "/");
    req1.setRemoteAddr("10.0.0.1");
    MockHttpServletResponse res1 = new MockHttpServletResponse();
    filterCero.doFilter(req1, res1, passThrough);
    assertEquals(200, res1.getStatus());

    // Segunda petición de la misma IP supera el límite saneado de 1 rpm -> 429 controlado
    MockHttpServletResponse res2 = new MockHttpServletResponse();
    filterCero.doFilter(req1, res2, passThrough);
    assertEquals(429, res2.getStatus());

    // Negativo tampoco crashea con IllegalArgumentException de Bucket4j y bloquea la 2da request
    MockHttpServletRequest reqNeg = new MockHttpServletRequest("GET", "/");
    reqNeg.setRemoteAddr("10.0.0.2");
    MockHttpServletResponse resNeg = new MockHttpServletResponse();
    filterNeg.doFilter(reqNeg, resNeg, passThrough);
    assertEquals(200, resNeg.getStatus());
    assertEquals("1", resNeg.getHeader("X-Rate-Limit-Limit"));

    MockHttpServletResponse resNeg2 = new MockHttpServletResponse();
    filterNeg.doFilter(reqNeg, resNeg2, passThrough);
    assertEquals(429, resNeg2.getStatus());
    assertEquals("0", resNeg2.getHeader("X-Rate-Limit-Remaining"));
  }

  @Test
  @DisplayName("X-Forwarded-For malformado con solo comas o espacios hace fallback a remoteAddr")
  void xForwardedForMalformadoNoRompe() throws Exception {
    RateLimitingFilter filter = new RateLimitingFilter(true, 1);
    FilterChain passThrough = (req, res) -> ((MockHttpServletResponse) res).setStatus(200);

    MockHttpServletRequest req = new MockHttpServletRequest("GET", "/");
    req.addHeader("X-Forwarded-For", " , , ");
    req.setRemoteAddr("192.168.10.20");

    MockHttpServletResponse res1 = new MockHttpServletResponse();
    filter.doFilter(req, res1, passThrough);
    assertEquals(200, res1.getStatus());

    MockHttpServletResponse res2 = new MockHttpServletResponse();
    filter.doFilter(req, res2, passThrough);
    assertEquals(429, res2.getStatus());
  }
}
