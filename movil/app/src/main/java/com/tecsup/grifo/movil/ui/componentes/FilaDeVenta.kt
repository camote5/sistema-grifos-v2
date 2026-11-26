package com.tecsup.grifo.movil.ui.componentes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.remoto.dto.VentaRecienteDto
import com.tecsup.grifo.movil.ui.theme.Aviso
import com.tecsup.grifo.movil.ui.theme.ColoresCombustible
import com.tecsup.grifo.movil.ui.theme.TextoTenue

/** Una venta de la lista: combustible, fecha y hora, sede · isla · operador, total y medio de pago o estado. */
@Composable
fun FilaDeVenta(estacion: String?, venta: VentaRecienteDto, indiceColor: Int, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 8.dp).semantics(mergeDescendants = true) { },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(ColoresCombustible[indiceColor.coerceAtLeast(0) % ColoresCombustible.size]))
        Column(Modifier.weight(1f)) {
            Text(venta.productos ?: stringResource(R.string.venta_generica), style = MaterialTheme.typography.titleSmall)
            Text(Formato.fechaHora(venta.fechaHora), color = TextoTenue, style = MaterialTheme.typography.bodySmall)
            Text(listOfNotNull(estacion, venta.isla?.let { stringResource(R.string.venta_isla, it) }, venta.operador).joinToString(" · "),
                color = TextoTenue, style = MaterialTheme.typography.bodySmall)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(Formato.soles(venta.total), style = MaterialTheme.typography.titleSmall)
            when {
                venta.estado == "ANULADA" -> Pastilla(stringResource(R.string.venta_anulada), Tono.PELIGRO)
                venta.estadoComprobante == "ACEPTADO" || venta.estadoComprobante == "OBSERVADO" ->
                    Text(Formato.medioDePago(venta.medioPago), color = TextoTenue, style = MaterialTheme.typography.bodySmall)
                else -> Text(stringResource(R.string.venta_en_envio), color = Aviso, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
