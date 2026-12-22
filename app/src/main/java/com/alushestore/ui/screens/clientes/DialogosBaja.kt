package com.alushestore.ui.screens.clientes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alushestore.data.local.entities.ApartadoConAbonos
import com.alushestore.data.local.entities.ClienteEntity
import com.alushestore.data.local.entities.EstadoApartado
import com.alushestore.domain.ReglasBaja
import com.alushestore.domain.ResumenBaja
import com.alushestore.ui.components.*
import com.alushestore.ui.theme.*

/** Antes de dar de baja a un cliente: qué se queda y qué cambia */
@Composable
internal fun BajaClienteDialog(
    cliente: ClienteEntity,
    resumen: ResumenBaja,
    onDismiss: () -> Unit,
    onConfirmar: (devolvioDinero: Boolean) -> Unit
) {
    if (resumen.sinHistorial) {
        DialogoBaja(
            titulo = "¿Eliminar a ${cliente.nombre}?",
            conserva = emptyList(),
            cambia = listOf("Se borra el cliente. No tiene apartados ni abonos."),
            montoDevolvible = 0.0, confirmar = "Eliminar",
            onDismiss = onDismiss, onConfirmar = onConfirmar
        )
        return
    }
    DialogoBaja(
        titulo = "¿Archivar a ${cliente.nombre}?",
        conserva = listOf(
            if (resumen.apartados == 1) "Su apartado y sus abonos" else "Sus ${resumen.apartados} apartados y sus abonos",
            if (resumen.preguntaDevolucion) "Las ventas ya cobradas, salvo lo que hayas devuelto (abajo)"
            else "Las ventas ya cobradas en tus bases"
        ),
        cambia = buildList {
            add("Deja de aparecer en Clientes. Lo puedes restaurar desde Archivados.")
            if (resumen.pendientes > 0) add(
                (if (resumen.pendientes == 1) "Su apartado pendiente se cancela"
                else "Sus ${resumen.pendientes} apartados pendientes se cancelan") +
                    " y las piezas que no se llevó vuelven al stock."
            )
            if (resumen.parciales > 0) add(
                "Donde ya se llevó alguna pieza, el dinero cobrado no se toca."
            )
        },
        montoDevolvible = resumen.montoDevolvible, confirmar = "Archivar",
        onDismiss = onDismiss, onConfirmar = onConfirmar
    )
}

/** Antes de borrar un apartado */
@Composable
internal fun EliminarApartadoDialog(
    item: ApartadoConAbonos,
    tienePiezaReservada: Boolean,
    onDismiss: () -> Unit,
    onConfirmar: (devolvioDinero: Boolean) -> Unit
) {
    val pendiente = item.apartado.estado == EstadoApartado.PENDIENTE
    val conAbonos = item.abonos.any { it.monto > 0.0 }
    val devolvible = if (ReglasBaja.sePuedeDevolver(item)) item.abonos.sumOf { it.monto } else 0.0
    DialogoBaja(
        titulo = "¿Eliminar este apartado?",
        conserva = if (conAbonos && devolvible <= 0.0) listOf("Las ventas ya cobradas en tus bases") else emptyList(),
        cambia = buildList {
            add("Se borra \"${item.apartado.descripcion}\" (${item.apartado.monto.toMXN()})" +
                (if (conAbonos) " con su historial de abonos" else "") + ". No se puede deshacer.")
            if (pendiente && tienePiezaReservada) add("Las piezas que no se ha llevado vuelven al stock.")
        },
        montoDevolvible = devolvible, confirmar = "Eliminar",
        onDismiss = onDismiss, onConfirmar = onConfirmar
    )
}

/**
 * Si hay dinero de algo sin entregar, no deja confirmar hasta que se conteste
 * si se devolvió: de esa respuesta depende que la venta se quede o no.
 */
@Composable
private fun DialogoBaja(
    titulo: String,
    conserva: List<String>,
    cambia: List<String>,
    montoDevolvible: Double,
    confirmar: String,
    onDismiss: () -> Unit,
    onConfirmar: (Boolean) -> Unit
) {
    val pregunta = montoDevolvible > 0.0
    var devolvio by remember { mutableStateOf<Boolean?>(null) }
    val listo = !pregunta || devolvio != null

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AlusheWhite,
        shape = ShapeCardLg,
        title = { Text(titulo, fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = AlusheInk) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (conserva.isNotEmpty()) Lista("SE CONSERVA", conserva, AlusheGreenDark)
                Lista("QUÉ CAMBIA", cambia, AlusheInkMid)
                if (pregunta) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("¿Le devolviste el dinero?", fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = AlusheInk)
                        Text("Abonó ${montoDevolvible.toMXN()} por algo que no se ha entregado.",
                            fontFamily = DmSans, fontSize = 12.sp, color = AlusheInkMid)
                        Opcion("No, me lo quedé", "La venta se queda en la base", devolvio == false) { devolvio = false }
                        Opcion("Sí, se lo devolví", "Se quita de la base, si sigue abierta", devolvio == true) { devolvio = true }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirmar(devolvio == true) },
                enabled = listo,
                colors = ButtonDefaults.textButtonColors(contentColor = AlusheRed)
            ) { Text(confirmar, fontFamily = Montserrat, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Volver", fontFamily = Montserrat, color = AlusheInkMid) }
        }
    )
}

@Composable
private fun Lista(titulo: String, renglones: List<String>, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(titulo, fontFamily = Montserrat, fontWeight = FontWeight.ExtraBold, fontSize = 10.sp, letterSpacing = 1.sp, color = color)
        renglones.forEach { Text("• $it", fontFamily = DmSans, fontSize = 13.sp, color = AlusheInk) }
    }
}

@Composable
private fun Opcion(titulo: String, detalle: String, elegida: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(ShapeCard).clickable { onClick() }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = elegida, onClick = onClick, colors = RadioButtonDefaults.colors(selectedColor = AlusheGreen))
        Column {
            Text(titulo, fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AlusheInk)
            Text(detalle, fontFamily = DmSans, fontSize = 12.sp, color = AlusheInkMid)
        }
    }
}

/** Clientes archivados, para restaurarlos */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArchivadosSheet(
    clientes: List<ClienteEntity>,
    onDismiss: () -> Unit,
    onRestaurar: (ClienteEntity) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = AlusheCream) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp).padding(bottom = 32.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Archivados", fontFamily = PlayfairDisplay, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = AlusheInk)
            Text("Conservan sus apartados y abonos. Restáuralos para verlos otra vez.",
                fontFamily = DmSans, fontSize = 13.sp, color = AlusheInkMid)
            clientes.forEach { c ->
                Surface(shape = ShapeCard, color = AlusheWhite, border = androidx.compose.foundation.BorderStroke(1.dp, AlusheBorder)) {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(c.nombre, fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                            color = AlusheInk, modifier = Modifier.weight(1f))
                        TextButton(onClick = { onRestaurar(c) }) {
                            Text("Restaurar", fontFamily = Montserrat, fontWeight = FontWeight.Bold, color = AlusheGreenDark)
                        }
                    }
                }
            }
        }
    }
}
