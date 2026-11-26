package pe.edu.tecsup.grifo.precios;

import static org.springframework.http.MediaType.APPLICATION_PDF;
import static org.springframework.http.MediaType.TEXT_HTML;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.nio.charset.StandardCharsets;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import pe.edu.tecsup.grifo.precios.fuentes.ClienteFuentes;
import pe.edu.tecsup.grifo.precios.fuentes.RecolectorPetroperu;
import pe.edu.tecsup.grifo.precios.lista.LectorListaPetroperu;
import pe.edu.tecsup.grifo.precios.precio.ListaPetroperuRepository;
import pe.edu.tecsup.grifo.precios.precio.ValorListaRepository;

/** Carga en la base la lista COMB-84-2026 guardada, sin internet. */
public final class ListaDePrueba {

    public static final String PAGINA = "https://www.petroperu.com.pe/productos/lista-de-precios-en-nuestras-plantas/";
    public static final String PDF_1750 = "https://www.petroperu.com.pe/Storage/tbl_listas_de_precio/"
            + "fld_1177_Archivo_file/1750-d1Tu5Jm6Cq0Xg0B.pdf";

    private ListaDePrueba() {
    }

    /** Devuelve el id de la lista leída. */
    public static Long cargarComb84(LectorListaPetroperu lector, ListaPetroperuRepository listas,
            ValorListaRepository valores, PlatformTransactionManager tx) {
        RestClient.Builder constructor = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(constructor).build();
        servidor.expect(requestTo(PAGINA)).andRespond(withSuccess(
                new String(Recursos.leerRecurso("/fuentes/pagina-listas.html"), StandardCharsets.UTF_8), TEXT_HTML));
        servidor.expect(requestTo(PDF_1750))
                .andRespond(withSuccess(Recursos.leerRecurso("/fuentes/comb-84-2026.pdf"), APPLICATION_PDF));
        var recolector = new RecolectorPetroperu(new ClienteFuentes(constructor), lector, listas, valores, PAGINA);
        return new TransactionTemplate(tx).execute(s -> recolector.revisar()).listaId();
    }
}
