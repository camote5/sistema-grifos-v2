package pe.edu.tecsup.grifo.precios.fuentes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import pe.edu.tecsup.grifo.precios.comun.Fechas;
import pe.edu.tecsup.grifo.precios.precio.Senal;
import pe.edu.tecsup.grifo.precios.precio.SenalRepository;

/**
 * Señales de contexto: tipo de cambio (SUNAT, si falla BCRP, si falla er-api) y petróleo. El cálculo v1 no las usa.
 * Ningún método lanza: ante un fallo se registra un aviso y no se guarda nada.
 */
@Component
public class RecolectorSenales {

    private static final Logger log = LoggerFactory.getLogger(RecolectorSenales.class);
    private static final Map<String, Integer> MESES = Map.ofEntries(
            Map.entry("ENE", 1), Map.entry("FEB", 2), Map.entry("MAR", 3), Map.entry("ABR", 4),
            Map.entry("MAY", 5), Map.entry("JUN", 6), Map.entry("JUL", 7), Map.entry("AGO", 8),
            Map.entry("SET", 9), Map.entry("SEP", 9), Map.entry("OCT", 10), Map.entry("NOV", 11),
            Map.entry("DIC", 12));

    private final JsonMapper json = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    private final ClienteFuentes cliente;
    private final SenalRepository senales;
    private final String urlSunat;
    private final String urlBcrp;
    private final String urlErApi;
    private final String urlPetroleoDemo;
    private final String urlPetroleoConClave;
    private final String clavePetroleo;

    public RecolectorSenales(ClienteFuentes cliente, SenalRepository senales,
            @Value("${grifo.precios.fuentes.sunat:https://api.apis.net.pe/v1/tipo-cambio-sunat}") String urlSunat,
            @Value("${grifo.precios.fuentes.bcrp:https://estadisticas.bcrp.gob.pe/estadisticas/series/api/PD04637PD-PD04638PD/json}")
            String urlBcrp,
            @Value("${grifo.precios.fuentes.er-api:https://open.er-api.com/v6/latest/USD}") String urlErApi,
            @Value("${grifo.precios.fuentes.oilprice-demo:https://api.oilpriceapi.com/v1/demo/prices}")
            String urlPetroleoDemo,
            @Value("${grifo.precios.fuentes.oilprice:https://api.oilpriceapi.com/v1/prices/latest?by_code=BRENT_CRUDE_USD}")
            String urlPetroleoConClave,
            @Value("${GRIFO_OILPRICE_CLAVE:}") String clavePetroleo) {
        this.cliente = cliente;
        this.senales = senales;
        this.urlSunat = urlSunat;
        this.urlBcrp = urlBcrp;
        this.urlErApi = urlErApi;
        this.urlPetroleoDemo = urlPetroleoDemo;
        this.urlPetroleoConClave = urlPetroleoConClave;
        this.clavePetroleo = clavePetroleo == null ? "" : clavePetroleo.trim();
    }

    /** Guarda TC_COMPRA y TC_VENTA con la primera fuente que responda: SUNAT, BCRP o er-api. */
    public void tipoDeCambio() {
        List<Senal> guardar = intentar("SUNAT", this::deSunat)
                .or(() -> intentar("BCRP", this::deBcrp))
                .or(() -> intentar("ER_API", this::deErApi))
                .orElse(List.of());
        if (guardar.isEmpty()) {
            log.warn("No se pudo obtener el tipo de cambio de ninguna fuente");
            return;
        }
        senales.saveAll(guardar);
    }

    /** Guarda BRENT y, si viene, WTI. */
    public void petroleo() {
        try {
            JsonNode raiz = json.readTree(clavePetroleo.isEmpty() ? cliente.texto(urlPetroleoDemo) : conClave());
            JsonNode datos = raiz.path("data");
            List<Senal> guardar = new ArrayList<>();
            JsonNode precios = datos.path("prices");
            if (precios.isArray()) {
                precios.forEach(p -> {
                    String codigo = p.path("code").asString("");
                    if (codigo.equals("BRENT_CRUDE_USD")) {
                        guardar.add(petroleo("BRENT", p));
                    } else if (codigo.equals("WTI_USD")) {
                        guardar.add(petroleo("WTI", p));
                    }
                });
            } else if (datos.path("code").asString("").equals("BRENT_CRUDE_USD")) {
                guardar.add(petroleo("BRENT", datos));
            }
            if (guardar.stream().noneMatch(s -> s.getTipo().equals("BRENT"))) {
                log.warn("La respuesta de OilPriceAPI no trae el Brent");
                return;
            }
            senales.saveAll(guardar);
        } catch (RuntimeException e) {
            log.warn("No se pudo obtener el precio del petróleo: {}", e.getMessage());
        }
    }

