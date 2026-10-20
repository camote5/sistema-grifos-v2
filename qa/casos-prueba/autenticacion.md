# Casos de prueba — Autenticación (GRIFO-22)

Historia: **GRIFO-22 · Pruebas unitarias de autenticación**. Prueba lo construido en GRIFO-18
(inicio de sesión y JWT), GRIFO-19 (permisos por rol) y GRIFO-20 (sesión del panel).

Criterios de aceptación de Jira:

1. **Credenciales válidas:** el usuario entra y recibe un token con su identidad y su rol.
2. **Credenciales inválidas:** se rechaza sin revelar si falló el usuario o la contraseña.
3. **Acceso sin permisos:** sin token, con un token alterado o vencido, o con un rol sin permiso,
   no se accede.

## Técnicas usadas

| Técnica | Dónde |
|---|---|
| **Tabla de decisión** | Inicio de sesión: usuario existe × contraseña correcta × usuario activo (`AuthServiceTest`) · método × ruta × rol (`PermisosPorRolTest`) |
| **Valores límite** | Largo de la clave de firma: 31, 32 y 64 bytes, y la ñ que ocupa 2 bytes (`SeguridadConfigTest`) · vencimiento del token más allá de los 60 s de tolerancia (`TokenServiceTest`) |
| **Partición de equivalencia** | Usuario existente o inexistente; rol del panel (ADMIN, CAJERO) o fuera de él (PLAYERO) |
| **Dobles de prueba (Mockito)** | `AuthService` sin base de datos: repositorios, codificador de contraseñas y emisor de tokens simulados |

## Casos

| ID | Criterio | Caso | Esperado | Tipo · archivo |
|---|---|---|---|---|
| AUT-01 | 1 | Credenciales válidas | Token, tipo Bearer, 28 800 s y el usuario con su rol | Unitaria · `api/…/auth/AuthServiceTest` |
| AUT-02 | 1 | Usuario con mayúsculas y espacios (`"  Rosa.Cajera "`) | Se busca `rosa.cajera` | Unitaria · `AuthServiceTest` |
| AUT-03 | 1 | El token lleva emisor, usuario, `uid` y rol | `iss=grifo-api`, `sub`, `uid=15`, `rol=PLAYERO` | Unitaria · `api/…/auth/TokenServiceTest` |
| AUT-04 | 1 | Duración del token | Vence exactamente 8 h después de emitido | Unitaria · `TokenServiceTest` |
| AUT-05 | 2 | Contraseña incorrecta | `CredencialesInvalidasException` y **no** se emite token | Unitaria · `AuthServiceTest` |
| AUT-06 | 2 | Usuario inexistente | Igual se compara contra un hash de relleno (no se delata por el tiempo) | Unitaria · `AuthServiceTest` |
| AUT-07 | 2 | Mensaje si falla el usuario o la contraseña | Idéntico en los dos casos | Unitaria · `AuthServiceTest` |
| AUT-08 | 1 y 2 | Tabla de decisión: 6 combinaciones de existe × correcta × activo | Solo sí-sí-sí entra | Unitaria · `AuthServiceTest` |
| AUT-09 | 2 | Login por HTTP con contraseña mala, usuario inexistente o inactivo | 401 RFC 9457, mismo mensaje | Integración · `api/…/auth/AuthControllerTest` |
| AUT-10 | 3 | Token con la carga útil alterada (PLAYERO → ADMIN sin volver a firmar) | Rechazado | Unitaria · `TokenServiceTest` |
| AUT-11 | 3 | Token firmado con otra clave | Rechazado | Unitaria · `TokenServiceTest` |
| AUT-12 | 3 | Token vencido hace 2 minutos | Rechazado | Unitaria · `TokenServiceTest` |
| AUT-13 | 3 | Clave de firma de 31 / 32 / 64 bytes; 16 eñes (32 bytes) | La API no arranca con menos de 32 bytes | Unitaria · `api/…/comun/SeguridadConfigTest` |
| AUT-14 | 3 | Sin token a una ruta de negocio | 401 RFC 9457 | Integración · `api/…/comun/PermisosPorRolTest` |
| AUT-15 | 3 | Matriz de 30+ combinaciones método × ruta × rol | 403 donde el rol no tiene permiso | Integración · `PermisosPorRolTest` |
| AUT-16 | 2 | Registro: usuario o correo repetidos | `UsuarioDuplicadoException`, no se guarda | Unitaria · `AuthServiceTest` |
| AUT-17 | 1 | Registro: la contraseña se guarda cifrada | El hash nunca contiene la contraseña | Unitaria · `AuthServiceTest` |
| AUT-18 | 1 | Panel: login correcto | Sesión con token y rol, vence con el token | Panel · `web/acceso/tests.py` |
| AUT-19 | 2 | Panel: login incorrecto o API caída | Mensaje en pantalla, sin error 500 | Panel · `web/acceso/tests.py` |
| AUT-20 | 3 | Panel: playero intenta entrar | Rechazado: "usa la app móvil" | Panel · `web/acceso/tests.py` |
| AUT-21 | 3 | Panel: página protegida sin sesión, y tras cerrar sesión | Redirige al acceso; `Cache-Control: no-store` | Panel · `web/acceso/tests.py` |

## Cómo correrlas

```bash
cd api && ./mvnw test -Dtest='AuthServiceTest,TokenServiceTest,SeguridadConfigTest'   # unitarias, sin base
cd api && ./mvnw verify                                                             # todas, con la base
cd web && python manage.py test acceso                                              # panel
```

## Errores encontrados

Ninguno en el código de autenticación. Si aparece uno, se reporta en Jira enlazado a la historia
original, con pasos para reproducirlo, resultado esperado y resultado obtenido (`qa/README.md`).
