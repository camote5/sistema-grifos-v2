"""
Periodo de un reporte en hora de Perú: [desde, hasta). Porta reporte/Periodo.java de Spring: la clave
es 2026-10-20 (día), 2026-W43 (semana ISO, de lunes a domingo) o 2026-10 (mes).
"""
import re
from dataclasses import dataclass
from datetime import date, datetime, time, timedelta
from zoneinfo import ZoneInfo

from nucleo.errores import ReglaDeNegocio

LIMA = ZoneInfo("America/Lima")
DIARIO, SEMANAL, MENSUAL = "DIARIO", "SEMANAL", "MENSUAL"


def hoy() -> date:
    return datetime.now(LIMA).date()


@dataclass(frozen=True)
class Periodo:
    tipo: str
    clave: str
    primer_dia: date
    ultimo_dia: date

    @staticmethod
    def diario(fecha: str | None) -> "Periodo":
        if fecha is None or not fecha.strip():
            dia = hoy()
        else:
            try:
                dia = date.fromisoformat(fecha.strip()) if re.fullmatch(r"\d{4}-\d{2}-\d{2}", fecha.strip()) else None
            except ValueError:
                dia = None
            if dia is None:
                raise ReglaDeNegocio("El día debe tener el formato 2026-10-20")
        return Periodo(DIARIO, dia.isoformat(), dia, dia)

    @staticmethod
    def semanal(semana: str | None) -> "Periodo":
        if semana is None or not semana.strip():
            lunes = hoy() - timedelta(days=hoy().weekday())
        else:
            coincide = re.fullmatch(r"(\d{4})-W(\d{2})", semana.strip().upper())
            try:
                lunes = date.fromisocalendar(int(coincide[1]), int(coincide[2]), 1) if coincide else None
            except ValueError:
                lunes = None
            if lunes is None:
                raise ReglaDeNegocio("La semana debe tener el formato 2026-W43")
        return Periodo._semana(lunes)

    @staticmethod
    def _semana(lunes: date) -> "Periodo":
        anio, numero, _ = lunes.isocalendar()
        return Periodo(SEMANAL, f"{anio}-W{numero:02d}", lunes, lunes + timedelta(days=6))

    @staticmethod
    def mensual(mes: str | None) -> "Periodo":
        if mes is None or not mes.strip():
            primero = hoy().replace(day=1)
        else:
            coincide = re.fullmatch(r"(\d{4})-(\d{2})", mes.strip())
            if not coincide or not 1 <= int(coincide[2]) <= 12:
                raise ReglaDeNegocio("El mes debe tener el formato 2026-10")
            primero = date(int(coincide[1]), int(coincide[2]), 1)
        siguiente = (primero + timedelta(days=32)).replace(day=1)
        return Periodo(MENSUAL, primero.strftime("%Y-%m"), primero, siguiente - timedelta(days=1))

    def anterior(self) -> "Periodo":
        """El periodo anterior del mismo tipo: el día, la semana o el mes previo."""
        if self.tipo == DIARIO:
            return Periodo.diario((self.primer_dia - timedelta(days=1)).isoformat())
        if self.tipo == SEMANAL:
            return Periodo._semana(self.primer_dia - timedelta(days=7))
        return Periodo.mensual((self.primer_dia - timedelta(days=1)).strftime("%Y-%m"))

    @property
    def desde(self) -> datetime:
        return datetime.combine(self.primer_dia, time.min, LIMA)

    @property
    def hasta(self) -> datetime:
        return datetime.combine(self.ultimo_dia + timedelta(days=1), time.min, LIMA)
