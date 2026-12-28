package com.donatrack.auth.application.service;

import com.donatrack.auth.domain.entities.Usuario;
import com.donatrack.auth.infrastructure.adapters.in.api.dto.LoginRequest;
import com.donatrack.auth.infrastructure.adapters.in.api.dto.TokenResponse;
import com.donatrack.auth.infrastructure.adapters.in.api.dto.UserInfoDto;
import com.donatrack.auth.infrastructure.adapters.out.jwt.JwtService;
import com.donatrack.auth.infrastructure.adapters.out.persistence.UsuarioRepository;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
@lombok.extern.slf4j.Slf4j
public class AuthService {

  private final UsuarioRepository usuarioRepository;
  private final JwtService jwtService;
  private final PasswordEncoder passwordEncoder;

  // Cache en memoria para codigos de autorizacion de un solo uso (SSO)
  // key: code, value: (Usuario, expiraInstant)
  private final Map<String, CodeEntry> exchangeCodes = new ConcurrentHashMap<>();

  private record CodeEntry(Usuario usuario, Instant expiresAt) {}

  public AuthService(
      UsuarioRepository usuarioRepository, JwtService jwtService, PasswordEncoder passwordEncoder) {
    this.usuarioRepository = usuarioRepository;
    this.jwtService = jwtService;
    this.passwordEncoder = passwordEncoder;
  }

  public TokenResponse login(LoginRequest request) {
    if (request == null
        || request.username() == null
        || request.username().isBlank()
        || request.password() == null
        || request.password().isEmpty()) {
      throw new IllegalArgumentException("Credenciales inválidas");
    }
    String identificador = request.username().trim().toLowerCase();
    Usuario usuario =
        usuarioRepository
            .findByUsername(identificador)
            .or(() -> usuarioRepository.findByEmail(identificador))
            .orElseThrow(() -> new IllegalArgumentException("Credenciales inválidas"));

    if (!passwordEncoder.matches(request.password(), usuario.getPassword())) {
      throw new IllegalArgumentException("Credenciales inválidas");
    }

    return construirTokenResponse(usuario);
  }

  public TokenResponse registrarUsuario(
      com.donatrack.auth.infrastructure.adapters.in.api.dto.RegisterRequest request) {
    if (request == null
        || request.username() == null
        || request.username().isBlank()
        || request.email() == null
        || request.email().isBlank()
        || request.password() == null
        || request.password().isBlank()
        || request.nombre() == null
        || request.nombre().isBlank()) {
      throw new IllegalArgumentException(
          "Todos los campos obligatorios (username, email, password, nombre) son requeridos");
    }
    String username = request.username().trim().toLowerCase();
    String email = request.email().trim().toLowerCase();

    if (usuarioRepository.existsByUsername(username)) {
      throw new IllegalArgumentException(
          "El nombre de usuario '" + username + "' ya está registrado");
    }
    if (usuarioRepository.existsByEmail(email)) {
      throw new IllegalArgumentException("El correo '" + email + "' ya está registrado");
    }

    com.donatrack.auth.domain.entities.Rol rol = com.donatrack.auth.domain.entities.Rol.DONANTE;
    if (request.rol() != null && !request.rol().isBlank()) {
      String rolNormalizado = request.rol().trim().toUpperCase(java.util.Locale.ROOT);
      final com.donatrack.auth.domain.entities.Rol solicitado;
      try {
        solicitado = com.donatrack.auth.domain.entities.Rol.valueOf(rolNormalizado);
      } catch (IllegalArgumentException ex) {
        throw new IllegalArgumentException(
            "Rol inválido para registro público: " + request.rol().trim());
      }
      if (solicitado != com.donatrack.auth.domain.entities.Rol.DONANTE
          && solicitado != com.donatrack.auth.domain.entities.Rol.BENEFICIARIA_PENDIENTE) {
        throw new IllegalArgumentException(
            "No está permitido registrarse directamente con rol " + solicitado.name());
      }
      rol = solicitado;
    }

    Usuario nuevo =
        Usuario.builder()
            .username(username)
            .password(passwordEncoder.encode(request.password()))
            .nombre(request.nombre().trim())
            .email(email)
            .rol(rol)
            .personaId(UUID.randomUUID())
            .proveedorOAuth("LOCAL")
            .build();

    Usuario guardado = usuarioRepository.save(nuevo);
    return construirTokenResponse(guardado);
  }

