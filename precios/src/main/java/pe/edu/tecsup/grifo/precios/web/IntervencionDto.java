package pe.edu.tecsup.grifo.precios.web;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Lo que necesita al dueño: lo que el automático no puede resolver solo ({@code requieren}) y los precios de
 * emergencia en vigor ({@code emergencias}).
 */
public record IntervencionDto(List<Requiere> requieren, List<EmergenciaVigente> emergencias) {

    /** {@code tipo}: CALCULO_RETENIDO (sede, producto, calculo) o LISTA_ILEGIBLE (url). {@code desde}: desde cuándo. */
    public record Requiere(String tipo, String sede, String producto, String nombreProducto, Long calculoId,
            BigDecimal precioCalculado, BigDecimal precioPublicado, String motivo, OffsetDateTime desde, String lista,
            String url) {
    }

    public record EmergenciaVigente(String sede, String producto, String nombreProducto, BigDecimal precio,
            BigDecimal precioAnterior, String motivo, OffsetDateTime desde, Integer usuario, String listaBase) {
    }
}
