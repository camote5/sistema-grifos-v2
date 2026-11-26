package pe.edu.tecsup.grifo.central;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import pe.edu.tecsup.grifo.central.BandejaDeSalida.Leido;

/**
 * Envía al centro lo anotado en la bandeja de salida (docs/v2/backend.md 4.21): cada 5 s, por lotes y en orden.
 * Vender nunca espera a este envío. Si el centro no responde, lo pendiente se queda en la bandeja y se reintenta con
 * espera creciente (10 s, 20 s, 40 s… hasta 5 minutos); al volver la conexión se pone al día solo.
 */
@Component
@EnableScheduling
public class EnvioAlCentro {

    private static final Logger log = LoggerFactory.getLogger(EnvioAlCentro.class);
    static final int POR_LOTE = 300;
    static final int LOTES_POR_PASADA = 20;
    private static final Duration ESPERA_MAXIMA = Duration.ofMinutes(5);
    private static final Duration CADA_CUANTO_EL_STOCK = Duration.ofMinutes(1);
    private static final Duration CADA_CUANTO_LA_PURGA = Duration.ofHours(1);
    /** Los eventos enviados se guardan unos días por si hay que revisar qué salió. */
    private static final Duration GUARDAR_ENVIADOS = Duration.ofDays(3);

    private final ClienteCentral cliente;
    private final BandejaDeSalida bandeja;
    private boolean preparada;
    private int fallas;
    private Instant noAntesDe = Instant.MIN;
    private Instant stockEn = Instant.MIN;
    private Instant purgaEn = Instant.MIN;

    public EnvioAlCentro(ClienteCentral cliente, BandejaDeSalida bandeja) {
        this.cliente = cliente;
        this.bandeja = bandeja;
    }

    @Scheduled(fixedDelayString = "${grifo.central.envio.intervalo:PT5S}",
            initialDelayString = "${grifo.central.envio.espera-inicial:PT15S}")
    public synchronized void enviar() {
        try {
            if (!preparada) {
                if (cliente.activo()) {
                    bandeja.activar();
                } else {
                    bandeja.apagar();
                }
                preparada = true;
            }
            if (!cliente.activo() || Instant.now().isBefore(noAntesDe)) {
                return;
            }
            enviarLoPendiente();
            if (fallas > 0) {
                log.info("El centro volvió a recibir: la sincronización se pone al día");
                fallas = 0;
            }
        } catch (RuntimeException e) {
            fallas++;
            Duration espera = Duration.ofSeconds(5L << Math.min(fallas, 6));
            noAntesDe = Instant.now().plus(espera.compareTo(ESPERA_MAXIMA) > 0 ? ESPERA_MAXIMA : espera);
            if (fallas == 1 || fallas % 20 == 0) {
                log.warn("No se pudo enviar al centro (lo pendiente queda guardado y se reintenta): {}", e.getMessage());
            }
        }
    }

    private void enviarUnaPorUna(Leido leido, long lote) {
        for (BandejaDeSalida.Fila fila : leido.filas()) {
            try {
                cliente.enviar(new ClienteCentral.Lote(ClienteCentral.VERSION, lote, List.of(fila)));
            } catch (HttpClientErrorException.BadRequest rechazada) {
                log.error("El centro rechazó la fila {} {}: se aparta para no detener a las demás ({})", fila.tabla(),
                        fila.id(), rechazada.getMessage());
                bandeja.apartar(leido.eventosDe(fila), rechazada.getResponseBodyAsString());
            }
        }
        // lo que entró y lo de tablas que esta versión no envía; lo apartado ya no está pendiente
        bandeja.marcarEnviados(leido.eventos(), lote);
    }

    /** Envía ahora, sin mirar la espera: para las pruebas y para forzar una puesta al día. */
    void enviarLoPendiente() {
        Instant ahora = Instant.now();
        if (ahora.isAfter(stockEn)) {
            bandeja.anotarStockQueCambio();
            stockEn = ahora.plus(CADA_CUANTO_EL_STOCK);
        }
        for (int i = 0; i < LOTES_POR_PASADA; i++) {
            Leido leido = bandeja.leer(POR_LOTE);
            if (leido.vacio()) {
                break;
            }
            long lote = bandeja.siguienteLote();
            if (!leido.filas().isEmpty()) {
                try {
                    cliente.enviar(new ClienteCentral.Lote(ClienteCentral.VERSION, lote, leido.filas()));
                } catch (HttpClientErrorException.BadRequest rechazado) {
                    // El centro no acepta alguna fila y por eso rechazó el lote entero. Sin esto la cola de la sede
                    // quedaría detenida para siempre: se envía fila por fila y se aparta solo la que no entra.
                    enviarUnaPorUna(leido, lote);
                    continue;
                }
            }
            bandeja.marcarEnviados(leido.eventos(), lote);
            if (leido.eventos().size() < POR_LOTE) {
                break;
            }
        }
        if (ahora.isAfter(purgaEn)) {
            bandeja.purgar(GUARDAR_ENVIADOS);
            purgaEn = ahora.plus(CADA_CUANTO_LA_PURGA);
        }
    }
}
