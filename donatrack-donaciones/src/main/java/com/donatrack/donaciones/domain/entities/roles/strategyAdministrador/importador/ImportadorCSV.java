package com.donatrack.donaciones.domain.entities.roles.strategyAdministrador.importador;

import com.donatrack.donaciones.application.ports.out.PersonaRepository;
import com.donatrack.donaciones.domain.entities.donacion.Archivo;
import com.donatrack.donaciones.domain.entities.persona.Persona;
import com.donatrack.donaciones.domain.entities.persona.PersonaFactory;
import com.donatrack.donaciones.domain.entities.persona.PersonaHumana;
import com.donatrack.donaciones.domain.entities.persona.PersonaJuridica;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ImportadorCSV implements ImportadorStrategy {

  private static final Logger log = LoggerFactory.getLogger(ImportadorCSV.class);

  private final PersonaRepository personaRepository;
  private final PersonaFactory personaFactory = new PersonaFactory();

  public ImportadorCSV(PersonaRepository personaRepository) {
    this.personaRepository = personaRepository;
  }

  public List<Persona> getRegistroPersonas() {
    return this.personaRepository.obtenerTodas();
  }

  @Override
  public void importar(Archivo archivo) {
    if (archivo == null || archivo.getContenido() == null || archivo.getContenido().length == 0) {
      return;
    }

    int creados = 0;
    int actualizados = 0;
    int omitidos = 0;
    int numeroLinea = 1;

    try (BufferedReader br =
        new BufferedReader(
            new InputStreamReader(
                new ByteArrayInputStream(archivo.getContenido()),
                java.nio.charset.StandardCharsets.UTF_8))) {
      String encabezado = br.readLine();
      if (encabezado == null) {
        return;
      }
      char sepChar = detectarSeparador(encabezado);

      String linea;
      while ((linea = br.readLine()) != null) {
        numeroLinea++;
        if (linea.isBlank()) {
          continue;
        }
        String[] datos = parsearLineaCsv(linea, sepChar);
        if (datos.length < 5) {
          omitidos++;
          continue;
        }
        String email = datos[4] != null ? datos[4].trim().toLowerCase(java.util.Locale.ROOT) : "";
        if (email.isEmpty()) {
          omitidos++;
          continue;
        }
        datos[4] = email;

        try {
          Persona datosNuevos = personaFactory.crearDesdeCSV(datos);
          Optional<Persona> personaExistenteOpt = personaRepository.buscarPorEmail(email);

          if (personaExistenteOpt.isPresent()) {
            Persona personaExistente = personaExistenteOpt.get();

            java.util.Map<String, Object> map = new java.util.HashMap<>();
            map.put("contacto", datosNuevos.getContacto());
            map.put("documento", datosNuevos.getDocumento());
            if (datosNuevos instanceof PersonaHumana humana) {
              map.put("nombre", humana.getNombre());
              map.put("apellido", humana.getApellido());
              map.put("edad", humana.getEdad());
            } else if (datosNuevos instanceof PersonaJuridica juridica) {
              map.put("razonSocial", juridica.getRazonSocial());
              map.put("rubro", juridica.getRubro());
            }
            personaExistente.actualizarInformacion(map);
            personaRepository.guardar(personaExistente);
            actualizados++;
          } else {
            if (datosNuevos.getRoles().isEmpty()) {
              com.donatrack.donaciones.domain.entities.roles.Donante rolDonante =
                  new com.donatrack.donaciones.domain.entities.roles.Donante();
              rolDonante.setFechaAlta(java.time.LocalDate.now());
              datosNuevos.agregarRol(rolDonante);
            }
            personaRepository.guardar(datosNuevos);
            creados++;
          }
        } catch (RuntimeException ex) {
          omitidos++;
          log.warn("Fila CSV {} omitida por formato inválido: {}", numeroLinea, ex.getMessage());
        }
      }
      log.info(
          "Importación CSV completada: {} donantes creados, {} actualizados, {} filas omitidas",
          creados,
          actualizados,
          omitidos);
    } catch (IOException e) {
      log.error("Error al intentar leer el contenido CSV: {}", e.getMessage());
    }
  }

  private char detectarSeparador(String encabezado) {
    String limpio = encabezado.replaceAll("^\\uFEFF", "");
    int comas = 0;
    int puntoYComa = 0;
    boolean enComillas = false;
    for (int i = 0; i < limpio.length(); i++) {
      char c = limpio.charAt(i);
      if (c == '"') {
        enComillas = !enComillas;
      } else if (!enComillas) {
        if (c == ',') {
          comas++;
        } else if (c == ';') {
          puntoYComa++;
        }
      }
    }
    return puntoYComa > comas ? ';' : ',';
  }

  static String[] parsearLineaCsv(String linea, char separador) {
    java.util.List<String> campos = new java.util.ArrayList<>();
    StringBuilder actual = new StringBuilder();
    boolean enComillas = false;
    for (int i = 0; i < linea.length(); i++) {
      char c = linea.charAt(i);
      if (c == '"') {
        if (enComillas && i + 1 < linea.length() && linea.charAt(i + 1) == '"') {
          actual.append('"');
          i++;
        } else {
          enComillas = !enComillas;
        }
      } else if (c == separador && !enComillas) {
        campos.add(actual.toString().trim());
        actual.setLength(0);
      } else {
        actual.append(c);
      }
    }
    campos.add(actual.toString().trim());
    return campos.toArray(new String[0]);
  }
}
