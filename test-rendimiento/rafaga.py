#!/usr/bin/env python3
"""
Ráfaga: N ventas del MISMO combustible lanzadas en el mismo instante en una sede, por su entrada. Es la prueba de
«20 o más ventas en el mismo segundo»: busca correlativos repetidos, bloqueos mutuos y descuadres.

  python rafaga.py <sede> <ventas> [producto]      p. ej.  python rafaga.py e01 20 002

Los operadores salen del banco de carga (20 por sede); si se piden más ventas que operadores, se reparten entre
ellos (un operador envía varias a la vez). Imprime un resumen en JSON.
"""
import json
import random
import sys
import threading
import time

import comun


def main() -> int:
    sede = comun.Sede(sys.argv[1])
    cuantas = int(sys.argv[2])
    producto = sys.argv[3] if len(sys.argv) > 3 else "002"
    azar = random.Random(26)
    turnos = []
    while len(turnos) < min(cuantas, len(sede.puestos)):
        puesto = sede.tomar_puesto()
        turno = comun.empezar_turno(sede, puesto)
        if producto in turno["mangueras"]:
            turnos.append(turno)
    partida = threading.Barrier(cuantas)
    resultados = [None] * cuantas

    def vender(i: int) -> None:
        turno = turnos[i % len(turnos)]
        cuerpo = comun.venta(azar, turno["mangueras"], producto, 50)
        partida.wait()
        inicio = time.perf_counter()
        try:
            r = comun.requests.post(f"{sede.api}/api/v1/ventas", json=cuerpo, timeout=60,
                                    headers=dict(comun.DOMINIO, Authorization=f"Bearer {turno['token']}"))
            datos = r.json() if r.headers.get("content-type", "").startswith("application") else {}
            resultados[i] = {"estado": r.status_code, "ms": round((time.perf_counter() - inicio) * 1000),
                             "venta": datos.get("id"), "detalle": datos.get("detail"),
                             "comprobante": (datos.get("comprobante") or {}).get("serie", "") + "-"
                             + str((datos.get("comprobante") or {}).get("numero", ""))}
        except Exception as error:   # noqa: BLE001 - se informa cualquier falla de red
            resultados[i] = {"estado": 0, "ms": round((time.perf_counter() - inicio) * 1000), "detalle": str(error)}

    hilos = [threading.Thread(target=vender, args=(i,)) for i in range(cuantas)]
    for h in hilos:
        h.start()
    for h in hilos:
        h.join()

    bien = [r for r in resultados if r["estado"] in (200, 201)]
    tiempos = sorted(r["ms"] for r in bien) or [0]
    numeros = [r["comprobante"] for r in bien]
    por_estado = {}
    for r in resultados:
        por_estado[str(r["estado"])] = por_estado.get(str(r["estado"]), 0) + 1
    print(json.dumps({
        "sede": sede.codigo, "producto": producto, "lanzadas": cuantas, "operadores": len(turnos),
        "respuestas": por_estado, "ventas": len(bien), "ventas_distintas": len({r["venta"] for r in bien}),
        "comprobantes_distintos": len(set(numeros)), "comprobantes_repetidos": len(numeros) - len(set(numeros)),
        "ms_min": tiempos[0], "ms_p50": tiempos[len(tiempos) // 2], "ms_p95": tiempos[int(len(tiempos) * 0.95) - 1],
        "ms_max": tiempos[-1],
        "errores": sorted({str(r.get("detalle"))[:90] for r in resultados if r["estado"] not in (200, 201)})[:4],
    }, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
