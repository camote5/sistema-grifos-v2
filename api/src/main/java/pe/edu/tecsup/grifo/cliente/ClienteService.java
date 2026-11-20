package pe.edu.tecsup.grifo.cliente;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.cliente.dto.ClienteDtos.ClienteActualizacion;
import pe.edu.tecsup.grifo.cliente.dto.ClienteDtos.ClienteRequest;
import pe.edu.tecsup.grifo.cliente.dto.ClienteDtos.ClienteResponse;
import pe.edu.tecsup.grifo.cliente.dto.ClienteDtos.DocumentoConsultado;
import pe.edu.tecsup.grifo.cliente.dto.ClienteDtos.UnidadVenta;
import pe.edu.tecsup.grifo.comun.Cursor;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.credito.HistorialLinea;
import pe.edu.tecsup.grifo.credito.HistorialLineaRepository;
import pe.edu.tecsup.grifo.credito.UnidadCliente;
import pe.edu.tecsup.grifo.credito.UnidadClienteRepository;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Ruc;
import pe.edu.tecsup.grifo.documento.VerificacionDocumentos;
import pe.edu.tecsup.grifo.documento.VerificacionDocumentos.Estado;
import pe.edu.tecsup.grifo.documento.VerificacionDocumentos.Verificacion;
import pe.edu.tecsup.grifo.facturacion.DocumentoCliente;

/** Clientes con crédito: el administrador los gestiona; el operador los busca al vender. */
@Service
public class ClienteService {

    private final UnidadClienteRepository unidades;

    private final ClienteRepository clientes;
    private final VerificacionDocumentos verificacion;
    private final HistorialLineaRepository historial;

    public ClienteService(ClienteRepository clientes, VerificacionDocumentos verificacion,
            UnidadClienteRepository unidades, HistorialLineaRepository historial) {
        this.unidades = unidades;
        this.historial = historial;
        this.clientes = clientes;
        this.verificacion = verificacion;
    }

    /** Una parte de la lista de clientes y el cursor para pedir la siguiente (nulo si no hay más). */
    public record Parte(List<ClienteResponse> clientes, Cursor siguiente) {
    }

    /**
     * Busca por RUC o razón social (q opcional), por razón social. Con límite devuelve esa cantidad y el cursor
     * de la siguiente parte si quedan más; despuesDe es el cursor de la parte anterior. Filtra y ordena la base.
     */
    @Transactional(readOnly = true)
    public Parte listar(String q, Integer limite, Cursor despuesDe) {
        String filtro = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        // Sin cursor, "después de nada": la razón vacía y el id más bajo dejan pasar todas las filas.
        String razon = "";
        int id = Integer.MIN_VALUE;
        if (despuesDe != null) {
            // Un cursor verdadero trae una razón social y un id reales; uno alterado no debe llegar a la base
            // (Postgres rechaza el NUL en un texto y un id fuera de rango no cabe en el parámetro).
            if (despuesDe.clave().indexOf('\0') >= 0 || despuesDe.clave().length() > 150
                    || despuesDe.id() < 1 || despuesDe.id() > Integer.MAX_VALUE) {
                throw new ReglaDeNegocioException(Cursor.INVALIDO);
            }
            razon = despuesDe.clave();
            id = (int) despuesDe.id();
        }
        // Pide una fila de más: si llega, hay otra parte.
        Limit tope = limite == null ? Limit.unlimited() : Limit.of(limite + 1);
        List<Cliente> filas = clientes.buscar(filtro, razon, id, tope);
        Cursor siguiente = null;
        if (limite != null && filas.size() > limite) {
            filas = filas.subList(0, limite);
            Cliente ultimo = filas.getLast();
            siguiente = new Cursor(ultimo.getRazonSocial(), ultimo.getId());
        }
        return new Parte(filas.stream().map(ClienteResponse::de).toList(), siguiente);
    }

