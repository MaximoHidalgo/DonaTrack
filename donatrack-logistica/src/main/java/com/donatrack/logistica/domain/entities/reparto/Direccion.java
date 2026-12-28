package com.donatrack.logistica.domain.entities.reparto;

import java.util.Locale;
import java.util.Objects;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class Direccion {
  private String calle;
  private String altura;
  private String localidad;

  private static String normalizar(String valor) {
    return valor == null ? "" : valor.trim().toLowerCase(Locale.ROOT);
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (!(o instanceof Direccion that)) {
      return false;
    }
    return Objects.equals(normalizar(calle), normalizar(that.calle))
        && Objects.equals(normalizar(altura), normalizar(that.altura))
        && Objects.equals(normalizar(localidad), normalizar(that.localidad));
  }

  @Override
  public int hashCode() {
    return Objects.hash(normalizar(calle), normalizar(altura), normalizar(localidad));
  }
}
