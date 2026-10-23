package pe.edu.tecsup.grifo.documento;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.documento.ConsultaDocumento.Respuesta;
import pe.edu.tecsup.grifo.facturacion.DocumentoCliente;

/**
 * Verifica DNI con RENIEC y RUC con SUNAT (docs/v2/backend.md 4.10). Primero busca en
 * documento_verificado: si la verificación sigue vigente no consulta al proveedor. Si el
 * proveedor no responde, usa lo guardado aunque haya vencido; solo un documento que nunca se
 * verificó queda SIN_SERVICIO.
 */
@Service
public class VerificacionDocumentos {

    private final ConsultaDocumento proveedor;
    private final ConfiguracionDocumentos config;
    private final JdbcTemplate jdbc;

    public VerificacionDocumentos(ConsultaDocumento proveedor, ConfiguracionDocumentos config, JdbcTemplate jdbc) {
        this.proveedor = proveedor;
        this.config = config;
        this.jdbc = jdbc;
    }

    public enum Estado {
        VERIFICADO, NO_EXISTE, SIN_SERVICIO, NO_APLICA
    }

    /** estadoSunat y condicionSunat solo en un RUC. verificadoEn: cuándo respondió el proveedor. */
    public record Verificacion(Estado estado, String nombre, String direccion, String estadoSunat,
            String condicionSunat, OffsetDateTime verificadoEn) {

        static final Verificacion NO_APLICA = new Verificacion(Estado.NO_APLICA, null, null, null, null, null);
        static final Verificacion NO_EXISTE = new Verificacion(Estado.NO_EXISTE, null, null, null, null, null);
        static final Verificacion SIN_SERVICIO = new Verificacion(Estado.SIN_SERVICIO, null, null, null, null, null);

        /** SUNAT no acepta comprobantes a un RUC dado de baja o suspendido. */
        public boolean rucActivo() {
            return "ACTIVO".equalsIgnoreCase(estadoSunat);
        }

        /** NO HABIDO no impide emitir, pero el administrador debe saberlo. */
        public boolean rucNoHabido() {
            return condicionSunat != null && !"HABIDO".equalsIgnoreCase(condicionSunat);
        }
    }

    /** Solo DNI y RUC se verifican; el número ya debe tener formato válido. */
    @Transactional
    public Verificacion verificar(DocumentoCliente tipo, String numero) {
        if (tipo != DocumentoCliente.DNI && tipo != DocumentoCliente.RUC) {
            return Verificacion.NO_APLICA;
        }
        OffsetDateTime ahora = Fechas.ahora();
        Optional<Verificacion> guardada = guardada(tipo, numero);
        Duration vigencia = tipo == DocumentoCliente.DNI ? config.vigenciaDni() : config.vigenciaRuc();
        if (guardada.isPresent() && guardada.get().verificadoEn().plus(vigencia).isAfter(ahora)) {
            return guardada.get();
        }
        Respuesta respuesta = tipo == DocumentoCliente.DNI ? proveedor.consultarDni(numero) : proveedor.consultarRuc(numero);
        return switch (respuesta.resultado()) {
            case ENCONTRADO -> guardar(tipo, numero, respuesta, ahora);
            case NO_EXISTE -> {
                jdbc.update("DELETE FROM documento_verificado WHERE tipo_doc = ? AND numero = ?", tipo.codigoSunat(),
                        numero);
                yield Verificacion.NO_EXISTE;
            }
            case ERROR_TEMPORAL -> guardada.orElse(Verificacion.SIN_SERVICIO);
        };
    }

    /**
     * Vuelve a verificar los documentos de las boletas que salieron sin verificar. Se detiene en
     * cuanto el proveedor sigue sin responder. Devuelve cuántos documentos resolvió.
     */
    public int reintentarPendientes(int lote) {
        List<String[]> pendientes = jdbc.query("""
                        SELECT DISTINCT cliente_tipo_doc, cliente_num_doc FROM comprobante
                        WHERE cliente_verificacion = 'PENDIENTE' LIMIT ?""",
                (rs, i) -> new String[] {rs.getString(1), rs.getString(2)}, lote);
        int resueltos = 0;
        for (String[] doc : pendientes) {
            Verificacion v = verificar(DocumentoCliente.deCodigoSunat(doc[0]), doc[1]);
            if (v.estado() == Estado.SIN_SERVICIO) {
                break;
            }
            String resultado = v.estado() == Estado.NO_EXISTE ? "NO_EXISTE" : "VERIFICADO";
            jdbc.update("""
                    UPDATE comprobante SET cliente_verificacion = ?
                    WHERE cliente_verificacion = 'PENDIENTE' AND cliente_tipo_doc = ? AND cliente_num_doc = ?""",
                    resultado, doc[0], doc[1]);
            resueltos++;
        }
        return resueltos;
    }

    /** Solo cuenta lo que verificó el proveedor activo: al cambiar de proveedor se verifica de nuevo. */
    private Optional<Verificacion> guardada(DocumentoCliente tipo, String numero) {
        return jdbc.query("""
                        SELECT nombre, direccion, estado, condicion, verificado_en FROM documento_verificado
                        WHERE tipo_doc = ? AND numero = ? AND fuente = ?""",
                (rs, i) -> new Verificacion(Estado.VERIFICADO, rs.getString("nombre"), rs.getString("direccion"),
                        rs.getString("estado"), rs.getString("condicion"),
                        Fechas.enPeru(rs.getObject("verificado_en", OffsetDateTime.class))),
                tipo.codigoSunat(), numero, proveedor.fuente()).stream().findFirst();
    }

    /** Dos terminales pueden verificar el mismo documento a la vez: queda una sola fila. */
    private Verificacion guardar(DocumentoCliente tipo, String numero, Respuesta r, OffsetDateTime ahora) {
        boolean esRuc = tipo == DocumentoCliente.RUC;
        Verificacion v = new Verificacion(Estado.VERIFICADO, corto(r.nombre(), 150), corto(r.direccion(), 200),
                esRuc ? corto(r.estado(), 30) : null, esRuc ? corto(r.condicion(), 30) : null, ahora);
        jdbc.update("""
                INSERT INTO documento_verificado (tipo_doc, numero, nombre, direccion, estado, condicion, verificado_en, fuente)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (tipo_doc, numero) DO UPDATE SET nombre = EXCLUDED.nombre, direccion = EXCLUDED.direccion,
                    estado = EXCLUDED.estado, condicion = EXCLUDED.condicion, verificado_en = EXCLUDED.verificado_en,
                    fuente = EXCLUDED.fuente""",
                tipo.codigoSunat(), numero, v.nombre(), v.direccion(), v.estadoSunat(), v.condicionSunat(),
                Timestamp.from(ahora.toInstant()), proveedor.fuente());
        return v;
    }

    private static String corto(String texto, int maximo) {
        return texto == null || texto.length() <= maximo ? texto : texto.substring(0, maximo);
    }
}