    /**
     * Autocompletar del cliente en la terminal. 11 dígitos es RUC; 8, DNI. El DNI y el RUC se
     * verifican con RENIEC y SUNAT (docs/v2/backend.md 4.10): nombre y dirección son los oficiales.
     * Un RUC de un cliente registrado trae además su crédito disponible.
     */
    @Transactional
    public DocumentoConsultado porDocumento(String numero) {
        String limpio = numero == null ? "" : numero.trim();
        DocumentoCliente tipo = limpio.length() == 11 ? DocumentoCliente.RUC
                : limpio.matches("^\\d{8}$") ? DocumentoCliente.DNI : DocumentoCliente.CE;
        boolean valido;
        try {
            tipo.validar(limpio);
            valido = true;
        } catch (ReglaDeNegocioException e) {
            valido = false;
        }
        if (!valido) {
            return new DocumentoConsultado(tipo.name(), limpio, false, null, null, null, null, null, null, null, null,
                    null, null, null, List.of());
        }
        boolean esRuc = tipo == DocumentoCliente.RUC;
        String entidad = esRuc ? "SUNAT" : "RENIEC";
        Verificacion v = verificacion.verificar(tipo, limpio);
        Cliente credito = esRuc ? clientes.findByRuc(limpio).filter(Cliente::estaActivo).orElse(null) : null;
        boolean inactivo = v.estado() == Estado.VERIFICADO && esRuc && !v.rucActivo();
        String mensaje = switch (v.estado()) {
            case NO_EXISTE -> "No existe en " + entidad;
            case SIN_SERVICIO -> "Sin conexión con " + entidad + (esRuc ? ": la factura espera la verificación"
                    : ": la boleta saldrá sin verificar");
            case VERIFICADO -> inactivo ? "SUNAT: " + v.estadoSunat() + "; no se le puede emitir comprobantes"
                    : v.rucNoHabido() ? "SUNAT: condición " + v.condicionSunat() : null;
            case NO_APLICA -> null;
        };
        String fuente = credito != null ? "CLIENTE" : v.estado() == Estado.VERIFICADO ? entidad : null;
        String nombre = v.nombre() != null ? v.nombre() : credito != null ? credito.getRazonSocial() : null;
        String direccion = v.direccion() != null ? v.direccion() : credito != null ? credito.getDireccion() : null;
        return new DocumentoConsultado(tipo.name(), limpio, v.estado() != Estado.NO_EXISTE && !inactivo, nombre,
                direccion, fuente, credito == null ? null : credito.getId(), credito == null ? null : credito.disponible().max(BigDecimal.ZERO),
                v.estado().name(), v.estadoSunat(), v.condicionSunat(), mensaje,
                credito == null ? null : credito.getEstadoLinea(), credito == null ? null : credito.getEstadoMotivo(),
                credito == null ? List.of() : unidades.deCliente(credito.getId()).stream().filter(UnidadCliente::estaActiva)
                        .map(u -> new UnidadVenta(u.getId(), u.getPlaca(), u.getDescripcion())).toList());
    }

    @Transactional(readOnly = true)
    public ClienteResponse buscar(Integer id) {
        return ClienteResponse.de(obtener(id));
    }

    /** La razón social y la dirección fiscal salen de SUNAT: el RUC debe existir y estar ACTIVO. */
    @Transactional
    public ClienteResponse crear(ClienteRequest datos) {
        if (!Ruc.esValido(datos.ruc())) {
            throw new ReglaDeNegocioException("El RUC " + datos.ruc() + " no es válido");
        }
        if (clientes.existsByRuc(datos.ruc())) {
            throw new DatoDuplicadoException("Ya existe un cliente con el RUC " + datos.ruc());
        }
        Verificacion v = verificacion.verificar(DocumentoCliente.RUC, datos.ruc());
        if (v.estado() == Estado.NO_EXISTE) {
            throw new ReglaDeNegocioException("El RUC " + datos.ruc() + " no existe en SUNAT");
        }
        if (v.estado() == Estado.SIN_SERVICIO) {
            throw new ReglaDeNegocioException("No se pudo verificar el RUC con SUNAT; intenta en unos minutos");
        }
        if (!v.rucActivo()) {
            throw new ReglaDeNegocioException("El RUC " + datos.ruc() + " figura en SUNAT como " + v.estadoSunat()
                    + "; no se le puede dar crédito");
        }
        return ClienteResponse.de(clientes.save(new Cliente(datos.ruc(), v.nombre(),
                v.direccion() != null ? v.direccion() : vacioANulo(datos.direccion()), vacioANulo(datos.telefono()),
                vacioANulo(datos.email()), datos.limiteCredito())));
    }

    @Transactional
    public ClienteResponse actualizar(Integer id, ClienteActualizacion cambios, Integer por) {
        // Con bloqueo: sin él, guardar la ficha pisaría el saldo o el estado que una venta, un pago o el corte
        // acaban de cambiar.
        Cliente cliente = clientes.paraActualizar(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el cliente " + id));
        BigDecimal limiteAnterior = cliente.getLimiteCredito();
        if (limiteAnterior.compareTo(cambios.limiteCredito()) != 0) {
            historial.save(new HistorialLinea(cliente, null, null, limiteAnterior, cambios.limiteCredito().setScale(2),
                    "Cambio desde la ficha del cliente", por, Fechas.ahora()));
        }
        cliente.actualizar(cambios.razonSocial().trim(), vacioANulo(cambios.direccion()),
                vacioANulo(cambios.telefono()), vacioANulo(cambios.email()), cambios.limiteCredito(), cambios.activo());
        return ClienteResponse.de(cliente);
    }

    private Cliente obtener(Integer id) {
        return clientes.findById(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe el cliente " + id));
    }

    private static String vacioANulo(String texto) {
        return texto == null || texto.isBlank() ? null : texto.trim();
    }
}
