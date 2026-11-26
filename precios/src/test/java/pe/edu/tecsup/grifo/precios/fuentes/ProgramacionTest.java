package pe.edu.tecsup.grifo.precios.fuentes;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import pe.edu.tecsup.grifo.precios.precio.ServicioDePrecios;
import pe.edu.tecsup.grifo.precios.salida.Notificador;

/** Las tareas programadas no se ejercen contra internet; aquí se prueba que cada una hace lo suyo y no deja escapar errores. */
class ProgramacionTest {

    RevisionDeLista revision = mock(RevisionDeLista.class);
    RecolectorSenales senales = mock(RecolectorSenales.class);
    ServicioDePrecios precios = mock(ServicioDePrecios.class);
    Notificador notificador = mock(Notificador.class);
    Programacion programacion = new Programacion(revision, senales, precios, notificador);

    @Test
    void notificar_llama_al_notificador_y_no_deja_escapar_errores() {
        programacion.notificar();
        verify(notificador).enviarPendientes();
        when(notificador.enviarPendientes()).thenThrow(new IllegalStateException("base caida"));
        assertThatCode(programacion::notificar).doesNotThrowAnyException();
    }

    @Test
    void revisar_la_lista_no_deja_escapar_errores() {
        when(revision.revisar()).thenThrow(new IllegalStateException("pdf raro"));
        assertThatCode(programacion::revisarLista).doesNotThrowAnyException();
        verify(revision).revisar();
    }

    @Test
    void publicar_no_deja_escapar_errores() {
        when(precios.publicarPendientes(org.mockito.ArgumentMatchers.any())).thenThrow(new IllegalStateException("x"));
        assertThatCode(programacion::publicar).doesNotThrowAnyException();
    }
}
