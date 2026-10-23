package com.tecsup.grifo.movil.ui.tanques

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.datos.remoto.TanqueEnVivoDto
import com.tecsup.grifo.movil.ui.componentes.BarraDeNivel
import com.tecsup.grifo.movil.ui.componentes.Formato
import com.tecsup.grifo.movil.ui.componentes.Punto
import com.tecsup.grifo.movil.ui.componentes.Tarjeta
import com.tecsup.grifo.movil.ui.resumen.ConResumen
import com.tecsup.grifo.movil.ui.resumen.ResumenViewModel
import com.tecsup.grifo.movil.ui.theme.Ambar
import com.tecsup.grifo.movil.ui.theme.Borde
import com.tecsup.grifo.movil.ui.theme.ColoresCombustible
import com.tecsup.grifo.movil.ui.theme.Rojo
import com.tecsup.grifo.movil.ui.theme.RojoSuave
import com.tecsup.grifo.movil.ui.theme.Suave

/** Pestaña Tanques: el nivel de cada tanque de todas las estaciones, los críticos primero. */
@Composable
fun TanquesScreen(viewModel: ResumenViewModel) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    ConResumen(estado, viewModel::refrescar) { resumen ->
        val productos = resumen.detalle.flatMap { e -> e.tanques.map { it.producto } }.distinct().sorted()
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Text("Tanques", fontWeight = FontWeight.Bold, fontSize = 26.sp) }
            resumen.detalle.forEach { estacion ->
                item(key = "e${estacion.estacionId}") {
                    Text("${estacion.nombre} · ${estacion.codigo}", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                }
                val ordenados = estacion.tanques.sortedBy { orden(it.nivel) }
                items(ordenados, key = { "t${it.tanqueId}" }) { TarjetaTanque(it, productos.indexOf(it.producto)) }
            }
        }
    }
}

@Composable
fun TarjetaTanque(tanque: TanqueEnVivoDto, indiceColor: Int) {
    val color = ColoresCombustible[indiceColor.coerceAtLeast(0) % ColoresCombustible.size]
    val critico = tanque.nivel == "CRITICO"
    Tarjeta(Modifier.fillMaxWidth(), fondo = if (critico) RojoSuave else com.tecsup.grifo.movil.ui.theme.Gris,
        borde = if (critico) Rojo else Borde) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Punto(color)
            Spacer(Modifier.width(8.dp))
            Text(tanque.producto, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(Formato.porcentaje(tanque.porcentaje), fontWeight = FontWeight.SemiBold,
                color = when (tanque.nivel) { "CRITICO" -> Rojo; "BAJO" -> Ambar; else -> Suave })
        }
        Text("${Formato.galonesEnteros(tanque.stockGal)} ${Formato.unidad(tanque.unidad)}", fontWeight = FontWeight.Bold, fontSize = 22.sp)
        BarraDeNivel(tanque.porcentaje.toFloat() / 100f, color)
        Text("${tanque.tanque} · capacidad ${Formato.galonesEnteros(tanque.capacidadGal)} ${Formato.unidad(tanque.unidad)}" +
            when (tanque.nivel) { "CRITICO" -> " · stock crítico, reabastecer"; "BAJO" -> " · stock bajo"; else -> "" },
            color = if (critico) Rojo else Suave, fontSize = 12.sp)
    }
}

private fun orden(nivel: String) = when (nivel) { "CRITICO" -> 0; "BAJO" -> 1; else -> 2 }
