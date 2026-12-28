package com.donatrack.donaciones.infrastructure.adapters.in.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.donatrack.donaciones.application.ports.in.RecepcionDonacionesUseCase;
import com.donatrack.donaciones.application.ports.out.BeneficiarioRepository;
import com.donatrack.donaciones.application.ports.out.DonacionOriginalRepository;
import com.donatrack.donaciones.application.ports.out.DonacionRepository;
import com.donatrack.donaciones.application.ports.out.LogisticaPort;
import com.donatrack.donaciones.application.ports.out.PersonaRepository;
import com.donatrack.donaciones.application.ports.out.ServicioNotificaciones;
import com.donatrack.donaciones.application.usecases.AsignacionBatchJob;
import com.donatrack.donaciones.application.usecases.AuditoriaDepositoJob;
import com.donatrack.donaciones.domain.entities.donacion.Donacion;
import com.donatrack.donaciones.domain.entities.donacion.Subcategoria;
import com.donatrack.donaciones.domain.entities.enums.MedioContacto;
import com.donatrack.donaciones.domain.entities.enums.TipoDocumento;
import com.donatrack.donaciones.domain.entities.persona.Contacto;
import com.donatrack.donaciones.domain.entities.persona.DocumentoIdentidad;
import com.donatrack.donaciones.domain.entities.persona.PersonaHumana;
import com.donatrack.donaciones.domain.services.MatchmakerService;
import com.donatrack.donaciones.infrastructure.adapters.in.api.dtos.PersonaDTO;
import com.donatrack.donaciones.infrastructure.adapters.out.client.IncentivoClient;
import com.donatrack.donaciones.infrastructure.adapters.out.persistence.repositories.SolicitudOngJpaRepository;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class RestAntiIdorEdgeCasesTest {

  private static final String SECRET =
      "SuperSecretoDonaTrack2026ParaFirmaHS256DebeTenerAlMenos32Bytes!";
  private static final String INTERNAL_KEY = "donatrack-internal-key-change-in-prod";

  private static String firmarJwt(UUID userId, UUID personaId, String rol) throws Exception {
    String header = "{\"alg\":\"HS256\",\"typ\":\"JWT\"}";
    String payload =
        String.format(
            "{\"sub\":\"%s\",\"personaId\":\"%s\",\"roles\":[\"%s\"],\"exp\":%d}",
            userId, personaId, rol, Instant.now().getEpochSecond() + 3600);
    String b64H =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(header.getBytes(StandardCharsets.UTF_8));
    String b64P =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    String b64S =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(mac.doFinal((b64H + "." + b64P).getBytes(StandardCharsets.UTF_8)));
    return b64H + "." + b64P + "." + b64S;
  }

  @Test
  @DisplayName(
      "REST Anti-IDOR: GET /api/donaciones con JWT de DONANTE solo expone donaciones propias")
  void listarDonacionesFiltraSoloDonacionesDelDonanteAutenticado() throws Exception {
    DonacionRepository donacionRepo = mock(DonacionRepository.class);
    DonacionOriginalRepository origRepo = mock(DonacionOriginalRepository.class);

    Subcategoria sub = new Subcategoria("Alimentos", "No perecederos");
    Donacion propia = new Donacion(sub);
    UUID idDonacionPropia = propia.getId();
    Donacion ajena = new Donacion(sub);
    UUID idDonacionAjena = ajena.getId();

    UUID callerUserId = UUID.randomUUID();
    UUID callerPersonaId = UUID.randomUUID();
    UUID otroPersonaId = UUID.randomUUID();

    when(donacionRepo.buscarTodas()).thenReturn(List.of(propia, ajena));
    when(origRepo.obtenerMapaDonantesPorDonacion())
        .thenReturn(
            Map.of(
                idDonacionPropia, new String[] {callerPersonaId.toString(), "propio@test.org"},
                idDonacionAjena, new String[] {otroPersonaId.toString(), "ajeno@test.org"}));

    DonacionController controller =
        new DonacionController(
            mock(MatchmakerService.class),
            mock(ServicioNotificaciones.class),
            mock(IncentivoClient.class),
            donacionRepo,
            mock(BeneficiarioRepository.class),
            mock(AsignacionBatchJob.class),
            mock(RecepcionDonacionesUseCase.class),
            mock(AuditoriaDepositoJob.class),
            origRepo,
            mock(PersonaRepository.class),
            mock(LogisticaPort.class),
            mock(SolicitudOngJpaRepository.class));

    MockHttpServletRequest reqDonante = new MockHttpServletRequest("GET", "/api/donaciones");
    reqDonante.addHeader(
        "Authorization", "Bearer " + firmarJwt(callerUserId, callerPersonaId, "DONANTE"));

    ResponseEntity<List<Map<String, Object>>> res =
        controller.listarDonaciones(null, null, reqDonante);
    assertEquals(HttpStatus.OK, res.getStatusCode());
    assertNotNull(res.getBody());
    assertEquals(1, res.getBody().size());
    assertEquals(idDonacionPropia.toString(), res.getBody().get(0).get("id"));

    MockHttpServletRequest reqInvalido = new MockHttpServletRequest("GET", "/api/donaciones");
    reqInvalido.addHeader("Authorization", "Bearer token.invalido");
    assertEquals(
        HttpStatus.FORBIDDEN, controller.listarDonaciones(null, null, reqInvalido).getStatusCode());
  }

  @Test
  @DisplayName("REST Anti-IDOR: /api/personas impide leer o modificar datos personales de terceros")
  void personaControllerBloqueaLecturaYEscrituraDeTerceros() throws Exception {
    PersonaRepository personaRepo = mock(PersonaRepository.class);
    PersonaHumana propia =
        new PersonaHumana(
            "propia@test.org",
            new Contacto("propia@test.org", "1111", null, MedioContacto.CORREO),
            null,
            new DocumentoIdentidad(TipoDocumento.DNI, "30111222"),
            "Juan",
            "Propio",
            30);
    PersonaHumana ajena =
        new PersonaHumana(
            "ajena@test.org",
            new Contacto("ajena@test.org", "2222", null, MedioContacto.CORREO),
            null,
            new DocumentoIdentidad(TipoDocumento.DNI, "30999888"),
            "Pedro",
            "Ajeno",
            40);

    when(personaRepo.obtenerTodas()).thenReturn(List.of(propia, ajena));
    when(personaRepo.buscarPorId(propia.getId())).thenReturn(Optional.of(propia));
    when(personaRepo.buscarPorId(ajena.getId())).thenReturn(Optional.of(ajena));

    PersonaController controller = new PersonaController(personaRepo);
    MockHttpServletRequest reqDonante = new MockHttpServletRequest();
    reqDonante.addHeader(
        "Authorization", "Bearer " + firmarJwt(UUID.randomUUID(), propia.getId(), "DONANTE"));

    ResponseEntity<List<PersonaDTO>> listado = controller.obtenerTodas(reqDonante);
    assertEquals(HttpStatus.OK, listado.getStatusCode());
    assertEquals(1, listado.getBody().size());
    assertEquals(propia.getId(), listado.getBody().get(0).getId());

    assertEquals(
        HttpStatus.FORBIDDEN, controller.obtenerPersona(ajena.getId(), reqDonante).getStatusCode());
    assertEquals(
        HttpStatus.FORBIDDEN,
        controller
            .actualizarPersona(ajena.getId(), Map.of("nombre", "Hack"), reqDonante)
            .getStatusCode());
    assertEquals(
        HttpStatus.OK, controller.obtenerPersona(propia.getId(), reqDonante).getStatusCode());
  }
}
