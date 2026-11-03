package pe.edu.tecsup.grifo.facturacion.sunat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Certificado autofirmado para las pruebas, generado con keytool (viene con el JDK) en un directorio
 * temporal. Ningún certificado ni clave queda en el repositorio.
 */
public final class CertificadoDePrueba {

    private CertificadoDePrueba() {
    }

    /** diasDeVigencia 0 o menos: un certificado que ya venció (empezó hace 3 días y duró 1). */
    public static Path generar(Path dir, String clave, int diasDeVigencia) {
        Path archivo = dir.resolve("prueba-" + diasDeVigencia + ".p12");
        String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
        try {
            List<String> comando = new ArrayList<>(List.of(keytool, "-genkeypair", "-alias", "grifo", "-keyalg",
                    "RSA", "-keysize", "2048", "-storetype", "PKCS12", "-dname", "CN=GRIFO PRUEBA", "-validity",
                    String.valueOf(Math.max(diasDeVigencia, 1)), "-keystore", archivo.toString(), "-storepass", clave,
                    "-keypass", clave));
            if (diasDeVigencia <= 0) {
                comando.addAll(List.of("-startdate", "-3d"));
            }
            Process proceso = new ProcessBuilder(comando).redirectErrorStream(true).start();
            String salida = new String(proceso.getInputStream().readAllBytes());
            if (proceso.waitFor() != 0) {
                throw new IllegalStateException("keytool falló: " + salida);
            }
            return archivo;
        } catch (IOException | InterruptedException error) {
            throw new IllegalStateException("No se pudo generar el certificado de prueba", error);
        }
    }
}
