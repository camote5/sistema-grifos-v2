"""
Pronóstico del consumo diario de un tanque (docs/v2/backend.md 4.16).

Es estadística sobre sumas, no una regla del negocio. Con poca historia no se inventa un número. Con suficiente, un
bosque de árboles de decisión se mide contra un promedio simple sobre 28 días que no vio, y se usa el que menos se
equivoca: un modelo que no le gana al promedio no merece usarse, y la respuesta dice cuál fue y cuánto erró.

Los cálculos internos son en coma flotante (son estimaciones, no dinero); lo que sale es Decimal a 3 decimales.
"""
from dataclasses import dataclass
from datetime import date, timedelta
from decimal import Decimal

from sklearn.ensemble import RandomForestRegressor

MINIMO_PARA_PRONOSTICAR = 14   # días de historia; con menos no hay pronóstico
DIAS_DE_EVALUACION = 28        # los últimos días, que el modelo no ve al medirse
SEMANAS = 4
# El árbol aprende desde el día 28 (antes no hay 4 semanas previas) y se mide con los últimos 28: necesita al menos 28
# días para aprender. Con menos, promedio por día de la semana y sin error medido.
MINIMO_PARA_EL_ARBOL = 7 * SEMANAS + DIAS_DE_EVALUACION + 28   # 84
QUINCENA = {14, 15, 16, 29, 30, 31, 1}
MILESIMA = Decimal("0.001")


@dataclass(frozen=True)
class Error:
    dias: int                    # cuántos días se usaron para medir
    arbol: Decimal               # error absoluto medio del árbol, en la unidad del tanque
    promedio: Decimal            # el mismo error del promedio simple
    porcentual: Decimal | None   # el del método elegido, sobre el consumo medio real; None si no hubo consumo


@dataclass(frozen=True)
class Pronostico:
    metodo: str | None           # "arbol", "promedio" o None (sin historia suficiente)
    valores: list[tuple[date, Decimal]]
    error: Error | None


def _decimal(valor: float) -> Decimal:
    return Decimal(repr(round(max(valor, 0.0), 3))).quantize(MILESIMA)


def _del_mismo_dia(valores: list[float], i: int) -> float:
    """El promedio del mismo día de la semana en las 4 semanas anteriores a la posición i (las que haya)."""
    previos = [valores[i - 7 * k] for k in range(1, SEMANAS + 1) if i - 7 * k >= 0]
    return sum(previos) / len(previos) if previos else 0.0


def _de_la_semana(valores: list[float], i: int) -> float:
    previos = valores[max(0, i - 7):i]
    return sum(previos) / len(previos) if previos else 0.0


def _rasgos(fecha: date, valores: list[float], i: int) -> list[float]:
    return [fecha.weekday(), fecha.day, 1.0 if fecha.day in QUINCENA else 0.0, 1.0 if fecha.weekday() >= 5 else 0.0,
            _del_mismo_dia(valores, i), _de_la_semana(valores, i)]


def _por_promedio(fechas: list[date], valores: list[float], dias: int) -> list[float]:
    """Paso a paso: cada día pronosticado entra a la historia del siguiente."""
    trabajo = list(valores)
    for _ in range(dias):
        trabajo.append(max(_del_mismo_dia(trabajo, len(trabajo)), 0.0))
    return trabajo[len(valores):]


def _por_arbol(fechas: list[date], valores: list[float], dias: int) -> list[float]:
    inicio = 7 * SEMANAS
    bosque = RandomForestRegressor(n_estimators=200, min_samples_leaf=2, random_state=0, n_jobs=1)
    bosque.fit([_rasgos(fechas[i], valores, i) for i in range(inicio, len(valores))], valores[inicio:])
    trabajo, ultimo = list(valores), fechas[-1]
    for paso in range(1, dias + 1):
        rasgos = _rasgos(ultimo + timedelta(days=paso), trabajo, len(trabajo))
        trabajo.append(max(float(bosque.predict([rasgos])[0]), 0.0))
    return trabajo[len(valores):]


def _error_medio(pronosticado: list[float], real: list[float]) -> float:
    return sum(abs(p - r) for p, r in zip(pronosticado, real)) / len(real)


# El pronóstico solo cambia cuando cambia la historia (una vez al día): no se vuelve a entrenar en cada pregunta.
_CACHE: dict[tuple, Pronostico] = {}
MAXIMO_EN_CACHE = 512


def olvidar() -> None:
    _CACHE.clear()


def pronosticar_con_cache(tanque_id: int, serie: list[tuple[date, Decimal]], dias: int) -> Pronostico:
    """Como pronosticar, recordando el resultado por tanque, horizonte e historia exacta."""
    clave = (tanque_id, dias, tuple(serie))
    if clave not in _CACHE:
        if len(_CACHE) >= MAXIMO_EN_CACHE:
            _CACHE.clear()
        _CACHE[clave] = pronosticar(serie, dias)
    return _CACHE[clave]


def pronosticar(serie: list[tuple[date, Decimal]], dias: int) -> Pronostico:
    """El consumo de los próximos «dias» días a partir de una serie diaria completa (con sus ceros)."""
    if len(serie) < MINIMO_PARA_PRONOSTICAR:
        return Pronostico(None, [], None)
    fechas = [f for f, _ in serie]
    valores = [float(c) for _, c in serie]
    siguientes = [fechas[-1] + timedelta(days=i) for i in range(1, dias + 1)]
    if len(serie) < MINIMO_PARA_EL_ARBOL:
        return Pronostico("promedio", list(zip(siguientes, map(_decimal, _por_promedio(fechas, valores, dias)))), None)

    corte = len(valores) - DIAS_DE_EVALUACION
    real = valores[corte:]
    del_arbol = _error_medio(_por_arbol(fechas[:corte], valores[:corte], DIAS_DE_EVALUACION), real)
    del_promedio = _error_medio(_por_promedio(fechas[:corte], valores[:corte], DIAS_DE_EVALUACION), real)
    metodo = "arbol" if del_arbol <= del_promedio else "promedio"
    consumo_medio = sum(real) / len(real)
    porcentual = (_decimal(min(del_arbol, del_promedio) * 100 / consumo_medio).quantize(Decimal("0.01"))
                  if consumo_medio > 0 else None)
    estimados = (_por_arbol if metodo == "arbol" else _por_promedio)(fechas, valores, dias)
    return Pronostico(metodo, list(zip(siguientes, map(_decimal, estimados))),
                      Error(DIAS_DE_EVALUACION, _decimal(del_arbol), _decimal(del_promedio), porcentual))
