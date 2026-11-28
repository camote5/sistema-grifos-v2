package pe.edu.tecsup.grifo.facturacion.sunat;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.estacion.Empresa;
import pe.edu.tecsup.grifo.estacion.EmpresaRepository;
import pe.edu.tecsup.grifo.facturacion.DocumentoElectronico;
import pe.edu.tecsup.grifo.facturacion.ProveedorElectronico;

/**
 * Emisor propio a SUNAT (SEE-Del Contribuyente, grifo.facturacion.proveedor=sunat): GRIFO arma el XML
 * UBL, lo firma con el certificado de la empresa y lo envía al servicio web de SUNAT.
 *
 * Sin certificado válido la API arranca igual (vender no puede depender de él): no firma, y el
 * monitoreo lo muestra como alerta. Nunca se registra la clave del certificado ni la clave SOL.
 */
@Component
@ConditionalOnProperty(name = "grifo.facturacion.proveedor", havingValue = "sunat")
public class ProveedorSunat implements ProveedorElectronico {

    private static final Logger LOG = LoggerFactory.getLogger(ProveedorSunat.class);
    /** SUNAT dice que ya tiene ese comprobante (se confirma en beta). */
    static final String REGISTRADO_PREVIAMENTE = "1033";
    /** La consulta de CDR responde que SUNAT no tiene el comprobante. */
    static final String NO_EXISTE_EN_SUNAT = "0011";

    private final ConfiguracionSunat config;
    private final Supplier<String> rucEmisor;
    private final FirmaXml firma;
    private final String sinCertificado;
    private ClienteSunat cliente;
    private String rucDelCliente;
    /**
     * Cortacircuito «sunat», uno para el envío y la consulta (docs/v2/backend.md 4.25). Cuenta como falla que SUNAT no
     * responda (corte, tiempo agotado, HTTP sin SOAP); un rechazo (FallaSunat) es SUNAT respondiendo y no cuenta.
     */
    private final CircuitBreaker cortacircuito;

    @Autowired
    public ProveedorSunat(ConfiguracionSunat config, EmpresaRepository empresas, CircuitBreakerRegistry cortacircuitos) {
        this(config, () -> empresas.unica().map(Empresa::getRuc).orElse(""), cortacircuitos.circuitBreaker("sunat"));
    }

    ProveedorSunat(ConfiguracionSunat config, Supplier<String> rucEmisor) {
        this(config, rucEmisor, CircuitBreaker.of("sunat",
                CircuitBreakerConfig.custom().ignoreExceptions(FallaSunat.class).build()));
    }

    ProveedorSunat(ConfiguracionSunat config, Supplier<String> rucEmisor, CircuitBreaker cortacircuito) {
        this.cortacircuito = cortacircuito;
        this.config = config;
        this.rucEmisor = rucEmisor;
        FirmaXml cargada = null;
        String motivo = null;
        if (config.certificado() == null || config.certificado().isBlank()) {
            motivo = "no hay certificado configurado (GRIFO_SUNAT_CERTIFICADO)";
        } else {
            try {
                String clave = config.certificadoClave() == null ? "" : config.certificadoClave();
                cargada = FirmaXml.desdeArchivo(Path.of(config.certificado()), clave.toCharArray());
            } catch (Exception error) {
                motivo = "no se pudo cargar el certificado " + config.certificado() + " ("
                        + error.getClass().getSimpleName() + ")";
            }
        }
        if (motivo != null) {
            LOG.warn("SUNAT: {}; los comprobantes no se pueden firmar", motivo);
        }
        this.firma = cargada;
        this.sinCertificado = motivo;
    }

    @Override
    public boolean firmaLocal() {
        return true;
    }

    @Override
    public Firmado firmar(DocumentoElectronico doc) {
        if (firma == null) {
            throw new IllegalStateException("Sin certificado digital: " + sinCertificado);
        }
        FirmaXml.Firma firmado = firma.firmar(XmlUbl.generar(doc));
        return new Firmado(XmlUbl.nombre(doc), firmado.xml(), firmado.hash(), TextoQr.de(doc, firmado.hash()));
    }

    @Override
    public Respuesta enviar(DocumentoElectronico doc) {
        return enviarFirmado(doc, firmar(doc));
    }

    @Override
    public Respuesta enviarFirmado(DocumentoElectronico doc, Firmado firmado) {
        try {
            byte[] cdr = conCortacircuito(() -> cliente(doc.emisor().ruc()).enviar(firmado.nombre(), firmado.xml()));
            return traducir(Cdr.leer(cdr), cdr, firmado.hash(), firmado.qr());
        } catch (FallaSunat falla) {
            return traducir(falla);
        } catch (CallNotPermittedException abierto) {
            return Respuesta.errorTemporal("Sin respuesta de SUNAT: se reintenta cuando vuelva a responder");
        } catch (IOException | RuntimeException error) {
            return Respuesta.errorTemporal("Sin respuesta de SUNAT: " + error.getMessage());
        }
    }

