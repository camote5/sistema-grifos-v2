package com.tecsup.grifo.movil.ui.estacion

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.datos.EstacionConPrecios
import com.tecsup.grifo.movil.datos.remoto.ProductoDto
import com.tecsup.grifo.movil.datos.remoto.TanqueEnVivoDto
import com.tecsup.grifo.movil.ui.auditoria.FilaVenta
import com.tecsup.grifo.movil.ui.componentes.AvisoDeError
import com.tecsup.grifo.movil.ui.componentes.BarraDeNivel
import com.tecsup.grifo.movil.ui.componentes.Formato
import com.tecsup.grifo.movil.ui.componentes.Pastilla
import com.tecsup.grifo.movil.ui.componentes.Punto
import com.tecsup.grifo.movil.ui.componentes.Tarjeta
import com.tecsup.grifo.movil.ui.theme.Azul
import com.tecsup.grifo.movil.ui.theme.Borde
import com.tecsup.grifo.movil.ui.theme.ColoresCombustible
import com.tecsup.grifo.movil.ui.theme.Gris
import com.tecsup.grifo.movil.ui.theme.Rojo
import com.tecsup.grifo.movil.ui.theme.RojoSuave
import com.tecsup.grifo.movil.ui.theme.Suave
import com.tecsup.grifo.movil.ui.theme.Tinta
import com.tecsup.grifo.movil.ui.theme.Verde
import com.tecsup.grifo.movil.ui.theme.VerdeSuave

/** Monitor de una estación (prototipo "Monitor de estación y control remoto"). */
@Composable
fun EstacionScreen(viewModel: EstacionViewModel, alVolver: () -> Unit, alVencerSesion: () -> Unit) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    val avisos = remember { SnackbarHostState() }
    LaunchedEffect(estado.sesionVencida) { if (estado.sesionVencida) alVencerSesion() }
    LaunchedEffect(estado.mensaje) {
        estado.mensaje?.let {
            avisos.showSnackbar(it)
            viewModel.mensajeMostrado()
        }
    }
    var precioDe by remember { mutableStateOf<ProductoDto?>(null) }
    var pidiendoMotivo by remember { mutableStateOf(false) }

    // El Scaffold de la app ya deja el margen de la barra de estado: aquí no se repite.
    Scaffold(snackbarHost = { SnackbarHost(avisos) }, containerColor = Color.White,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)) { margen ->
        val datos = estado.datos
        when {
            datos != null -> Monitor(datos, Modifier.padding(margen), estado.trabajando, alVolver,
                alCambiarBloqueo = { bloquear -> if (bloquear) pidiendoMotivo = true else viewModel.cambiarBloqueo(false, "") },
                alEditarPrecio = { precioDe = it })
            estado.cargando -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator() }
            else -> Column(Modifier.padding(margen).padding(18.dp)) {
                AvisoDeError(EstacionViewModel.mensajeDe(estado.error ?: com.tecsup.grifo.movil.datos.ErrorCarga.DESCONOCIDO), alVolver)
            }
        }
    }

    precioDe?.let { producto ->
        DialogoPrecio(producto, alCerrar = { precioDe = null }) { texto ->
            viewModel.cambiarPrecio(producto, texto)
            precioDe = null
        }
    }
    if (pidiendoMotivo) {
        DialogoBloqueo(alCerrar = { pidiendoMotivo = false }) { motivo ->
            viewModel.cambiarBloqueo(true, motivo)
            pidiendoMotivo = false
        }
    }
}