  public java.util.List<Map<String, Object>> listarUsuarios() {
    return usuarioRepository.findAll().stream()
        .map(
            u -> {
              Map<String, Object> map = new java.util.LinkedHashMap<>();
              map.put("id", u.getId() != null ? u.getId().toString() : "");
              map.put("username", u.getUsername());
              map.put("nombre", u.getNombre());
              map.put("email", u.getEmail());
              map.put("rol", u.getRol().name());
              map.put("personaId", u.getPersonaId() != null ? u.getPersonaId().toString() : "");
              map.put("proveedorOAuth", u.getProveedorOAuth());
              map.put(
                  "descripcion",
                  u.getDescripcion() != null
                      ? u.getDescripcion()
                      : "Comprometidos con una logística solidaria eficiente y transparente.");
              map.put(
                  "ubicacion",
                  u.getUbicacion() != null ? u.getUbicacion() : "Buenos Aires, Argentina");
              map.put(
                  "fechaCreacion",
                  u.getFechaCreacion() != null ? u.getFechaCreacion().toString() : "");
              return map;
            })
        .collect(java.util.stream.Collectors.toList());
  }

  public void cambiarRolUsuario(UUID usuarioId, String nuevoRolStr) {
    if (nuevoRolStr == null || nuevoRolStr.isBlank()) {
      throw new IllegalArgumentException("El nuevo rol no puede estar vacío");
    }
    Usuario usuario =
        usuarioRepository
            .findById(usuarioId)
            .or(() -> usuarioRepository.findByPersonaId(usuarioId))
            .orElseThrow(
                () -> new IllegalArgumentException("Usuario no encontrado con ID: " + usuarioId));
    com.donatrack.auth.domain.entities.Rol nuevoRol =
        com.donatrack.auth.domain.entities.Rol.valueOf(nuevoRolStr.trim().toUpperCase());
    usuario.setRol(nuevoRol);
    usuarioRepository.save(usuario);
  }

  public void resetearPasswordTemporal(UUID usuarioId) {
    Usuario usuario =
        usuarioRepository
            .findById(usuarioId)
            .or(() -> usuarioRepository.findByPersonaId(usuarioId))
            .orElseThrow(
                () -> new IllegalArgumentException("Usuario no encontrado con ID: " + usuarioId));
    usuario.setPassword(passwordEncoder.encode("password123"));
    usuarioRepository.save(usuario);
    log.info(
        "Contraseña del usuario {} ({}) restablecida por el Administrador",
        usuario.getUsername(),
        usuario.getEmail());
  }

  private static final int MAX_EXCHANGE_CODES = 10_000;

  public String generarCodigoIntercambio(Usuario usuario) {
    if (exchangeCodes.size() >= MAX_EXCHANGE_CODES) {
      limpiarCodigosExpirados();
      if (exchangeCodes.size() >= MAX_EXCHANGE_CODES) {
        exchangeCodes.entrySet().stream()
            .min(java.util.Comparator.comparing(e -> e.getValue().expiresAt()))
            .ifPresent(e -> exchangeCodes.remove(e.getKey()));
      }
    }
    String code = UUID.randomUUID().toString();
    exchangeCodes.put(code, new CodeEntry(usuario, Instant.now().plusSeconds(60)));
    return code;
  }

  public TokenResponse exchangeCode(String code) {
    if (code == null || code.isBlank()) {
      throw new IllegalArgumentException("Código de intercambio inválido o expirado");
    }
    CodeEntry entry = exchangeCodes.remove(code.trim());
    if (entry == null || entry.expiresAt().isBefore(Instant.now())) {
      throw new IllegalArgumentException("Código de intercambio inválido o expirado");
    }
    return construirTokenResponse(entry.usuario());
  }

  /** Desaloja periódicamente códigos SSO de un solo uso expirados para evitar fugas de memoria. */
  @Scheduled(fixedRate = 300_000)
  public int limpiarCodigosExpirados() {
    return limpiarCodigosExpirados(Instant.now());
  }