    private String conClave() {
        return cliente.cliente().get().uri(urlPetroleoConClave)
                .header("Authorization", "Token " + clavePetroleo).retrieve().body(String.class);
    }

    private Senal petroleo(String tipo, JsonNode nodo) {
        BigDecimal valor = positivo(nodo.path("price").decimalValue(), "price");
        return new Senal(tipo, valor, "OILPRICEAPI", instante(nodo.path("updated_at").asString("")), Fechas.ahora());
    }

    // ---------- tipo de cambio ----------

    private Optional<List<Senal>> intentar(String fuente, java.util.function.Supplier<List<Senal>> lector) {
        try {
            List<Senal> r = lector.get();
            return r.isEmpty() ? Optional.empty() : Optional.of(r);
        } catch (RuntimeException e) {
            log.warn("Tipo de cambio: {} no respondió bien ({})", fuente, e.getMessage());
            return Optional.empty();
        }
    }

    private List<Senal> deSunat() {
        JsonNode r = json.readTree(cliente.texto(urlSunat));
        OffsetDateTime fecha = Fechas.inicioDelDia(LocalDate.parse(r.path("fecha").asString("")));
        return List.of(
                new Senal("TC_COMPRA", positivo(r.path("compra").decimalValue(), "compra"), "SUNAT", fecha, Fechas.ahora()),
                new Senal("TC_VENTA", positivo(r.path("venta").decimalValue(), "venta"), "SUNAT", fecha, Fechas.ahora()));
    }

    /** El último periodo cuyos valores no son "n.d.". Serie: [compra, venta]. */
    private List<Senal> deBcrp() {
        JsonNode periodos = json.readTree(cliente.texto(urlBcrp)).path("periods");
        for (int i = periodos.size() - 1; i >= 0; i--) {
            JsonNode valores = periodos.get(i).path("values");
            if (valores.size() < 2 || !numerico(valores.get(0)) || !numerico(valores.get(1))) {
                continue;
            }
            OffsetDateTime fecha = Fechas.inicioDelDia(fechaBcrp(periodos.get(i).path("name").asString("")));
            return List.of(
                    new Senal("TC_COMPRA", positivo(new BigDecimal(valores.get(0).asString()), "compra"), "BCRP", fecha,
                            Fechas.ahora()),
                    new Senal("TC_VENTA", positivo(new BigDecimal(valores.get(1).asString()), "venta"), "BCRP", fecha,
                            Fechas.ahora()));
        }
        return List.of();
    }

    private List<Senal> deErApi() {
        JsonNode r = json.readTree(cliente.texto(urlErApi));
        BigDecimal pen = positivo(r.path("rates").path("PEN").decimalValue(), "PEN");
        OffsetDateTime fecha = OffsetDateTime.ofInstant(Instant.ofEpochSecond(r.path("time_last_update_unix").asLong()),
                Fechas.ZONA);
        return List.of(new Senal("TC_VENTA", pen, "ER_API", fecha, Fechas.ahora()));
    }

    private static boolean numerico(JsonNode nodo) {
        try {
            new BigDecimal(nodo.asString(""));
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** "23.Nov.26" → 2026-11-23. */
    private static LocalDate fechaBcrp(String nombre) {
        String[] p = nombre.split("\\.");
        Integer mes = p.length == 3 ? MESES.get(p[1].toUpperCase()) : null;
        if (mes == null) {
            throw new IllegalArgumentException("Fecha del BCRP no reconocida: " + nombre);
        }
        return LocalDate.of(2000 + Integer.parseInt(p[2]), mes, Integer.parseInt(p[0]));
    }

    private static OffsetDateTime instante(String texto) {
        return texto.isEmpty() ? null : OffsetDateTime.parse(texto).atZoneSameInstant(Fechas.ZONA).toOffsetDateTime();
    }

    private static BigDecimal positivo(BigDecimal valor, String campo) {
        if (valor == null || valor.signum() <= 0) {
            throw new IllegalArgumentException("Valor no válido en " + campo);
        }
        return valor;
    }
}
