package com.donatrack.logistica.domain.entities.reparto;

import com.donatrack.logistica.domain.entities.entregas.Entrega;
import com.donatrack.logistica.domain.entities.entregas.EstadoEntrega;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class RutaDeReparto {
  private UUID id;
  private LocalDate fechaOperativa;
  private Boolean iniciada = false;
  private Camion camion;
  private Chofer chofer;
  private List<Parada> paradas;

  public void iniciarRuta() {
    iniciarRutaYObtenerTransicionadas();
  }

  /**
   * Inicia la ruta de forma idempotente y devuelve únicamente los IDs de las entregas que
   * efectivamente pasaron de PENDIENTE (o null) a EN_TRASLADO, sin alterar entregas finalizadas.
   */
  public List<UUID> iniciarRutaYObtenerTransicionadas() {
    this.iniciada = true;
    List<UUID> transicionadas = new ArrayList<>();
    if (this.paradas != null) {
      for (Parada parada : this.paradas) {
        if (parada.getEntregas() != null) {
          for (Entrega entrega : parada.getEntregas()) {
            if (entrega.getEstado() == null || entrega.getEstado() == EstadoEntrega.PENDIENTE) {
              entrega.marcarEnTraslado();
              if (entrega.getIdEntrega() != null) {
                transicionadas.add(entrega.getIdEntrega());
              }
            }
          }
        }
      }
    }
    return transicionadas;
  }
}