  public int limpiarCodigosExpirados(Instant referencia) {
    java.util.concurrent.atomic.AtomicInteger eliminados =
        new java.util.concurrent.atomic.AtomicInteger(0);
    exchangeCodes
        .entrySet()
        .removeIf(
            e -> {
              if (e.getValue().expiresAt().isBefore(referencia)) {
                eliminados.incrementAndGet();
                return true;
              }
              return false;
            });
    int total = eliminados.get();
    if (total > 0) {
      log.debug("Desalojados {} códigos SSO expirados de memoria", total);
    }
    return total;
  }

  public int cantidadCodigosPendientes() {
    return exchangeCodes.size();
  }

  public Usuario obtenerOCrearUsuarioSocial(String email, String nombre, String proveedor) {
    if (email == null || email.isBlank()) {
      throw new IllegalArgumentException("El correo del proveedor social es obligatorio");
    }
    String emailNormalizado = email.trim().toLowerCase(java.util.Locale.ROOT);
    return usuarioRepository
        .findByEmail(emailNormalizado)
        .orElseGet(
            () -> {
              String usernameBase = emailNormalizado.split("@")[0].replaceAll("[^a-z0-9]", "");
              if (usernameBase.isEmpty()) {
                usernameBase = "usuario";
              }
              String username = usernameBase;
              int suffix = 1;
              while (usuarioRepository.existsByUsername(username)) {
                username = usernameBase + suffix++;
              }
              Usuario nuevo =
                  Usuario.builder()
                      .username(username)
                      .password(passwordEncoder.encode(UUID.randomUUID().toString()))
                      .nombre(nombre != null && !nombre.isBlank() ? nombre.trim() : username)
                      .email(emailNormalizado)
                      .rol(com.donatrack.auth.domain.entities.Rol.DONANTE)
                      .proveedorOAuth(proveedor)
                      .personaId(UUID.randomUUID())
                      .build();
              return usuarioRepository.save(nuevo);
            });
  }

  public void actualizarPerfil(UUID usuarioId, String descripcion, String ubicacion) {
    Usuario usuario =
        usuarioRepository
            .findById(usuarioId)
            .or(() -> usuarioRepository.findByPersonaId(usuarioId))
            .orElseThrow(
                () -> new IllegalArgumentException("Usuario no encontrado con ID: " + usuarioId));
    if (descripcion != null && !descripcion.isBlank()) {
      usuario.setDescripcion(descripcion.trim());
    }
    if (ubicacion != null && !ubicacion.isBlank()) {
      usuario.setUbicacion(ubicacion.trim());
    }
    usuarioRepository.save(usuario);
  }

  public Map<String, Object> obtenerPerfil(UUID usuarioId) {
    Usuario usuario =
        usuarioRepository
            .findById(usuarioId)
            .or(() -> usuarioRepository.findByPersonaId(usuarioId))
            .orElseThrow(
                () -> new IllegalArgumentException("Usuario no encontrado con ID: " + usuarioId));
    Map<String, Object> map = new java.util.LinkedHashMap<>();
    map.put("id", usuario.getId().toString());
    map.put("username", usuario.getUsername());
    map.put("nombre", usuario.getNombre());
    map.put("email", usuario.getEmail());
    map.put("rol", usuario.getRol().name());
    map.put(
        "descripcion",
        usuario.getDescripcion() != null
            ? usuario.getDescripcion()
            : "Comprometidos con una logística solidaria eficiente y transparente.");
    map.put(
        "ubicacion",
        usuario.getUbicacion() != null ? usuario.getUbicacion() : "Buenos Aires, Argentina");
    return map;
  }

  public UserInfoDto construirUserInfoDto(Usuario usuario) {
    return new UserInfoDto(
        usuario.getId(),
        usuario.getUsername(),
        usuario.getNombre(),
        usuario.getEmail(),
        usuario.getRol().name(),
        usuario.getPersonaId(),
        usuario.getDescripcion() != null
            ? usuario.getDescripcion()
            : "Comprometidos con una logística solidaria eficiente y transparente.",
        usuario.getUbicacion() != null ? usuario.getUbicacion() : "Buenos Aires, Argentina");
  }

  public TokenResponse construirTokenResponse(Usuario usuario) {
    if (usuario.getPersonaId() == null) {
      usuario.setPersonaId(UUID.randomUUID());
      usuario = usuarioRepository.save(usuario);
    }
    String token = jwtService.generarToken(usuario);
    return new TokenResponse(
        token, jwtService.getExpiresInSeconds(), construirUserInfoDto(usuario));
  }
}
