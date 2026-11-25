# Arquitectura del sistema — GRIFO-9

Cómo se reparte el trabajo entre las tres aplicaciones, qué decisiones ya están tomadas y
cuáles siguen abiertas. Documento vivo: cuando una decisión cambie, se actualiza aquí.

> **Desactualizado en v2.** Este documento describe la primera versión (panel Django, tokens HS256).
> Lo vigente está en [`v2/backend.md`](v2/backend.md) (API, analítica en Django de solo lectura,
> tokens RS256) y en [`v2/frontend.md`](v2/frontend.md) (frontend React, en diseño).

## La idea en una frase

Una sola API con toda la lógica del negocio y un solo modelo de datos; el panel web y la app
móvil son clientes de esa API, cada uno para un usuario distinto del grifo.

```mermaid
flowchart TB
    subgraph clientes["Quién usa el sistema"]
        admin["Administrador<br/>oficina"]
        cajero["Cajero<br/>mostrador"]
        playero["Playero<br/>isla"]
    end

    web["web/ — Panel administrativo<br/>Django · Fabian"]
    movil["movil/ — App de playeros<br/>Kotlin + Compose · Mia"]
    api["api/ — API REST<br/>Spring Boot 4 + Java 25 · Manuel<br/>toda la lógica del negocio"]
    db[("datos/ — PostgreSQL 17<br/>28 tablas · Anders<br/>fuente única del modelo")]

    admin --> web
    cajero --> web
    playero --> movil
    web -->|HTTP + token| api
    movil -->|HTTP + token| api
    api -->|JDBC| db
```

## ms-precios (v2)

Desde la v2, los precios de combustible los calcula y publica un servicio aparte, `precios/` (**ms-precios**), con su
propia base `grifo_precios`. Es el único que escribe precios; la API copia por estación lo que él publica y nunca lo
llama al vender ni cotizar: si cae, la API vende con su último precio. Detalle en
[`v2/backend.md`](v2/backend.md), sección 4.17.

```mermaid
flowchart LR
    fuentes["Petroperú (PDF)<br/>SUNAT · BCRP · OilPriceAPI"] --> ms["precios/ — ms-precios<br/>calcula · revisa · publica"]
    ms --> dbp[("grifo_precios")]
    ms -->|"aviso + GET vigentes (clave de servicio)"| api["api/ — API REST"]
    api -->|"cada 30 s: desdeVersion=N"| ms
    api --> db[("PostgreSQL grifo")]
    api -->|"aviso en vivo"| term["terminales y panel"]
```

## Qué hace cada parte

| Parte | Responsabilidad | No le corresponde |
|---|---|---|
| **`api/`** | Todas las reglas del negocio: stock, mermas, validación de lecturas, crédito de clientes, arqueo de caja, comprobantes, alertas de tanque. Autenticación y autorización por rol | Pintar pantallas |
| **`web/`** | Pantallas del administrador y del cajero: mantenimientos, punto de venta, cierre de turno, reportes e indicadores | Calcular nada por su cuenta: todo se lo pide a la API |
| **`movil/`** | Lo que ocurre en la isla: el playero elige surtidor, registra despachos y consulta tanques. Funciona sin señal y sincroniza después | Reglas del negocio; solo valida el formato de lo que se escribe |
| **`datos/`** | El modelo: migraciones versionadas y datos de prueba compartidos | Contener código de aplicación |
| **`qa/`** | Pruebas de integración que recorren el flujo completo entre las tres aplicaciones | Reemplazar las pruebas propias de cada app |

## Decisiones tomadas

### 1. Una sola API, no una por aplicación
El panel y la app consumen los mismos endpoints. Si la regla de crédito cambia, se cambia en un
solo lugar y las dos aplicaciones la respetan. El costo es que la API es la pieza crítica: si se
cae, se cae todo menos el registro de despachos sin conexión.

### 2. El modelo de datos vive en `datos/`, no en el código
Las migraciones de `datos/migraciones/` son la fuente única (GRIFO-12). La API las copia al
compilar y Flyway las aplica al arrancar; Hibernate está en `ddl-auto=none` y Django usará
`managed = False`. **Ninguna aplicación crea ni modifica tablas por su cuenta**: un cambio de
modelo es una migración nueva, revisada por Anders.

