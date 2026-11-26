package com.tecsup.grifo.movil.ui.resumen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto
import com.tecsup.grifo.movil.ui.componentes.AvisoDeError
import com.tecsup.grifo.movil.ui.componentes.Encabezado
import com.tecsup.grifo.movil.ui.componentes.Formato
import com.tecsup.grifo.movil.ui.componentes.Pastilla
import com.tecsup.grifo.movil.ui.componentes.Punto
import com.tecsup.grifo.movil.ui.componentes.TarjetaEstacion
import com.tecsup.grifo.movil.ui.estacion.EstacionViewModel
import com.tecsup.grifo.movil.ui.theme.Azul
import com.tecsup.grifo.movil.ui.theme.Rojo
import com.tecsup.grifo.movil.ui.theme.Suave
import com.tecsup.grifo.movil.ui.theme.Tinta
import com.tecsup.grifo.movil.ui.theme.Verde
import com.tecsup.grifo.movil.ui.theme.VerdeSuave
import java.math.BigDecimal
import java.math.RoundingMode

/** Pestaña Resumen (prototipo "Resumen ejecutivo"): consolidado del día y "Mis estaciones". */
@Composable
fun ResumenScreen(viewModel: ResumenViewModel, alAbrirEstacion: (Int) -> Unit, alVencerSesion: () -> Unit) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    LaunchedEffect(estado.sesionVencida) { if (estado.sesionVencida) alVencerSesion() }
    ConResumen(estado, viewModel::refrescar) { resumen ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item { Encabezado(estado.nombre, estado.rol) }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Resumen ejecutivo", fontWeight = FontWeight.Bold, fontSize = 26.sp, modifier = Modifier.weight(1f))
                    Pastilla(if (estado.error == null) "En vivo" else "Sin conexión",
                        if (estado.error == null) VerdeSuave else Rojo.copy(alpha = .1f), if (estado.error == null) Verde else Rojo)
                }
                Text("${contar(resumen.estaciones, "estación", "estaciones")} · " +
                    "${contar(resumen.islasActivas, "isla activa", "islas activas")} · ${contar(resumen.ventas, "venta", "ventas")} hoy",
                    color = Suave, fontSize = 13.sp)
            }
            item { IngresosConsolidados(resumen) }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Mis estaciones", fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f))
                    if (resumen.alertas > 0) {
                        Icon(Icons.Filled.Warning, null, tint = Rojo, modifier = Modifier.padding(end = 4.dp))
                        Text("${resumen.alertas} alerta${if (resumen.alertas > 1) "s" else ""}", color = Rojo,
                            fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                }
            }
            items(resumen.detalle, key = { it.estacionId }) { TarjetaEstacion(it) { alAbrirEstacion(it.estacionId) } }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Punto(Verde, 6)
                    Text("Sincronizado ${Formato.fechaHora(resumen.actualizadoEn)} · se actualiza cada 10 s · Lima (GMT-5)",
                        color = Suave, fontSize = 12.sp)
                }
            }
        }
    }
}

/** Muestra el contenido cuando hay resumen; si no, la carga o el error. Lo usan varias pestañas. */
@Composable
fun ConResumen(estado: ResumenUiState, alReintentar: () -> Unit, contenido: @Composable (ResumenEjecutivoDto) -> Unit) {
    val resumen = estado.resumen
    when {
        resumen != null -> contenido(resumen)
        estado.cargando -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else -> Column(Modifier.padding(18.dp)) {
            AvisoDeError(EstacionViewModel.mensajeDe(estado.error ?: ErrorCarga.DESCONOCIDO), alReintentar)
        }
    }
}

/** La tarjeta oscura del prototipo: ingresos de todas las estaciones y su reparto por medio de pago. */
@Composable
private fun IngresosConsolidados(resumen: ResumenEjecutivoDto) {
    val forma = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().clip(forma).background(Tinta).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Ingresos consolidados de hoy", color = Color.White.copy(alpha = .75f), fontSize = 14.sp)
        Text(Formato.soles(resumen.total), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 38.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${Formato.volumenes(resumen.volumenes, resumen.galones)} vendidos", color = Color.White, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f))
            val variacion = resumen.variacion
            if (variacion != null) {
                Text("${if (variacion.signum() >= 0) "↑" else "↓"} ${variacion.abs()} % vs. ayer",
                    color = if (variacion.signum() >= 0) Color(0xFF4ADE80) else Color(0xFFF87171), fontWeight = FontWeight.SemiBold)
            } else {
                Text("Sin ventas ayer a esta hora", color = Color.White.copy(alpha = .6f), fontSize = 12.sp)
            }
        }
        val medios = listOf("EFECTIVO" to "Efectivo", "TARJETA" to "Tarjeta", "BILLETERA" to "Billetera")
        val colores = listOf(Azul, Color(0xFF94A3B8), Color.White)
        Row(Modifier.fillMaxWidth().height(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            medios.forEachIndexed { i, (clave, _) ->
                val peso = proporcion(resumen.porMedioDePago[clave], resumen.total)
                if (peso > 0f) Box(Modifier.weight(peso).fillMaxSize().clip(RoundedCornerShape(50)).background(colores[i]))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            medios.forEach { (clave, nombre) ->
                Column(Modifier.weight(1f)) {
                    val monto = resumen.porMedioDePago[clave] ?: BigDecimal.ZERO
                    Text("$nombre · ${porcentaje(monto, resumen.total)}%", color = Color.White.copy(alpha = .7f), fontSize = 12.sp)
                    Text(Formato.soles(monto), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }
    }
}

private fun contar(n: Long, singular: String, plural: String) = "$n ${if (n == 1L) singular else plural}"

private fun proporcion(monto: BigDecimal?, total: BigDecimal): Float =
    if (total.signum() == 0 || monto == null) 0f else monto.toFloat() / total.toFloat()

private fun porcentaje(monto: BigDecimal, total: BigDecimal): Int =
    if (total.signum() == 0) 0 else monto.multiply(BigDecimal(100)).divide(total, 0, RoundingMode.HALF_UP).toInt()
