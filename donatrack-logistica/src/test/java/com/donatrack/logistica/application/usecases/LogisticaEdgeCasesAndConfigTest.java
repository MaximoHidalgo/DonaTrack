package com.donatrack.logistica.application.usecases;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.donatrack.logistica.application.ports.out.*;
import com.donatrack.logistica.domain.entities.entregas.Entrega;
import com.donatrack.logistica.domain.entities.entregas.EstadoEntrega;
import com.donatrack.logistica.domain.entities.planificacion.ItemPlanificacion;
import com.donatrack.logistica.domain.entities.reparto.*;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LogisticaEdgeCasesAndConfigTest {

  @Test
  @DisplayName("Doble clic en iniciarRuta() no revierte entregas ya ENTREGADA o NO_RECIBIDA")
  void dobleIniciarRutaNoPisaEntregasFinalizadas() {
    Entrega entregada = new Entrega(UUID.randomUUID(), EstadoEntrega.ENTREGADA, 10.0, 0.5, null);
    Entrega fallida = new Entrega(UUID.randomUUID(), EstadoEntrega.NO_RECIBIDA, 10.0, 0.5, null);
    Entrega pendiente = new Entrega(UUID.randomUUID(), EstadoEntrega.PENDIENTE, 10.0, 0.5, null);

    Parada parada = new Parada();
    parada.setOrden(1);
    parada.setEntregas(List.of(entregada, fallida, pendiente));

    RutaDeReparto ruta = new RutaDeReparto();
    ruta.setId(UUID.randomUUID());
    ruta.setFechaOperativa(LocalDate.now());
    ruta.setIniciada(true);
    ruta.setParadas(List.of(parada));

    ruta.iniciarRuta();

    assertEquals(EstadoEntrega.ENTREGADA, entregada.getEstado());
    assertEquals(EstadoEntrega.NO_RECIBIDA, fallida.getEstado());
    assertEquals(EstadoEntrega.EN_TRASLADO, pendiente.getEstado());
  }

  @Test
  @DisplayName(
      "Cambio de config max-donaciones-por-lote=2 particiona 5 ítems en 3 solicitudes (2+2+1)")
  void planificacionRespetaTamanoDeLoteConfigurable() {
    ItemPlanificacionRepositoryPort itemRepo = mock(ItemPlanificacionRepositoryPort.class);
    CamionRepositoryPort camionRepo = mock(CamionRepositoryPort.class);
    ChoferRepositoryPort choferRepo = mock(ChoferRepositoryPort.class);
    RutaDeRepartoRepositoryPort rutaRepo = mock(RutaDeRepartoRepositoryPort.class);
    SolicitudPlanificacionRepositoryPort solRepo = mock(SolicitudPlanificacionRepositoryPort.class);

    Direccion dir = new Direccion("Av. Rivadavia", "1000", "CABA");
    List<ItemPlanificacion> items =
        List.of(
            new ItemPlanificacion(UUID.randomUUID(), 10.0, 0.5, dir),
            new ItemPlanificacion(UUID.randomUUID(), 10.0, 0.5, dir),
            new ItemPlanificacion(UUID.randomUUID(), 10.0, 0.5, dir),
            new ItemPlanificacion(UUID.randomUUID(), 10.0, 0.5, dir),
            new ItemPlanificacion(UUID.randomUUID(), 10.0, 0.5, dir));

    when(itemRepo.obtenerTodos()).thenReturn(items);
    when(camionRepo.obtenerTodos())
        .thenReturn(List.of(new Camion(UUID.randomUUID(), "AA111BB", 20.0, 3.0, 5000.0)));
    when(choferRepo.obtenerTodos()).thenReturn(List.of(new Chofer(UUID.randomUUID(), "CH-1", "A")));

    PlanificacionRutasUseCase useCase =
        new PlanificacionRutasUseCase(itemRepo, camionRepo, choferRepo, rutaRepo, solRepo, 2);

    useCase.procesarPlanificacionesPendientes();

    org.mockito.ArgumentCaptor<
            com.donatrack.logistica.domain.entities.planificacion.SolicitudPlanificacion>
        solCaptor =
            org.mockito.ArgumentCaptor.forClass(
                com.donatrack.logistica.domain.entities.planificacion.SolicitudPlanificacion.class);
    verify(solRepo, times(3)).guardar(solCaptor.capture());
    assertEquals(2, solCaptor.getAllValues().get(0).getIdsDonaciones().size());
    assertEquals(2, solCaptor.getAllValues().get(1).getIdsDonaciones().size());
    assertEquals(1, solCaptor.getAllValues().get(2).getIdsDonaciones().size());
    verify(itemRepo).eliminarTodos(any());
  }

  @Test
  @DisplayName("Cambio de config inválido max-donaciones-por-lote=0 sanea a 1 lote por ítem")
  void planificacionConLoteCeroSaneaA1() {
    ItemPlanificacionRepositoryPort itemRepo = mock(ItemPlanificacionRepositoryPort.class);
    CamionRepositoryPort camionRepo = mock(CamionRepositoryPort.class);
    ChoferRepositoryPort choferRepo = mock(ChoferRepositoryPort.class);
    RutaDeRepartoRepositoryPort rutaRepo = mock(RutaDeRepartoRepositoryPort.class);
    SolicitudPlanificacionRepositoryPort solRepo = mock(SolicitudPlanificacionRepositoryPort.class);

    Direccion dir = new Direccion("Corrientes", "500", "CABA");
    when(itemRepo.obtenerTodos())
        .thenReturn(
            List.of(
                new ItemPlanificacion(UUID.randomUUID(), 5.0, 0.2, dir),
                new ItemPlanificacion(UUID.randomUUID(), 5.0, 0.2, dir)));
    when(camionRepo.obtenerTodos())
        .thenReturn(List.of(new Camion(UUID.randomUUID(), "AA111BB", 20.0, 3.0, 5000.0)));
    when(choferRepo.obtenerTodos()).thenReturn(List.of(new Chofer(UUID.randomUUID(), "CH-1", "A")));

    PlanificacionRutasUseCase useCase =
        new PlanificacionRutasUseCase(itemRepo, camionRepo, choferRepo, rutaRepo, solRepo, 0);

    useCase.procesarPlanificacionesPendientes();

    verify(solRepo, times(2)).guardar(any());
  }

  @Test
  @DisplayName(
      "Agrupa entregas con instancias distintas de Direccion y no persiste rutas fantasma vacías")
  void agrupaDireccionesDistintasYEvitaRutasVacias() {
    ItemPlanificacionRepositoryPort itemRepo = mock(ItemPlanificacionRepositoryPort.class);
    CamionRepositoryPort camionRepo = mock(CamionRepositoryPort.class);
    ChoferRepositoryPort choferRepo = mock(ChoferRepositoryPort.class);
    RutaDeRepartoRepositoryPort rutaRepo = mock(RutaDeRepartoRepositoryPort.class);
    SolicitudPlanificacionRepositoryPort solRepo = mock(SolicitudPlanificacionRepositoryPort.class);

    // Instancias separadas (como hidrata MongoDB) con diferencia de mayúsculas/espacios
    ItemPlanificacion i1 =
        new ItemPlanificacion(
            UUID.randomUUID(), 200.0, 2.0, new Direccion("Av. Rivadavia", "1200", "CABA"));
    ItemPlanificacion i2 =
        new ItemPlanificacion(
            UUID.randomUUID(), 150.0, 1.5, new Direccion(" av. rivadavia ", "1200", "caba"));

    when(itemRepo.obtenerTodos()).thenReturn(List.of(i1, i2));
    // Primer camión chico (100 kg) no soporta i1 -> debe saltar al segundo camión (1000 kg) sin
    // guardar ruta vacía
    when(camionRepo.obtenerTodos())
        .thenReturn(
            List.of(
                new Camion(UUID.randomUUID(), "CHICO1", 1.0, 2.0, 100.0),
                new Camion(UUID.randomUUID(), "GRANDE2", 20.0, 3.0, 1000.0)));
    when(choferRepo.obtenerTodos())
        .thenReturn(
            List.of(
                new Chofer(UUID.randomUUID(), "CH-1", "Chofer 1"),
                new Chofer(UUID.randomUUID(), "CH-2", "Chofer 2")));

    PlanificacionRutasUseCase useCase =
        new PlanificacionRutasUseCase(itemRepo, camionRepo, choferRepo, rutaRepo, solRepo, 100);
    useCase.procesarPlanificacionesPendientes();

    org.mockito.ArgumentCaptor<RutaDeReparto> rutaCaptor =
        org.mockito.ArgumentCaptor.forClass(RutaDeReparto.class);
    verify(rutaRepo, times(1)).guardar(rutaCaptor.capture());
    RutaDeReparto creada = rutaCaptor.getValue();
    assertEquals("GRANDE2", creada.getCamion().getPatente());
    assertEquals(1, creada.getParadas().size());
    assertEquals(2, creada.getParadas().get(0).getEntregas().size());
  }

  @Test
  @DisplayName(
      "IniciarRutaService: Doble inicio sobre ruta ya iniciada no republica RutaIniciadaEvent")
  void iniciarRutaServiceDobleClicNoRepublicaEvento() {
    RutaDeRepartoRepositoryPort rutaRepo = mock(RutaDeRepartoRepositoryPort.class);
    org.springframework.context.ApplicationEventPublisher publisher =
        mock(org.springframework.context.ApplicationEventPublisher.class);

    UUID rutaId = UUID.randomUUID();
    Entrega entregada = new Entrega(UUID.randomUUID(), EstadoEntrega.ENTREGADA, 10.0, 0.5, null);
    Entrega enTraslado = new Entrega(UUID.randomUUID(), EstadoEntrega.EN_TRASLADO, 10.0, 0.5, null);
    Parada parada =
        new Parada(1, new Direccion("Salta", "100", "CABA"), null, List.of(entregada, enTraslado));

    RutaDeReparto ruta =
        new RutaDeReparto(
            rutaId,
            LocalDate.now(),
            true,
            new Camion(UUID.randomUUID(), "AA111BB", 10.0, 2.5, 1000.0),
            new Chofer(UUID.randomUUID(), "CH-1", "Juan"),
            List.of(parada));
    when(rutaRepo.buscarPorId(rutaId)).thenReturn(java.util.Optional.of(ruta));

    IniciarRutaService service = new IniciarRutaService(rutaRepo, publisher);
    service.iniciarRuta(rutaId, "CH-1");

    verify(rutaRepo).guardar(ruta);
    verify(publisher, never()).publishEvent(any());
  }
}