### 3. Solo la API habla con la base de datos
El panel Django no se conecta directo a PostgreSQL aunque técnicamente podría. Si lo hiciera,
las reglas del negocio quedarían duplicadas entre Java y Python y se irían separando con el tiempo.

### 4. Autenticación con token, la misma para los tres
La API emite un **token JWT firmado (HS256) que vence a las 8 horas**, un turno completo, al
iniciar sesión (GRIFO-18), y valida el rol en cada endpoint con una matriz de permisos por grupo
de rutas (GRIFO-19; la tabla está en [`../api/README.md`](../api/README.md)). Los roles son
**administrador, cajero y playero**, y están en la tabla `rol`. Sin token la API responde 401; con
un rol sin permiso, 403, ambos en formato RFC 9457. La app guarda su sesión en el dispositivo (GRIFO-21).

### 5. La app móvil funciona sin señal
Es la única parte que guarda datos localmente. Cada despacho lleva un `uuid_dispositivo` que la
app genera; al sincronizar, la base rechaza los repetidos, así que reenviar es seguro (GRIFO-40).

### 6. Monorepo con una carpeta por área
Un repositorio para las tres aplicaciones, porque `datos/` y `qa/` son compartidos y así el
modelo no se desincroniza. Cada carpeta tiene su dueño en `.github/CODEOWNERS` y su propio
workflow de CI, que solo corre cuando cambia esa carpeta.

### 7. Los cálculos no se guardan
El stock por tanque, la merma y el costo de abastecimiento se calculan a partir de los datos base.
Guardarlos obligaría a mantenerlos al día y a que dejen de cuadrar tarde o temprano. La excepción
es `cliente.saldo_pendiente`, que sí se guarda porque hace falta para bloquear la venta a crédito
dentro de la misma transacción.

## Entornos

| Entorno | Base de datos | Cómo se levanta |
|---|---|---|
| Local | PostgreSQL 17 en Docker | `cd datos && docker compose up -d` |
| CI | PostgreSQL 17 como servicio del workflow | Automático en cada push y pull request |
| Despliegue final | Gateway nginx ([`front/despliegue/nginx/`](../front/despliegue/nginx/)); resto por definir | GRIFO-72 |

La API no lleva credenciales en el código: se configuran con `GRIFO_DB_URL`, `GRIFO_DB_USER` y
`GRIFO_DB_PASSWORD`, y por defecto apuntan al contenedor local.

## Cómo fluye una operación real

Un playero despacha 10 galones y el cliente paga en caja:

```mermaid
sequenceDiagram
    participant P as Playero (app)
    participant A as API
    participant B as PostgreSQL
    participant C as Cajero (panel)

    P->>A: POST despacho (uuid, manguera, galones)
    Note over P,A: sin señal, la app lo guarda y reintenta
    A->>B: insertar despacho
    C->>A: registrar venta del despacho
    A->>B: venta + detalle + pago, en una transacción
    A->>B: si es a crédito, descontar del disponible del cliente
    A-->>C: comprobante emitido
```

La transacción es responsabilidad de la API: o se registran la venta, su detalle, su pago y el
descuento del crédito, o no se registra nada.

## Lo que falta decidir

| Tema | Estado | Quién decide |
|---|---|---|
| Dónde se despliega el sistema | Abierto — GRIFO-72 | Equipo |
| Vales de consumo del epic de clientes | Sin modelar, ninguna historia los pide | Equipo |
| Serie y numeración de comprobantes | El modelo los soporta; falta la regla del negocio | Equipo |

## Decisiones ya tomadas

| Tema | Decisión | Dónde |
|---|---|---|
| Formato del token y su vencimiento | JWT HS256, vence a las 8 horas (un turno) | GRIFO-18, decisión 4 |
| Lecturas de contómetro por manguera o por surtidor | **Por manguera**: cada manguera tiene su propio contómetro. Se registran por manguera, fecha y turno | GRIFO-32 |

## Referencias

- Modelo de datos y diagrama ER: [`../datos/modelo-er.md`](../datos/modelo-er.md)
- Cómo trabajamos, ramas y pull requests: [`../README.md`](../README.md)
- Levantar la API: [`../api/README.md`](../api/README.md)
