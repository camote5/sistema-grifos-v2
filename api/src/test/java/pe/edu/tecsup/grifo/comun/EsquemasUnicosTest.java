package pe.edu.tecsup.grifo.comun;

import static org.assertj.core.api.Assertions.assertThat;

import io.swagger.v3.oas.annotations.media.Schema;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RestController;

/**
 * springdoc nombra los esquemas por nombre simple y, si dos clases comparten uno, se queda con una sola: el
 * documento OpenAPI (y los tipos del front) quedan con el esquema equivocado. Cada DTO expuesto por un controlador
 * debe tener un nombre de esquema único (renombrar o {@code @Schema(name = ...)}).
 */
class EsquemasUnicosTest {

    private static final String BASE = "pe.edu.tecsup.grifo";

    @Test
    void ningunNombreDeEsquemaSeRepiteEntreLosDtoExpuestos() throws Exception {
        Set<Class<?>> expuestos = new LinkedHashSet<>();
        var escaner = new ClassPathScanningCandidateComponentProvider(false);
        escaner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        for (BeanDefinition definicion : escaner.findCandidateComponents(BASE)) {
            Class<?> controlador = Class.forName(definicion.getBeanClassName());
            for (Method metodo : controlador.getDeclaredMethods()) {
                recoger(metodo.getGenericReturnType(), expuestos, new HashSet<>());
                for (Type parametro : metodo.getGenericParameterTypes()) {
                    recoger(parametro, expuestos, new HashSet<>());
                }
            }
        }
        assertThat(expuestos).as("DTOs expuestos hallados").hasSizeGreaterThan(20);

        Map<String, List<String>> porNombre = new LinkedHashMap<>();
        for (Class<?> dto : expuestos) {
            porNombre.computeIfAbsent(nombreDeEsquema(dto), k -> new ArrayList<>()).add(dto.getName());
        }
        Map<String, List<String>> repetidos = new LinkedHashMap<>();
        porNombre.forEach((nombre, clases) -> {
            if (clases.size() > 1) {
                repetidos.put(nombre, clases);
            }
        });
        assertThat(repetidos).as("nombres de esquema repetidos").isEmpty();
    }

    private static String nombreDeEsquema(Class<?> dto) {
        Schema schema = dto.getAnnotation(Schema.class);
        return schema != null && !schema.name().isEmpty() ? schema.name() : dto.getSimpleName();
    }

    private static void recoger(Type tipo, Set<Class<?>> salida, Set<Type> vistos) {
        if (!vistos.add(tipo)) {
            return;
        }
        if (tipo instanceof ParameterizedType generico) {
            recoger(generico.getRawType(), salida, vistos);
            for (Type argumento : generico.getActualTypeArguments()) {
                recoger(argumento, salida, vistos);
            }
        } else if (tipo instanceof Class<?> clase) {
            if (clase.isArray()) {
                recoger(clase.getComponentType(), salida, vistos);
            } else if (clase.getName().startsWith(BASE) && !clase.isEnum() && salida.add(clase) && clase.isRecord()) {
                for (RecordComponent componente : clase.getRecordComponents()) {
                    recoger(componente.getGenericType(), salida, vistos);
                }
            }
        }
    }
}
