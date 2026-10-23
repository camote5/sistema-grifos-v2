"""
Clasificación de la merma de cada tanque en tres niveles (docs/v2/backend.md, 4.12). Son reglas
fijas sobre números reales; el modelo de IA no interviene aquí, solo redacta el resultado.

Entre dos lecturas del ATG, lo esperado es: lectura anterior + recepciones - despachos. La pérdida
del intervalo es lo esperado menos la lectura nueva.

1. TOLERABLE (verde): la pérdida del periodo es como máximo el 0.5 % del volumen despachado
   (evaporación, temperatura, calibración normal).
2. OPERATIVA (amarilla): una manguera o un operario pierde 0.2 puntos más que el resto del tanque,
   repetido en varios intervalos; o la merma total pasa el 0.5 % sin un responsable claro.
3. FUGA (roja): el tanque pierde volumen en intervalos sin ventas ni recepciones (de madrugada, por
   ejemplo): fuga en tanque o tuberías, o extracción no autorizada.

Límite: la pérdida de un intervalo se reparte entre quienes despacharon en él según su volumen. Para
distinguir una manguera de otra, el ATG debe leer seguido (cada minuto), así cada intervalo tiene
pocas ventas.
"""
from collections import defaultdict
from dataclasses import dataclass, field
from datetime import datetime
from decimal import Decimal

from . import config

CERO = Decimal("0")
CIEN = Decimal("100")
ORDEN = {"SIN_DATOS": 0, "TOLERABLE": 1, "OPERATIVA": 2, "FUGA": 3}


@dataclass
class Lectura:
    fecha: datetime
    volumen: Decimal


@dataclass
class Movimiento:
    fecha: datetime
    volumen: Decimal
    manguera: str = ""
    operador: str = ""


@dataclass
class Sospechoso:
    tipo: str          # "manguera" u "operador"
    nombre: str
    porcentaje: Decimal
    veces: int


@dataclass
class ResultadoMerma:
    nivel: str
    despachado: Decimal = CERO
    perdida: Decimal = CERO
    porcentaje: Decimal | None = None
    perdida_en_reposo: Decimal = CERO
    intervalos_en_reposo: int = 0
    reposo_desde: datetime | None = None
    reposo_hasta: datetime | None = None
    sospechosos: list[Sospechoso] = field(default_factory=list)
    motivo: str = ""


def _redondear(valor: Decimal, decimales: str = "0.001") -> Decimal:
    return valor.quantize(Decimal(decimales))


def clasificar(lecturas: list[Lectura], recepciones: list[Movimiento], despachos: list[Movimiento]) -> ResultadoMerma:
    """Clasifica un tanque con sus lecturas, recepciones y despachos del periodo."""
    lecturas = sorted(lecturas, key=lambda l: l.fecha)
    if len(lecturas) < 2:
        return ResultadoMerma("SIN_DATOS", motivo="Faltan lecturas del ATG en el periodo para comparar.")

    despachado = perdida = en_reposo = CERO
    intervalos_reposo = 0
    reposo_desde = reposo_hasta = None
    # Por responsable: pérdida atribuida, volumen despachado y en cuántos intervalos perdió más que el tanque.
    atribuido: dict[tuple[str, str], list] = defaultdict(lambda: [CERO, CERO, 0])
    intervalos_con_venta = []

    for anterior, nueva in zip(lecturas, lecturas[1:]):
        entradas = sum((r.volumen for r in recepciones if anterior.fecha < r.fecha <= nueva.fecha), CERO)
        del_intervalo = [d for d in despachos if anterior.fecha < d.fecha <= nueva.fecha]
        salidas = sum((d.volumen for d in del_intervalo), CERO)
        perdida_intervalo = anterior.volumen + entradas - salidas - nueva.volumen
        despachado += salidas
        perdida += perdida_intervalo
        if salidas == CERO and entradas == CERO:
            if perdida_intervalo > CERO:
                en_reposo += perdida_intervalo
                intervalos_reposo += 1
                reposo_desde = reposo_desde or anterior.fecha
                reposo_hasta = nueva.fecha
        elif salidas > CERO:
            intervalos_con_venta.append((del_intervalo, salidas, perdida_intervalo))

    # Lo normal del tanque se mide solo en los intervalos con ventas: una fuga en reposo no la infla.
    perdida_vendiendo = sum((p for _, _, p in intervalos_con_venta), CERO)
    tasa_tanque = perdida_vendiendo / despachado * CIEN if despachado > CERO else None
    for del_intervalo, salidas, perdida_intervalo in intervalos_con_venta:
        tasa_intervalo = perdida_intervalo / salidas * CIEN
        for tipo, clave in (("manguera", "manguera"), ("operador", "operador")):
            por_responsable: dict[str, Decimal] = defaultdict(lambda: CERO)
            for d in del_intervalo:
                por_responsable[getattr(d, clave)] += d.volumen
            for nombre, volumen in por_responsable.items():
                if not nombre:
                    continue
                datos = atribuido[(tipo, nombre)]
                datos[0] += perdida_intervalo * volumen / salidas   # pérdida en proporción a lo que despachó
                datos[1] += volumen
                if tasa_tanque is not None and tasa_intervalo - tasa_tanque > config.DESVIO_OPERATIVO:
                    datos[2] += 1

    porcentaje_total = perdida / despachado * CIEN if despachado > CERO else None
    resultado = ResultadoMerma("TOLERABLE", despachado=_redondear(despachado), perdida=_redondear(perdida),
                               porcentaje=_redondear(porcentaje_total, "0.01") if porcentaje_total is not None else None,
                               perdida_en_reposo=_redondear(en_reposo), intervalos_en_reposo=intervalos_reposo,
                               reposo_desde=reposo_desde, reposo_hasta=reposo_hasta)

    # 2. Anomalía operativa: quien pierde 0.2 puntos más que el resto, de forma repetida.
    for (tipo, nombre), (perdida_r, volumen_r, veces) in atribuido.items():
        if volumen_r == CERO:
            continue
        tasa = perdida_r / volumen_r * CIEN
        resto_perdida, resto_volumen = perdida_vendiendo - perdida_r, despachado - volumen_r
        tasa_resto = resto_perdida / resto_volumen * CIEN if resto_volumen > CERO else CERO
        if tasa - tasa_resto > config.DESVIO_OPERATIVO and veces >= config.REPETICIONES:
            resultado.sospechosos.append(Sospechoso(tipo, nombre, _redondear(tasa, "0.01"), veces))
    resultado.sospechosos.sort(key=lambda s: s.porcentaje, reverse=True)

    # 3. Fuga o hurto: pierde volumen sin ventas ni recepciones.
    if en_reposo >= config.FUGA_MINIMA and intervalos_reposo >= 2:
        resultado.nivel = "FUGA"
        resultado.motivo = "El tanque perdió volumen mientras no había ventas ni recepciones."
    elif resultado.sospechosos:
        resultado.nivel = "OPERATIVA"
        resultado.motivo = "Una manguera u operario pierde más que el resto de forma repetida."
    elif resultado.porcentaje is not None and resultado.porcentaje > config.MERMA_TOLERABLE:
        resultado.nivel = "OPERATIVA"
        resultado.motivo = f"La merma supera el {config.MERMA_TOLERABLE} % tolerable sin un responsable claro."
    else:
        resultado.motivo = f"Dentro del {config.MERMA_TOLERABLE} % tolerable."
    return resultado
