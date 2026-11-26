package pe.edu.tecsup.grifo.producto;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.producto.dto.CombustibleResponse;

/** El catálogo oficial de combustibles y cuáles ya están habilitados. Solo ADMIN y DUENO (SeguridadConfig). */
@RestController
@RequestMapping("/api/v1/combustibles")
public class CatalogoController {

    private final CatalogoDeCombustibles catalogo;

    public CatalogoController(CatalogoDeCombustibles catalogo) {
        this.catalogo = catalogo;
    }

    @GetMapping("/catalogo")
    public List<CombustibleResponse> catalogo() {
        return catalogo.listar();
    }
}
