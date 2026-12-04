# Arquitectura del sistema — GRIFO-9

**Fecha:** 03/12/26

Cómo se reparte el trabajo entre las aplicaciones y qué decisiones están tomadas. Documento vivo: cuando una decisión
cambie, se actualiza aquí. El detalle de cada flujo está en [`v2/backend.md`](v2/backend.md) (la sección se cita entre
paréntesis), el frontend en [`v2/frontend.md`](v2/frontend.md), la app en [`v2/movil.md`](v2/movil.md) y la operación
de la demo en [`v2/operacion-de-celdas.md`](v2/operacion-de-celdas.md).

> Hasta el 03/12/26 este documento describía la primera versión (panel Django, una sola API para todas las sedes y
> tokens HS256). Esa versión quedó en la historia de git.

## La idea en una frase

Cada sede es una **celda** que vende sola, con su API, su base y sus pantallas; un **centro** reúne lo de todas para
el dueño. Una sede nunca espera al centro para vender (4.19 a 4.23).

```mermaid
flowchart LR
    subgraph Sede["Celda de una sede (E01, E02, E03)"]
        terminal["Terminal de venta<br/>React"] --> entrada["Entrada<br/>nginx"]
        panel["Panel del administrador<br/>React"] --> entrada
        entrada --> api["API de la sede<br/>Spring Boot 4.2 · Java 25"]
        api --> bd[("PostgreSQL 17<br/>de la sede")]
        analitica["Analítica · Django<br/>solo lee"] --> bd
        ia["PetroIA · FastAPI"] --> api
    end
    subgraph Centro["Centro"]
        borde["Entrada del centro<br/>nginx"] --> central["ms-central"]
        borde --> precios["ms-precios"]
        central --> bdc[("grifo_central")]
        precios --> bdp[("grifo_precios")]
        iac["PetroIA del centro"] --> central
    end
    app["App del dueño<br/>Kotlin · Compose"] --> borde
    api -- "cambios cada 5 s, latido<br/>y consulta de precios" --> borde
    central -- "consulta en vivo y bloqueo" --> api
    api --> sunat["SUNAT"]
    precios --> petroperu["Petroperú"]
    ia --> modelo["Modelo de lenguaje:<br/>DeepSeek en la nube,<br/>respaldo local en Ollama"]
```

## Qué hace cada parte

| Parte | Carpeta | Responsabilidad | No le corresponde |
|---|---|---|---|
| **API de la sede** | `api/` | Todas las reglas del negocio de una sede: ventas, cajas, comprobantes y su envío a SUNAT, playa, tanques, personal, crédito. Es la única que escribe en la base de la sede | Pintar pantallas; hablar con otra sede |
| **Panel y terminal** | `front/` | Las pantallas del administrador y del operador (React) | Calcular cifras: todo se lo pide a la API |
| **Analítica** | `analitica/` | Reportes, tendencias y hallazgos, **solo lectura** sobre vistas sin datos sensibles (4.16, 4.27). La misma aplicación corre en cada sede y en el centro | Escribir datos |
| **PetroIA** | `ia/` | El asistente: responde con datos de la API, avisa por iniciativa propia, guía en el panel y lista lo pendiente (4.12, 4.27 a 4.32) | Calcular cifras o cambiar datos |
| **ms-central** | `central/` | Sedes, cuenta del dueño, órdenes a las sedes, copia consolidada y novedades de todas las sedes (4.20 a 4.23) | Escribir en la base de una sede |
| **ms-precios** | `precios/` | Calcula, revisa y publica el precio de cada combustible por sede (4.17) | Que una venta lo espere |
| **App del dueño** | `movil/` | Todas las sedes en el teléfono; cambia precios, bloquea una sede y pregunta a PetroIA | Vender o guardar datos sin conexión |
| **Modelo de datos** | `datos/` | Migraciones versionadas, [modelo ER](../datos/modelo-er-v2.md) y [diccionario de datos](../datos/diccionario-de-datos.md) | Contener código de aplicación |
| **Despliegue** | `despliegue/` | Configuración de cada máquina, entradas nginx y autodespliegue | Guardar secretos en claro |

## Decisiones tomadas

### 1. Una instalación por sede, no una API para todas
Cada sede corre su propia API con su propia base (4.19). Un administrador solo ve su sede porque su base solo tiene
los datos de su sede, y una caída del centro o de otra sede no detiene las ventas. El costo es operar varias
instalaciones; el autodespliegue y la configuración desde el repositorio lo reducen.

### 2. El modelo de datos vive en `datos/`, no en el código
Las migraciones son la fuente única (GRIFO-12). Flyway las aplica al arrancar; ninguna aplicación crea ni modifica
tablas por su cuenta. Un cambio de modelo es una migración nueva.

### 3. Cada servicio escribe solo en su base
La API escribe en la de su sede, ms-central en la del centro y ms-precios en la suya. La analítica y PetroIA solo leen,
y el centro nunca escribe en la base de una sede: le pide a la sede que lo haga, con el token del dueño.

### 4. Tokens firmados con RS256 y permisos por rol
Cada API firma sus tokens con su llave privada y publica la pública (4.16). Los roles son administrador, operador y
dueño; el dueño ingresa una sola vez, en el centro, y con ese token consulta cada sede (4.20). Bloquear una estación y
cambiar un precio son solo del dueño (sección 5 de `backend.md`).

### 5. La sede envía sus cambios al centro; nadie espera a nadie
Una bandeja de salida anota cada cambio en la misma transacción y lo envía al centro cada 5 s, con reintentos (4.21).
Vender no espera al centro, emitir no espera a SUNAT (4.4) y la sede vende con la última copia de precios aunque
ms-precios no responda (4.17).

### 6. Monorepo con una carpeta por área
Un repositorio para todas las aplicaciones, porque el modelo de datos y las pruebas son compartidos. Cada carpeta tiene
su responsable en `.github/CODEOWNERS` y su propio flujo de integración continua.

### 7. Los cálculos no se guardan
El stock por tanque, la merma y el costo de abastecimiento se calculan a partir de los datos base. Guardarlos obligaría
a mantenerlos al día y a que dejen de cuadrar tarde o temprano. La excepción es `cliente.saldo_pendiente`, que sí se
guarda porque hace falta para bloquear la venta a crédito dentro de la misma transacción.

### 8. La IA propone; la persona decide
PetroIA no calcula cifras: elige la consulta, el sistema trae los datos y cada número de su respuesta se verifica
contra ellos (4.12). Avisa y propone, pero no cambia datos. El modelo principal es DeepSeek en la nube y, si no
responde, contesta un modelo local; sin ninguno, responde con plantillas.

## Despliegue

La demo corre en nueve máquinas virtuales: tres para la base del centro (PostgreSQL 17 con Patroni), dos para los
servicios del centro, una entrada del centro y una por sede. Cada sede sale a internet por su propia máquina. Detalle
en [`../despliegue/README.md`](../despliegue/README.md).

## Referencias

- Lógica y flujos: [`v2/backend.md`](v2/backend.md)
- Modelo de datos: [`../datos/modelo-er-v2.md`](../datos/modelo-er-v2.md) y [`../datos/diccionario-de-datos.md`](../datos/diccionario-de-datos.md)
- Cómo trabajamos, ramas y pull requests: [`../README.md`](../README.md)
- Manual de usuario: [`manual-usuario.md`](manual-usuario.md)
