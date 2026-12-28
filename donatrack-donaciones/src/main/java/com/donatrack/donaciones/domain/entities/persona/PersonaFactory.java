package com.donatrack.donaciones.domain.entities.persona;

import com.donatrack.donaciones.domain.entities.enums.MedioContacto;
import com.donatrack.donaciones.domain.entities.enums.TipoDocumento;
import java.util.Locale;

public class PersonaFactory {

  public Persona crearDesdeCSV(String[] datos) {
    if (datos == null || datos.length < 5) {
      throw new IllegalArgumentException("La fila CSV debe contener al menos 5 columnas");
    }
    String tipoPersona = datos[0] != null ? limpiarCampoCsv(datos[0]).toUpperCase(Locale.ROOT) : "";
    String tipoDoc =
        datos.length > 1 && datos[1] != null && !limpiarCampoCsv(datos[1]).isBlank()
            ? limpiarCampoCsv(datos[1]).toUpperCase(Locale.ROOT)
            : ("JURIDICA".equals(tipoPersona) ? "CUIT" : "DNI");
    String documento =
        datos.length > 2 && datos[2] != null ? sanitizarFormulaCsv(limpiarCampoCsv(datos[2])) : "";
    String nombreRazonSocial =
        datos.length > 3 && datos[3] != null ? sanitizarFormulaCsv(limpiarCampoCsv(datos[3])) : "";
    String email =
        datos.length > 4 && datos[4] != null
            ? limpiarCampoCsv(datos[4]).toLowerCase(Locale.ROOT)
            : "";
    String telefono =
        datos.length > 5 && datos[5] != null && !limpiarCampoCsv(datos[5]).isBlank()
            ? sanitizarFormulaCsv(limpiarCampoCsv(datos[5]))
            : null;

    if (email.isBlank() || !esEmailBasicoValido(email)) {
      throw new IllegalArgumentException(
          "El email es obligatorio y debe tener formato válido en el CSV");
    }

    if (!"HUMANA".equals(tipoPersona) && !"JURIDICA".equals(tipoPersona)) {
      throw new IllegalArgumentException(
          "Tipo de persona inválido en CSV (se esperaba HUMANA o JURIDICA): " + tipoPersona);
    }

    TipoDocumento tipoDocu = TipoDocumento.valueOf(tipoDoc);
    Contacto contacto = new Contacto(email, telefono, null, MedioContacto.CORREO);

    if ("HUMANA".equals(tipoPersona)) {
      String nombre = nombreRazonSocial;
      String apellido = "";
      if (nombreRazonSocial != null && nombreRazonSocial.contains(" ")) {
        String[] partes = nombreRazonSocial.trim().split("\\s+", 2);
        nombre = partes[0];
        apellido = partes[1];
      }
      return new PersonaHumana(
          email, contacto, null, new DocumentoIdentidad(tipoDocu, documento), nombre, apellido, 0);
    } else {
      return new PersonaJuridica(
          email,
          contacto,
          null,
          new DocumentoIdentidad(TipoDocumento.CUIT, documento),
          nombreRazonSocial,
          null,
          null);
    }
  }

  private static String limpiarCampoCsv(String valor) {
    String s = valor.replaceAll("^\\uFEFF", "").trim();
    if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
      s = s.substring(1, s.length() - 1).replace("\"\"", "\"").trim();
    }
    return s;
  }

  private static String sanitizarFormulaCsv(String valor) {
    if (valor == null || valor.isEmpty()) {
      return "";
    }
    int idx = 0;
    while (idx < valor.length()) {
      char c = valor.charAt(idx);
      if (c == '=' || c == '@' || c == '\t' || c == '\r' || c == '\n') {
        idx++;
      } else {
        break;
      }
    }
    String limpio = valor.substring(idx).trim();
    if (limpio.startsWith("+=") || limpio.startsWith("-=")) {
      limpio = limpio.substring(2).trim();
    }
    return limpio;
  }

  private static boolean esEmailBasicoValido(String email) {
    int at = email.indexOf('@');
    int lastAt = email.lastIndexOf('@');
    if (at <= 0 || at != lastAt || at >= email.length() - 3) {
      return false;
    }
    int dot = email.indexOf('.', at + 2);
    return dot > at + 1 && dot < email.length() - 1 && !email.contains(" ");
  }
}
