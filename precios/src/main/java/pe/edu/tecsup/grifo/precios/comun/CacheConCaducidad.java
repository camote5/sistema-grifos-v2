package pe.edu.tecsup.grifo.precios.comun;

import java.time.Duration;
import java.util.concurrent.Callable;
import org.springframework.cache.concurrent.ConcurrentMapCache;

/**
 * Caché de las llaves del JWKS con caducidad. Pasado el plazo, la siguiente consulta vuelve a descargarlas; si esa
 * descarga falla (la API cayó), se siguen usando las llaves ya conocidas en vez de rechazar todos los tokens, y se
 * reintenta en la consulta siguiente.
 */
final class CacheConCaducidad extends ConcurrentMapCache {

    private final long caducidadNanos;
    private volatile long cargadoEn;

    CacheConCaducidad(String nombre, Duration caducidad) {
        super(nombre);
        this.caducidadNanos = caducidad.toNanos();
    }

    private boolean caducada() {
        return System.nanoTime() - cargadoEn > caducidadNanos;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T get(Object key, Callable<T> valueLoader) {
        ValueWrapper actual = super.get(key);
        if (actual != null && !caducada()) {
            return (T) actual.get();
        }
        try {
            T nuevo = valueLoader.call();
            put(key, nuevo);
            return nuevo;
        } catch (Exception e) {
            if (actual != null) {
                return (T) actual.get();   // la API no responde: valen las llaves que ya se conocían
            }
            throw new ValueRetrievalException(key, valueLoader, e);
        }
    }

    @Override
    public void put(Object key, Object value) {
        super.put(key, value);
        cargadoEn = System.nanoTime();
    }
}
