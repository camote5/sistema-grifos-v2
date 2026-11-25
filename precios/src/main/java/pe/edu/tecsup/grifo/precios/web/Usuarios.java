package pe.edu.tecsup.grifo.precios.web;

import org.springframework.security.oauth2.jwt.Jwt;

final class Usuarios {

    private Usuarios() {
    }

    /** El id del usuario en la API (claim {@code uid}), o null si el token no lo trae. */
    static Integer id(Jwt jwt) {
        Object uid = jwt == null ? null : jwt.getClaim("uid");
        return uid instanceof Number n ? n.intValue() : null;
    }
}
