package pe.edu.tecsup.grifo.estacion;

import java.util.Optional;
import java.util.OptionalInt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Modo celda (docs/v2/backend.md 4.19): con GRIFO_SEDE_CODIGO definido, esta API es la instalación de UNA sede.
 * Sin él se comporta como siempre (varias estaciones). Los demás datos solo se usan al adoptar una base nueva.
 */
@Component
public class ModoCelda {

    private final String codigo;
    private final String nombre;
    private final String direccion;
    private final String anexo;
    private final Integer serie;

    @Autowired
    ModoCelda(@Value("${grifo.sede.codigo:}") String codigo, @Value("${grifo.sede.nombre:}") String nombre,
            @Value("${grifo.sede.direccion:}") String direccion, @Value("${grifo.sede.anexo:}") String anexo,
            @Value("${grifo.sede.serie:}") String serie) {
        this(codigo, nombre, direccion, anexo, serie == null || serie.isBlank() ? null : numero(serie));
    }

    public ModoCelda(String codigo, String nombre, String direccion, String anexo, Integer serie) {
        this.codigo = codigo == null ? "" : codigo.trim().toUpperCase();
        this.nombre = limpio(nombre);
        this.direccion = limpio(direccion);
        this.anexo = limpio(anexo);
        this.serie = serie;
        if (!this.codigo.isEmpty() && !this.codigo.matches("[A-Z0-9-]{1,10}")) {
            throw new IllegalStateException("GRIFO_SEDE_CODIGO solo admite letras, números y guion, hasta 10 caracteres");
        }
        if (this.anexo != null && !this.anexo.matches("\\d{4}")) {
            throw new IllegalStateException("GRIFO_SEDE_ANEXO es el código de establecimiento SUNAT: 4 dígitos");
        }
        if (serie != null && (serie < 1 || serie > 99)) {
            throw new IllegalStateException("GRIFO_SEDE_SERIE va de 1 a 99");
        }
        if (!this.codigo.isEmpty() && serie == null) {
            // sin ella una base nueva emitiría con F001, B001…, que ya son de otra sede, y eso no se puede deshacer
            throw new IllegalStateException("En modo celda (GRIFO_SEDE_CODIGO=" + this.codigo + ") GRIFO_SEDE_SERIE es"
                    + " obligatoria: es el número de las series de comprobantes de esta sede (1 a 99)");
        }
    }

    private static Integer numero(String serie) {
        try {
            return Integer.valueOf(serie.trim());
        } catch (NumberFormatException e) {
            throw new IllegalStateException("GRIFO_SEDE_SERIE va de 1 a 99");
        }
    }

    private static String limpio(String valor) {
        return valor == null || valor.isBlank() ? null : valor.trim();
    }

    public boolean activo() {
        return !codigo.isEmpty();
    }

    /** El código de la sede, en mayúsculas; vacío si la API no corre como celda. */
    public String codigo() {
        return codigo;
    }

    public Optional<String> nombre() {
        return Optional.ofNullable(nombre);
    }

    public Optional<String> direccion() {
        return Optional.ofNullable(direccion);
    }

    public Optional<String> anexo() {
        return Optional.ofNullable(anexo);
    }

    /**
     * El número n de sus series (F00n, B00n, FC0n, BC0n): lo asigna la empresa para que dos sedes no coincidan.
     * En modo celda siempre está.
     */
    public OptionalInt serie() {
        return serie == null ? OptionalInt.empty() : OptionalInt.of(serie);
    }
}
