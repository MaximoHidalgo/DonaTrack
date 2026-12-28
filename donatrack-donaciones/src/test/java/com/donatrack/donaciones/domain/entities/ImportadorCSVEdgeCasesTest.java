package com.donatrack.donaciones.domain.entities;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.donatrack.donaciones.application.ports.out.PersonaRepository;
import com.donatrack.donaciones.domain.entities.donacion.Archivo;
import com.donatrack.donaciones.domain.entities.persona.Persona;
import com.donatrack.donaciones.domain.entities.roles.strategyAdministrador.importador.ImportadorCSV;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ImportadorCSVEdgeCasesTest {

  private PersonaRepository mockRepository;
  private ImportadorCSV importador;

  @BeforeEach
  void setUp() {
    mockRepository = mock(PersonaRepository.class);
    importador = new ImportadorCSV(mockRepository);
    when(mockRepository.buscarPorEmail(anyString())).thenReturn(Optional.empty());
  }

  @Test
  @DisplayName("Soporta CSV exportado desde Excel en español con BOM UTF-8 y punto y coma (;)")
  void importaCsvConBomYSeparadorPuntoYComa() {
    String csvExcel =
        "\uFEFFTipoPersona;TipoDoc;Documento;Nombre/Razón Social;Email;Teléfono\r\n"
            + "humana;dni;30111222;Carlos Pérez; carlos.perez@test.com ;1144556677\r\n"
            + "JURIDICA;CUIT;30-99887766-1;Comedor Sol;sol@ong.org;1122334455\r\n";

    importador.importar(new Archivo("excel.csv", csvExcel.getBytes(StandardCharsets.UTF_8)));

    org.mockito.ArgumentCaptor<Persona> captor = org.mockito.ArgumentCaptor.forClass(Persona.class);
    verify(mockRepository, times(2)).guardar(captor.capture());
    java.util.List<Persona> guardadas = captor.getAllValues();

    org.junit.jupiter.api.Assertions.assertInstanceOf(
        com.donatrack.donaciones.domain.entities.persona.PersonaHumana.class, guardadas.get(0));
    com.donatrack.donaciones.domain.entities.persona.PersonaHumana humana =
        (com.donatrack.donaciones.domain.entities.persona.PersonaHumana) guardadas.get(0);
    org.junit.jupiter.api.Assertions.assertEquals("Carlos", humana.getNombre());
    org.junit.jupiter.api.Assertions.assertEquals("Pérez", humana.getApellido());
    org.junit.jupiter.api.Assertions.assertEquals(
        com.donatrack.donaciones.domain.entities.enums.TipoDocumento.DNI,
        humana.getDocumento().getTipo());

    org.junit.jupiter.api.Assertions.assertInstanceOf(
        com.donatrack.donaciones.domain.entities.persona.PersonaJuridica.class, guardadas.get(1));
    verify(mockRepository).buscarPorEmail("carlos.perez@test.com");
    verify(mockRepository).buscarPorEmail("sol@ong.org");
  }

  @Test
  @DisplayName(
      "Soporta comas dentro de comillas RFC 4180, sanitiza CSV Injection y rechaza TipoPersona"
          + " desconocido")
  void soportaComillasRfc4180YSanitizaFormulaInjection() {
    String csvRfc =
        "TipoPersona,TipoDoc,Documento,Nombre/Razón Social,Email,Teléfono\n"
            + "JURIDICA,CUIT,30-77889900-1,\"Comedor Sol, Asoc. Civil\",SOL@ONG.ORG,112233\n"
            + "HUMANA,DNI,=20444555,@Ana Gomez,ana.gomez@test.org,119988\n"
            + "FISICA,DNI,20111999,Tipo Invalido,invalido@test.org,110000\n";

    importador.importar(new Archivo("rfc4180.csv", csvRfc.getBytes(StandardCharsets.UTF_8)));

    org.mockito.ArgumentCaptor<Persona> captor = org.mockito.ArgumentCaptor.forClass(Persona.class);
    verify(mockRepository, times(2)).guardar(captor.capture());
    java.util.List<Persona> guardadas = captor.getAllValues();

    com.donatrack.donaciones.domain.entities.persona.PersonaJuridica ong =
        (com.donatrack.donaciones.domain.entities.persona.PersonaJuridica) guardadas.get(0);
    org.junit.jupiter.api.Assertions.assertEquals("Comedor Sol, Asoc. Civil", ong.getRazonSocial());
    org.junit.jupiter.api.Assertions.assertEquals("sol@ong.org", ong.getEmail());

    com.donatrack.donaciones.domain.entities.persona.PersonaHumana ana =
        (com.donatrack.donaciones.domain.entities.persona.PersonaHumana) guardadas.get(1);
    org.junit.jupiter.api.Assertions.assertEquals("Ana", ana.getNombre());
    org.junit.jupiter.api.Assertions.assertEquals("20444555", ana.getDocumento().getNumero());
  }

  @Test
  @DisplayName(
      "Filas corruptas o vacías en el medio del lote no abortan el resto de la importación")
  void filasCorruptasNoAbortanLoteCompleto() {
    String csvConErrores =
        "TipoPersona,TipoDoc,Documento,Nombre/Razón Social,Email,Teléfono\n"
            + "\n"
            + "HUMANA,DNI,20111222,Valido Uno,uno@test.com,1111\n"
            + "HUMANA,DOC_INEXISTENTE,99999999,Fila Rota,roto@test.com,2222\n"
            + "SOLO_DOS_COLUMNAS,X\n"
            + "HUMANA,DNI,20333444,Sin Email,   ,3333\n"
            + "HUMANA,DNI,20555666,Valido Dos,dos@test.com,4444\n";

    importador.importar(new Archivo("mixto.csv", csvConErrores.getBytes(StandardCharsets.UTF_8)));

    verify(mockRepository, times(2)).guardar(any(Persona.class));
    verify(mockRepository).buscarPorEmail("uno@test.com");
    verify(mockRepository).buscarPorEmail("dos@test.com");
  }
}