@Composable
private fun Monitor(
    datos: EstacionConPrecios,
    modifier: Modifier,
    trabajando: Boolean,
    alVolver: () -> Unit,
    alCambiarBloqueo: (Boolean) -> Unit,
    alEditarPrecio: (ProductoDto) -> Unit,
) {
    val e = datos.estacion
    val productos = e.tanques.map { it.producto }.distinct().sorted()
    val islasActivas = e.islas.count { it.activa && it.surtidoresOperativos > 0 }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = alVolver) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(e.nombre, fontWeight = FontWeight.Bold, fontSize = 26.sp)
                        Spacer(Modifier.width(6.dp))
                        Text(e.codigo, color = Suave, fontSize = 12.sp, modifier = Modifier.padding(bottom = 4.dp))
                    }
                    if (e.bloqueada) Pastilla("Bloqueada", RojoSuave, Rojo)
                    else Pastilla(if (islasActivas == e.islas.size) "Todas las islas activas" else "$islasActivas de ${e.islas.size} islas activas",
                        VerdeSuave, Verde)
                }
            }
        }
        item {
            Tarjeta(Modifier.fillMaxWidth(), fondo = RojoSuave, borde = Color(0xFFFECACA)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Lock, null, tint = Rojo)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Bloqueo de emergencia", color = Rojo, fontWeight = FontWeight.SemiBold)
                        Text(if (e.bloqueada) e.bloqueoMotivo.orEmpty() else "Detiene las ventas de la estación",
                            color = Rojo.copy(alpha = .8f), fontSize = 12.sp)
                    }
                    Text(if (e.bloqueada) "Sí" else "No", color = Suave, fontSize = 13.sp)
                    Spacer(Modifier.width(6.dp))
                    Switch(checked = e.bloqueada, onCheckedChange = alCambiarBloqueo, enabled = !trabajando,
                        colors = SwitchDefaults.colors(checkedTrackColor = Rojo))
                }
            }
        }
        item {
            val criticos = e.tanques.count { it.nivel == "CRITICO" }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Niveles de combustible", fontWeight = FontWeight.Bold, fontSize = 19.sp, modifier = Modifier.weight(1f))
                if (criticos > 0) Text("$criticos crítico${if (criticos > 1) "s" else ""}", color = Rojo, fontWeight = FontWeight.SemiBold)
            }
        }
        items(e.tanques.chunked(2)) { fila ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                fila.forEach { tanque ->
                    NivelConPrecio(tanque, productos.indexOf(tanque.producto), datos.precios[tanque.producto],
                        Modifier.weight(1f), alEditarPrecio)
                }
                if (fila.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Islas y despachadores", fontWeight = FontWeight.Bold, fontSize = 19.sp, modifier = Modifier.weight(1f))
                Text("$islasActivas de ${e.islas.size} activas", color = Azul, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }
        items(e.islas.chunked(2)) { fila ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                fila.forEach { isla ->
                    Tarjeta(Modifier.weight(1f)) {
                        Text("Isla ${isla.codigo}" + (isla.operadores.firstOrNull()?.let { " · $it" } ?: ""),
                            fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                        Text(Formato.soles(isla.total), fontWeight = FontWeight.Bold, fontSize = 22.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Punto(if (isla.operadores.isNotEmpty()) Verde else Suave, 6)
                            Spacer(Modifier.width(6.dp))
                            Text(if (isla.operadores.isNotEmpty()) "Atendiendo ahora" else "Sin operador",
                                color = Suave, fontSize = 12.sp)
                        }
                    }
                }
                if (fila.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Ventas en vivo", fontWeight = FontWeight.Bold, fontSize = 19.sp, modifier = Modifier.weight(1f))
                Pastilla("En vivo", VerdeSuave, Verde)
            }
        }
        item {
            Tarjeta(Modifier.fillMaxWidth(), fondo = Color.White) {
                if (e.ultimasVentas.isEmpty()) Text("Aún no hay ventas.", color = Suave)
                val nombres = e.ultimasVentas.mapNotNull { it.productos }.distinct().sorted()
                e.ultimasVentas.forEachIndexed { i, venta ->
                    if (i > 0) HorizontalDivider()
                    FilaVenta(null, venta, nombres.indexOf(venta.productos))
                }
            }
            Text("Última sincronización: ${Formato.fechaHora(e.actualizadoEn)} · cada 10 s", color = Suave,
                fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun NivelConPrecio(
    tanque: TanqueEnVivoDto,
    indiceColor: Int,
    producto: ProductoDto?,
    modifier: Modifier,
    alEditarPrecio: (ProductoDto) -> Unit,
) {
    val color = ColoresCombustible[indiceColor.coerceAtLeast(0) % ColoresCombustible.size]
    val critico = tanque.nivel == "CRITICO"
    Tarjeta(modifier, fondo = if (critico) Color.White else Gris, borde = if (critico) Rojo else Borde) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Punto(color)
            Spacer(Modifier.width(6.dp))
            Text(tanque.producto, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1)
            Text(Formato.porcentaje(tanque.porcentaje), color = if (critico) Rojo else Suave, fontSize = 13.sp)
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(Formato.galonesEnteros(tanque.stockGal), fontWeight = FontWeight.Bold, fontSize = 24.sp)
            Text(" " + Formato.unidad(tanque.unidad), color = Suave, fontSize = 13.sp, modifier = Modifier.padding(bottom = 3.dp))
        }
        BarraDeNivel(tanque.porcentaje.toFloat() / 100f, color)
        Text(if (critico) "Stock crítico · reabastecer"
            else "Capacidad: ${Formato.galonesEnteros(tanque.capacidadGal)} ${Formato.unidad(tanque.unidad)}",
            color = if (critico) Rojo else Suave, fontSize = 11.sp)
        if (producto != null) {
            Tarjeta(Modifier.fillMaxWidth(), fondo = Color.White, alTocar = { alEditarPrecio(producto) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Formato.soles(producto.precioVigente), fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text("Cambiar", color = Azul, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun DialogoPrecio(producto: ProductoDto, alCerrar: () -> Unit, alGuardar: (String) -> Unit) {
    var texto by remember { mutableStateOf(producto.precioVigente?.toPlainString().orEmpty()) }
    AlertDialog(
        onDismissRequest = alCerrar,
        title = { Text("Precio de ${producto.nombre}") },
        text = {
            Column {
                Text("Nuevo precio por galón. Rige desde ahora en todas las estaciones.", color = Suave, fontSize = 13.sp)
                Spacer(Modifier.width(1.dp))
                OutlinedTextField(texto, { texto = it }, label = { Text("S/ por galón") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.padding(top = 12.dp))
            }
        },
        confirmButton = { TextButton(onClick = { alGuardar(texto) }) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = alCerrar) { Text("Cancelar", color = Tinta) } },
    )
}

@Composable
private fun DialogoBloqueo(alCerrar: () -> Unit, alBloquear: (String) -> Unit) {
    var motivo by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = alCerrar,
        title = { Text("Bloquear la estación") },
        text = {
            Column {
                Text("Mientras dure, no se vende ni se abren cajas. Las terminales lo verán al instante.",
                    color = Suave, fontSize = 13.sp)
                OutlinedTextField(motivo, { motivo = it }, label = { Text("Motivo") }, singleLine = true,
                    modifier = Modifier.padding(top = 12.dp))
            }
        },
        confirmButton = { TextButton(onClick = { alBloquear(motivo) }) { Text("Bloquear", color = Rojo) } },
        dismissButton = { TextButton(onClick = alCerrar) { Text("Cancelar", color = Tinta) } },
    )
}