    @Override
    public Respuesta consultar(String tipo, String serie, int numero) {
        // getStatusCdr solo atiende facturas y sus notas (serie F): una boleta o su nota se reenvía (el
        // mismo XML; el beta acepta el reenvío idéntico) en vez de quedar esperando una consulta imposible.
        if (config.urlConsulta() == null || config.urlConsulta().isBlank() || "03".equals(tipo)
                || serie.toUpperCase().startsWith("B")) {
            return Respuesta.noDisponible();
        }
        String ruc = rucEmisor.get();
        try {
            ClienteSunat.EstadoCdr estado = conCortacircuito(() -> cliente(ruc).consultarCdr(ruc, tipo, serie, numero));
            if (estado.cdr() != null) {
                return traducir(Cdr.leer(estado.cdr()), estado.cdr(), null, null);
            }
            if (NO_EXISTE_EN_SUNAT.equals(estado.codigo())) {
                return Respuesta.noExiste();
            }
            return Respuesta.errorTemporal("Consulta a SUNAT sin CDR: " + estado.codigo() + " " + estado.mensaje());
        } catch (FallaSunat falla) {
            return Respuesta.errorTemporal("Consulta a SUNAT: " + falla.codigo() + " " + falla.getMessage());
        } catch (CallNotPermittedException abierto) {
            return Respuesta.errorTemporal("Sin respuesta de la consulta de SUNAT: se reintenta cuando vuelva a responder");
        } catch (IOException | RuntimeException error) {
            return Respuesta.errorTemporal("Sin respuesta de la consulta de SUNAT: " + error.getMessage());
        }
    }

    /** Falso solo con el cortacircuito abierto: medio abierto deja pasar las llamadas de prueba. */
    @Override
    public boolean disponible() {
        CircuitBreaker.State estado = cortacircuito.getState();
        return estado != CircuitBreaker.State.OPEN && estado != CircuitBreaker.State.FORCED_OPEN;
    }

    @FunctionalInterface
    private interface LlamadaASunat<T> {
        T hacer() throws FallaSunat, IOException;
    }

    /** La llamada a SUNAT por el cortacircuito; abierto lanza CallNotPermittedException sin llegar a la red. */
    private <T> T conCortacircuito(LlamadaASunat<T> llamada) throws FallaSunat, IOException {
        try {
            return cortacircuito.executeCheckedSupplier(llamada::hacer);
        } catch (FallaSunat | IOException | RuntimeException error) {
            throw error;
        } catch (Throwable inesperado) {
            throw new IllegalStateException(inesperado);
        }
    }

    @Override
    public Optional<OffsetDateTime> venceCertificado() {
        return firma == null ? Optional.empty()
                : Optional.of(OffsetDateTime.ofInstant(firma.certificado().getNotAfter().toInstant(), Fechas.ZONA));
    }

    @Override
    public java.time.Duration tiempoMaximo() {
        return config.tiempoConexion().plus(config.tiempoRespuesta()).multipliedBy(3);
    }

    @Override
    public boolean faltaCertificado() {
        return firma == null;
    }

    /** CDR: 0 aceptado (con notas, observado); sin código, temporal; cualquier otro código, rechazado. */
    static Respuesta traducir(Cdr cdr, byte[] zip, String hash, String qr) {
        if (cdr.codigo().isBlank()) {
            return Respuesta.errorTemporal("SUNAT devolvió un CDR sin código");
        }
        if ("0".equals(cdr.codigo())) {
            Resultado resultado = cdr.notas().isEmpty() ? Resultado.ACEPTADO : Resultado.OBSERVADO;
            String mensaje = cdr.notas().isEmpty() ? cdr.descripcion() : String.join("; ", cdr.notas());
            return new Respuesta(resultado, cdr.codigo(), mensaje, hash, qr, null, null, null, zip);
        }
        return new Respuesta(Resultado.RECHAZADO, cdr.codigo(), cdr.descripcion(), null, null, null, null, null, zip);
    }

    /** Fault: 0100–0999 de SUNAT, temporal; 1033, en duda; 1000–3999, rechazo; sin código, temporal. */
    static Respuesta traducir(FallaSunat falla) {
        String codigo = falla.codigo();
        if (codigo.isEmpty()) {
            return Respuesta.errorTemporal("SUNAT: " + falla.getMessage());
        }
        int numero = Integer.parseInt(codigo);
        if (REGISTRADO_PREVIAMENTE.equals(codigo)) {
            return Respuesta.enDuda(codigo, falla.getMessage());
        }
        if (numero >= 1000 && numero < 4000) {
            return new Respuesta(Resultado.RECHAZADO, codigo, falla.getMessage(), null, null, null, null, null, null);
        }
        return new Respuesta(Resultado.ERROR_TEMPORAL, codigo, falla.getMessage(), null, null, null, null, null, null);
    }

    private synchronized ClienteSunat cliente(String ruc) {
        if (cliente == null || !ruc.equals(rucDelCliente)) {
            URI consulta = config.urlConsulta() == null || config.urlConsulta().isBlank() ? null
                    : URI.create(config.urlConsulta());
            cliente = new ClienteSunat(URI.create(config.url()), consulta, ruc + config.usuario(), config.clave(),
                    config.tiempoConexion(), config.tiempoRespuesta());
            rucDelCliente = ruc;
        }
        return cliente;
    }
}
