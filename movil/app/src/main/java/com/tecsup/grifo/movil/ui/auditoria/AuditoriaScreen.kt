package com.tecsup.grifo.movil.ui.auditoria

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.datos.remoto.dto.VentaRecienteDto
import com.tecsup.grifo.movil.ui.componentes.Formato
import com.tecsup.grifo.movil.ui.componentes.Pastilla
import com.tecsup.grifo.movil.ui.componentes.Punto
import com.tecsup.grifo.movil.ui.componentes.Tarjeta
import com.tecsup.grifo.movil.ui.resumen.ConResumen
import com.tecsup.grifo.movil.ui.resumen.ResumenViewModel
import com.tecsup.grifo.movil.ui.theme.Ambar
import com.tecsup.grifo.movil.ui.theme.ColoresCombustible
import com.tecsup.grifo.movil.ui.theme.Rojo
import com.tecsup.grifo.movil.ui.theme.RojoSuave
import com.tecsup.grifo.movil.ui.theme.Suave

/** Pestaña Auditoría: las últimas ventas de todas las estaciones, la más reciente primero. */
@Composable
fun AuditoriaScreen(viewModel: ResumenViewModel) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    ConResumen(estado, viewModel::refrescar) { resumen ->
        val ventas = resumen.detalle.flatMap { e -> e.ultimasVentas.map { e.codigo to it } }
            .sortedByDescending { it.second.fechaHora }
        val productos = ventas.mapNotNull { it.second.productos }.distinct().sorted()
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text("Auditoría", fontWeight = FontWeight.Bold, fontSize = 26.sp)
                Text("Últimas ventas de cada estación, en vivo.", color = Suave, fontSize = 13.sp)
            }
            item {
                Tarjeta(Modifier.fillMaxWidth(), fondo = androidx.compose.ui.graphics.Color.White) {
                    if (ventas.isEmpty()) Text("Aún no hay ventas.", color = Suave)
                    ventas.forEachIndexed { i, (estacion, venta) ->
                        if (i > 0) HorizontalDivider()
                        FilaVenta(estacion, venta, productos.indexOf(venta.productos))
                    }
                }
            }
        }
    }
}

@Composable
fun FilaVenta(estacion: String?, venta: VentaRecienteDto, indiceColor: Int) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Punto(ColoresCombustible[indiceColor.coerceAtLeast(0) % ColoresCombustible.size])
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(venta.productos ?: "Venta", fontWeight = FontWeight.SemiBold)
            Text(Formato.fechaHora(venta.fechaHora), color = Suave, fontSize = 12.sp)
            Text(listOfNotNull(estacion, venta.isla?.let { "Isla $it" }, venta.operador)
                .joinToString(" · "), color = Suave, fontSize = 12.sp)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(Formato.soles(venta.total), fontWeight = FontWeight.Bold)
            when {
                venta.estado == "ANULADA" -> Pastilla("Anulada", RojoSuave, Rojo, conPunto = false)
                venta.estadoComprobante == "ACEPTADO" || venta.estadoComprobante == "OBSERVADO" ->
                    Text(Formato.medioDePago(venta.medioPago), color = Suave, fontSize = 12.sp)
                else -> Text("En envío a SUNAT", color = Ambar, fontSize = 12.sp)
            }
        }
    }
}
