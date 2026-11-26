"""
Una estación propia con ventas, armada con SQL como dueño de la base temporal: la analítica no escribe,
así que los datos de prueba entran por otra conexión. Porta el Escenario de las pruebas de Spring
(api/src/test/.../prueba/Escenario.java) con los mismos montos, para comparar los mismos números.
"""
import uuid
import zlib
from decimal import Decimal

import psycopg

from . import base_temporal

PRECIO = Decimal("16.50")
IGV = Decimal("1.18")


class Escenario:

    def __init__(self, prefijo: str):
        self.p = prefijo
        self.P = prefijo.upper()
        self.numeros: dict[str, int] = {}
        self.conexion = psycopg.connect(base_temporal.ACTUAL.dueno_url, autocommit=True)

    def uno(self, sql: str, *parametros):
        return self.conexion.execute(sql, parametros).fetchone()[0]

    def preparar(self) -> "Escenario":
        P = self.P
        self.trabajador = self.uno("INSERT INTO trabajador (dni, nombres, apellidos) VALUES (%s, 'Rosa', 'Quispe') "
                                   "RETURNING id", f"9{zlib.crc32(P.encode()) % 10_000_000:07d}")
        self.admin = self.usuario(f"{self.p}.admin", "ADMIN")
        self.operador = self.usuario(f"{self.p}.operador", "OPERADOR", self.trabajador)
        self.dueno = self.usuario(f"{self.p}.dueno", "DUENO")
        self.estacion_codigo = f"{P}-EST"
        self.estacion = self.uno("INSERT INTO estacion (codigo, nombre, direccion, codigo_sunat) "
                                 "VALUES (%s, 'Estación de prueba', 'Av. Prueba 1', %s) RETURNING id",
                                 self.estacion_codigo, f"{9000 + zlib.crc32(P.encode()) % 1000:04d}")
        self.series = {}
        for tipo, serie in (("01", f"F{P}90"), ("03", f"B{P}90"), ("07", f"B{P}91")):
            self.series[serie] = self.uno("INSERT INTO serie_comprobante (estacion_id, tipo, serie) "
                                          "VALUES (%s, %s, %s) RETURNING id", self.estacion, tipo, serie)
        self.producto, self.tanque, self.manguera = self.combustible(f"{P}-G90", "Gasohol Regular", "GAL", f"{P}-TQ")
        self.terminal = self.uno("INSERT INTO terminal (estacion_id, isla_id, codigo, nombre) VALUES (%s, %s, %s, "
                                 "'Playa 1') RETURNING id", self.estacion, self.isla, f"{P}-T1")
        self.caja = self.uno("INSERT INTO turno_caja (operador_id, turno_id, fecha, monto_inicial, estacion_id) "
                             "VALUES (%s, 1, (now() AT TIME ZONE 'America/Lima')::date, 100, %s) RETURNING id",
                             self.operador, self.estacion)
        return self

    def usuario(self, username: str, rol: str, trabajador: int | None = None) -> int:
        return self.uno("INSERT INTO usuario (username, password_hash, rol_id, trabajador_id) "
                        "VALUES (%s, 'sin-clave', (SELECT id FROM rol WHERE codigo = %s), %s) RETURNING id",
                        username, rol, trabajador)

    def combustible(self, codigo: str, nombre: str, unidad: str, tanque_codigo: str) -> tuple[int, int, int]:
        producto = self.uno("INSERT INTO producto (codigo, nombre, tipo, unidad) VALUES (%s, %s, 'COMBUSTIBLE', %s) "
                            "RETURNING id", codigo, nombre, unidad)
        tanque = self.uno("INSERT INTO tanque (estacion_id, codigo, producto_id, capacidad_gal, nivel_minimo_gal, "
                          "nivel_critico_gal) VALUES (%s, %s, %s, 10000, 1500, 500) RETURNING id",
                          self.estacion, tanque_codigo, producto)
        if not hasattr(self, "isla"):
            self.isla = self.uno("INSERT INTO isla (estacion_id, codigo, nombre) VALUES (%s, %s, 'Isla') RETURNING id",
                                 self.estacion, f"{self.P}-I1")
            self.surtidor = self.uno("INSERT INTO surtidor (isla_id, numero, codigo) VALUES (%s, 1, %s) RETURNING id",
                                     self.isla, f"S1-{self.P}")
        ramal = self.uno("INSERT INTO ramal (estacion_id, tanque_id, numero, codigo) VALUES (%s, %s, "
                         "(SELECT coalesce(max(numero), 0) + 1 FROM ramal WHERE estacion_id = %s), %s) RETURNING id",
                         self.estacion, tanque, self.estacion, f"{codigo}-R")
        manguera = self.uno("INSERT INTO manguera (surtidor_id, tanque_id, ramal_id, numero) VALUES (%s, %s, %s, "
                            "(SELECT coalesce(max(numero), 0) + 1 FROM manguera WHERE surtidor_id = %s)) RETURNING id",
                            self.surtidor, tanque, ramal, self.surtidor)
        return producto, tanque, manguera

    def vender(self, cantidad: str, medio: str, *, factura: bool = False, producto=None, manguera=None,
               tanque=None, precio: Decimal = PRECIO) -> dict:
        cantidad = Decimal(cantidad)
        total = (cantidad * precio).quantize(Decimal("0.01"))
        subtotal = (total / IGV).quantize(Decimal("0.01"))
        igv = total - subtotal
        despacho = self.uno("INSERT INTO despacho (uuid_dispositivo, manguera_id, trabajador_id, fecha_hora, galones, "
                            "precio_unitario, monto, tanque_id) VALUES (%s, %s, %s, now(), %s, %s, %s, %s) RETURNING id",
                            uuid.uuid4(), manguera or self.manguera, self.trabajador, cantidad, precio, total,
                            tanque or self.tanque)
        venta = self.uno("INSERT INTO venta (turno_caja_id, subtotal, igv, total, uuid, terminal_id) "
                         "VALUES (%s, %s, %s, %s, %s, %s) RETURNING id", self.caja, subtotal, igv, total, uuid.uuid4(),
                         self.terminal)
        self.conexion.execute("INSERT INTO venta_detalle (venta_id, producto_id, cantidad, precio_unitario, importe, "
                              "despacho_id) VALUES (%s, %s, %s, %s, %s, %s)",
                              (venta, producto or self.producto, cantidad, precio, total, despacho))
        self.conexion.execute("INSERT INTO pago_venta (venta_id, medio_pago, monto) VALUES (%s, %s, %s)",
                              (venta, medio, total))
        serie = f"F{self.P}90" if factura else f"B{self.P}90"
        comprobante = self.comprobante(venta, "01" if factura else "03", serie, subtotal, igv, total, factura)
        return {"venta": venta, "comprobante": comprobante, "total": total, "subtotal": subtotal, "igv": igv}

    def comprobante(self, venta, tipo, serie, gravada, igv, total, factura=False, referencia=None) -> int:
        self.numeros[serie] = self.numeros.get(serie, 0) + 1
        cliente = ("6", "20131312955", "Transportes del Sur SAC") if factura else ("-", None, None)
        return self.uno("INSERT INTO comprobante (venta_id, serie_id, tipo, serie, numero, fecha_emision, "
                        "cliente_tipo_doc, cliente_num_doc, cliente_nombre, gravada, igv, total, creado_por, estado, "
                        "comprobante_ref_id, motivo_codigo) VALUES (%s, %s, %s, %s, %s, now(), %s, %s, %s, %s, %s, %s, "
                        "%s, 'ACEPTADO', %s, %s) RETURNING id",
                        venta, self.series[serie], tipo, serie, self.numeros[serie], *cliente, gravada, igv, total,
                        self.admin, referencia, "01" if referencia else None)

    def anular(self, vendida: dict) -> None:
        """Anula la venta con su nota de crédito, como POST /comprobantes/{id}/nota-credito."""
        self.conexion.execute("UPDATE venta SET estado = 'ANULADA', anulada_en = now(), anulada_por = %s "
                              "WHERE id = %s", (self.admin, vendida["venta"]))
        self.conexion.execute("UPDATE comprobante SET estado = 'ANULADO' WHERE id = %s", (vendida["comprobante"],))
        self.comprobante(vendida["venta"], "07", f"B{self.P}91", vendida["subtotal"], vendida["igv"],
                         vendida["total"], referencia=vendida["comprobante"])

    def cerrar_caja(self, esperado: str, contado: str) -> None:
        self.conexion.execute("UPDATE turno_caja SET estado = 'CERRADO', cerrado_en = now(), efectivo_esperado = %s, "
                              "efectivo_contado = %s, diferencia = %s WHERE id = %s",
                              (Decimal(esperado), Decimal(contado), Decimal(contado) - Decimal(esperado), self.caja))

    def cerrar(self) -> None:
        self.conexion.close()
