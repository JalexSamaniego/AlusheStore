package com.alushestore.ui.screens.agenda

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alushestore.data.local.RecordatoriosManager
import com.alushestore.data.local.entities.EntregaEntity
import com.alushestore.data.local.entities.EstadoEntrega
import com.alushestore.data.local.entities.MetodoPago
import com.alushestore.data.local.entities.TipoEntrega
import com.alushestore.data.remote.PuntoEntrega
import com.alushestore.domain.ProductoUnificado
import com.alushestore.ui.components.*
import com.alushestore.ui.theme.*
import com.alushestore.viewmodel.AgendaViewModel
import com.alushestore.viewmodel.ApartadoAgendable
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// ── Detalle de una entrega ────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EntregaDetalleSheet(
    entrega: EntregaEntity,
    cobrarAlAbrir: Boolean,
    onDismiss: () -> Unit,
    onEntregada: (MetodoPago) -> Unit,
    onMapa: () -> Unit,
    onWhatsApp: () -> Unit,
    onEditar: () -> Unit,
    onCancelar: () -> Unit,
    onEliminar: () -> Unit
) {
    var cobrando by remember(entrega.id) { mutableStateOf(cobrarAlAbrir && entrega.esPendiente) }
    var metodo by remember { mutableStateOf(MetodoPago.EFECTIVO) }
    var confirmarCancelar by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AlusheCream,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(16.dp))) {
                FotoLugar(entrega, Modifier.fillMaxSize(), tamanoIcono = 48.dp)
                Pastilla(
                    "${SimpleDateFormat("EEE d MMM", Locale("es", "MX")).format(Date(entrega.fecha))} · ${hora(entrega.fecha)}",
                    AlusheInk, AlusheCream, Modifier.align(Alignment.TopStart).padding(10.dp)
                )
            }
            Text(entrega.lugar, fontFamily = Montserrat, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = AlusheInk)
            FilaProducto(entrega)
            if (entrega.telefono.isNotBlank() || entrega.quienEntrega.isNotBlank()) {
                Text(
                    listOfNotNull(
                        entrega.telefono.takeIf { it.isNotBlank() }?.let { "Tel. $it" },
                        entrega.quienEntrega.takeIf { it.isNotBlank() }?.let { "Entrega: $it" }
                    ).joinToString(" · "),
                    fontFamily = DmSans, fontSize = 13.sp, color = AlusheInkMid
                )
            }
            if (entrega.apartadoId != null && entrega.esPendiente) {
                Text("Viene de un apartado: al entregarla se cobra su saldo y el apartado queda entregado.",
                    fontFamily = DmSans, fontSize = 12.sp, color = AlusheInkLight)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BotonSecundario("Cómo llegar", Icons.Default.Directions, onMapa, Modifier.weight(1f))
                if (entrega.telefono.isNotBlank()) BotonSecundario("WhatsApp", Icons.Default.Chat, onWhatsApp, Modifier.weight(1f))
            }

            when (entrega.estadoEntrega) {
                EstadoEntrega.PENDIENTE -> {
                    if (cobrando) {
                        Card(
                            shape = ShapeCardLg,
                            colors = CardDefaults.cardColors(containerColor = AlusheWhite),
                            border = BorderStroke(1.5.dp, AlusheGreen)
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("¿Cómo pagó?", fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = AlusheInk)
                                MetodoPagoSelector(seleccionado = metodo, onSeleccionar = { metodo = it })
                                Text(
                                    "Se registra una venta de ${entrega.total.toMXN()} en la base activa.",
                                    fontFamily = DmSans, fontSize = 12.sp, color = AlusheInkMid
                                )
                                AlusheButton("Confirmar entrega", { onEntregada(metodo) }, Modifier.fillMaxWidth())
                            }
                        }
                    } else {
                        AlusheButton("Marcar como entregada", { cobrando = true }, Modifier.fillMaxWidth())
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BotonSecundario("Editar", Icons.Default.Edit, onEditar, Modifier.weight(1f))
                        BotonSecundario("Cancelar entrega", Icons.Default.EventBusy, { confirmarCancelar = true }, Modifier.weight(1f), peligro = true)
                    }
                }
                else -> {
                    Pastilla(
                        if (entrega.estadoEntrega == EstadoEntrega.ENTREGADA) "Entregada · venta registrada" else "Cancelada",
                        if (entrega.estadoEntrega == EstadoEntrega.ENTREGADA) AlusheGreenSurface else AlusheRedSurface,
                        if (entrega.estadoEntrega == EstadoEntrega.ENTREGADA) AlusheGreenDark else AlusheRed
                    )
                    BotonSecundario("Quitar de la agenda", Icons.Default.Delete, onEliminar, Modifier.fillMaxWidth(), peligro = true)
                }
            }
        }
    }

    if (confirmarCancelar) {
        AlertDialog(
            onDismissRequest = { confirmarCancelar = false },
            containerColor = AlusheWhite,
            title = { Text("¿Cancelar la entrega?", fontFamily = Montserrat, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Se quita de la ruta y se apagan sus recordatorios. No se registra ninguna venta" +
                        if (entrega.apartadoId != null) " y el apartado sigue pendiente." else ".",
                    fontFamily = DmSans
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmarCancelar = false; onCancelar() }) {
                    Text("Cancelar entrega", color = AlusheRed, fontFamily = Montserrat, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmarCancelar = false }) { Text("Volver", color = AlusheInkMid, fontFamily = Montserrat) }
            }
        )
    }
}

@Composable
private fun BotonSecundario(
    texto: String,
    icono: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    peligro: Boolean = false
) {
    OutlinedButton(
        onClick = onClick,
        shape = ShapePill,
        border = BorderStroke(1.dp, if (peligro) AlusheRed.copy(alpha = 0.4f) else AlusheBorder),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = AlusheWhite),
        modifier = modifier.height(46.dp).bounce()
    ) {
        Icon(icono, null, tint = if (peligro) AlusheRed else AlusheGreenDark, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(texto, fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 13.sp,
            color = if (peligro) AlusheRed else AlusheInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ── Agendar / editar ──────────────────────────────────────────────────────────

private enum class Origen(val etiqueta: String) { APARTADO("Apartado"), PRODUCTO("Producto"), OTRO("Otro") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NuevaEntregaSheet(
    viewModel: AgendaViewModel,
    existente: EntregaEntity?,
    diaInicial: Long,
    onDismiss: () -> Unit,
    onGuardar: (EntregaEntity) -> Unit
) {
    val puntos by viewModel.puntos.collectAsStateWithLifecycle()
    val apartados by viewModel.apartados.collectAsStateWithLifecycle()
    val catalogo by viewModel.catalogo.collectAsStateWithLifecycle()
    val u1 by viewModel.usuario1.collectAsStateWithLifecycle()
    val u2 by viewModel.usuario2.collectAsStateWithLifecycle()
    val activo by viewModel.vendedorActivo.collectAsStateWithLifecycle()

    val e = existente
    var origen by remember {
        mutableStateOf(
            when {
                e == null -> if (apartados.isNotEmpty()) Origen.APARTADO else Origen.PRODUCTO
                e.apartadoId != null -> Origen.APARTADO
                e.productoIdLocal != null || e.productoRemotoId != null -> Origen.PRODUCTO
                else -> Origen.OTRO
            }
        )
    }
    var apartadoId by remember { mutableStateOf(e?.apartadoId) }
    var producto by remember { mutableStateOf<ProductoUnificado?>(null) }
    var busqueda by remember { mutableStateOf("") }
    var descripcion by remember { mutableStateOf(e?.descripcion.orEmpty()) }
    var monto by remember { mutableStateOf(e?.monto?.let { formatoMonto(it) }.orEmpty()) }
    var foto by remember { mutableStateOf(e?.fotoProducto) }
    var costo by remember { mutableStateOf(e?.costoUnitario ?: 0.0) }
    var idLocal by remember { mutableStateOf(e?.productoIdLocal) }
    var idRemoto by remember { mutableStateOf(e?.productoRemotoId) }
    var cliente by remember { mutableStateOf(e?.clienteNombre.orEmpty()) }
    var telefono by remember { mutableStateOf(e?.telefono.orEmpty()) }

    var tipo by remember { mutableStateOf(e?.tipoEntrega ?: TipoEntrega.PUNTO) }
    var puntoId by remember { mutableStateOf(e?.puntoId) }
    var direccion by remember { mutableStateOf(if (e?.tipoEntrega == TipoEntrega.DOMICILIO) e.lugar else "") }
    var enlaceMaps by remember { mutableStateOf(if (e?.tipoEntrega == TipoEntrega.DOMICILIO) e.mapsUrl.orEmpty() else "") }
    var envio by remember { mutableStateOf(e?.envio?.takeIf { it > 0 }?.let { formatoMonto(it) }.orEmpty()) }

    var dia by remember { mutableStateOf(e?.let { AgendaViewModel.inicioDelDia(it.fecha) } ?: diaInicial) }
    var minutos by remember {
        mutableStateOf(
            e?.let { ((it.fecha - AgendaViewModel.inicioDelDia(it.fecha)) / 60_000L).toInt() }
                ?: horaSugerida(diaInicial)
        )
    }
    var quien by remember { mutableStateOf(e?.quienEntrega?.takeIf { it.isNotBlank() } ?: activo) }
    var verFecha by remember { mutableStateOf(false) }
    var verHora by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val punto = puntos.firstOrNull { it.id == puntoId }

    /** Cambia el día; si hay punto elegido, vuelve a su hora mientras no haya pasado */
    val elegirDia: (Long) -> Unit = { nuevo ->
        dia = nuevo
        if (tipo == TipoEntrega.PUNTO) punto?.minutosDelDia?.let { m ->
            minutos = if (yaPaso(nuevo + m * 60_000L, null)) horaSugerida(nuevo) else m
        }
        error = null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AlusheCream,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
                .padding(horizontal = 18.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(if (e == null) "Agendar entrega" else "Editar entrega",
                fontFamily = PlayfairDisplay, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = AlusheInk)

            // ¿Qué se entrega?
            Seccion("¿QUÉ SE ENTREGA?")
            Segmentos(Origen.values().map { it.etiqueta }, origen.ordinal) { origen = Origen.values()[it] }

            when (origen) {
                Origen.APARTADO -> {
                    if (apartados.isEmpty()) {
                        Text("No hay apartados pendientes.", fontFamily = DmSans, fontSize = 13.sp, color = AlusheInkLight)
                    }
                    apartados.forEach { a ->
                        OpcionApartado(a, elegido = apartadoId == a.apartadoId) {
                            apartadoId = a.apartadoId
                            descripcion = a.descripcion
                            monto = formatoMonto(a.saldo)
                            cliente = a.clienteNombre
                            telefono = a.telefono
                            foto = a.foto
                            idLocal = null; idRemoto = null; costo = 0.0
                        }
                    }
                }
                Origen.PRODUCTO -> {
                    Campo("Buscar producto", busqueda, { busqueda = it }, icono = Icons.Default.Search)
                    val q = ProductoUnificado.normalizar(busqueda)
                    val resultados = if (q.isBlank()) emptyList() else catalogo
                        .filter { ProductoUnificado.normalizar(it.nombre).contains(q) || it.sku?.contains(busqueda.trim(), true) == true }
                        .sortedByDescending { it.stockDisponible > 0 }
                        .take(6)
                    resultados.forEach { p ->
                        OpcionProducto(p, elegido = producto?.clave == p.clave) {
                            producto = p
                            descripcion = p.nombre
                            monto = formatoMonto(p.precio)
                            foto = p.urlImagen
                            costo = p.costo
                            idLocal = p.idLocal; idRemoto = p.idRemoto
                            apartadoId = null
                            busqueda = ""
                        }
                    }
                    if (descripcion.isNotBlank() && (idLocal != null || idRemoto != null)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FotoProducto(foto, descripcion, 44.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(descripcion, fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AlusheInk)
                        }
                    }
                    Campo("Precio", monto, { monto = it }, numerico = true)
                }
                Origen.OTRO -> {
                    Campo("¿Qué se entrega?", descripcion, { descripcion = it; apartadoId = null; idLocal = null; idRemoto = null; foto = null })
                    Campo("Cobrar", monto, { monto = it }, numerico = true)
                }
            }
            if (origen != Origen.APARTADO) {
                Campo("Cliente", cliente, { cliente = it }, mayusculas = true)
                Campo("Teléfono (opcional)", telefono, { telefono = it }, telefonoTeclado = true)
            }

            // ¿Dónde?
            Seccion("¿DÓNDE?")
            Segmentos(listOf("Punto de entrega", "A domicilio"), if (tipo == TipoEntrega.PUNTO) 0 else 1) {
                tipo = if (it == 0) TipoEntrega.PUNTO else TipoEntrega.DOMICILIO
            }
            if (tipo == TipoEntrega.PUNTO) {
                if (puntos.isEmpty()) {
                    Text("Conéctate a internet para traer los puntos de alushe.store.", fontFamily = DmSans, fontSize = 13.sp, color = AlusheInkLight)
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(puntos, key = { it.id }) { p ->
                        TarjetaPunto(p, elegido = p.id == puntoId) {
                            puntoId = p.id
                            // Se propone la hora del punto sólo si todavía no pasa;
                            // si ya pasó hoy, queda la siguiente hora libre y se puede cambiar
                            p.minutosDelDia?.let { m ->
                                minutos = if (yaPaso(dia + m * 60_000L, null)) horaSugerida(dia) else m
                            }
                            error = null
                        }
                    }
                }
            } else {
                Campo("Dirección", direccion, { direccion = it }, mayusculas = true)
                Campo("Enlace de Maps (opcional)", enlaceMaps, { enlaceMaps = it }, icono = Icons.Default.Link)
                Text("Pega la ubicación que te mandó el cliente por WhatsApp. Sin enlace, se busca la dirección.",
                    fontFamily = DmSans, fontSize = 12.sp, color = AlusheInkLight)
                Campo("Envío (lo cotizan ustedes)", envio, { envio = it }, numerico = true)
            }

            // ¿Cuándo?
            Seccion("¿CUÁNDO?")
            val hoy = AgendaViewModel.inicioDelDia(System.currentTimeMillis())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Chip("Hoy", dia == hoy) { elegirDia(hoy) }
                Chip("Mañana", dia == hoy + AgendaViewModel.DIA) { elegirDia(hoy + AgendaViewModel.DIA) }
                Chip(
                    if (dia != hoy && dia != hoy + AgendaViewModel.DIA) SimpleDateFormat("EEE d MMM", Locale("es", "MX")).format(Date(dia)) else "Otro día",
                    dia != hoy && dia != hoy + AgendaViewModel.DIA
                ) { verFecha = true }
            }
            val horaPasada = yaPaso(dia + minutos * 60_000L, e)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Chip("🕓 ${hora(dia + minutos * 60_000L)}", true, alerta = horaPasada) { verHora = true }
                Spacer(Modifier.width(8.dp))
                when {
                    horaPasada -> Text("Esa hora ya pasó", fontFamily = DmSans, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = AlusheRed)
                    tipo == TipoEntrega.PUNTO && punto?.hora != null ->
                        Text("Hora del punto: ${punto.hora}", fontFamily = DmSans, fontSize = 12.sp, color = AlusheInkLight)
                }
            }

            // ¿Quién entrega?
            Seccion("¿QUIÉN ENTREGA?")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(u1, u2).distinct().forEach { n -> Chip(n, quien == n) { quien = n } }
            }

            error?.let { Text(it, fontFamily = DmSans, fontSize = 13.sp, color = AlusheRed) }

            AlusheButton(if (e == null) "Agendar entrega" else "Guardar cambios", {
                val lugar = if (tipo == TipoEntrega.PUNTO) punto?.nombre else direccion.trim()
                val cobro = monto.aNumero()
                error = when {
                    descripcion.isBlank() -> "Falta qué se entrega"
                    lugar.isNullOrBlank() -> if (tipo == TipoEntrega.PUNTO) "Elige un punto" else "Falta la dirección"
                    cobro == null -> "Revisa el monto a cobrar"
                    yaPaso(dia + minutos * 60_000L, e) -> "Esa hora ya pasó: elige una más tarde u otro día"
                    else -> null
                }
                if (error == null) {
                    onGuardar(
                        EntregaEntity(
                            id = e?.id ?: 0,
                            fecha = dia + minutos * 60_000L,
                            tipo = tipo.name,
                            puntoId = if (tipo == TipoEntrega.PUNTO) punto?.id else null,
                            lugar = lugar!!,
                            mapsUrl = if (tipo == TipoEntrega.PUNTO) punto?.mapsUrl else enlaceMaps.trim().ifBlank { null },
                            fotoLugar = if (tipo == TipoEntrega.PUNTO) punto?.refImg else null,
                            clienteNombre = cliente.trim(),
                            telefono = telefono.trim(),
                            descripcion = descripcion.trim(),
                            monto = cobro!!,
                            envio = if (tipo == TipoEntrega.DOMICILIO) envio.aNumero() ?: 0.0 else 0.0,
                            quienEntrega = quien,
                            apartadoId = if (origen == Origen.APARTADO) apartadoId else null,
                            productoIdLocal = if (origen == Origen.PRODUCTO) idLocal else null,
                            productoRemotoId = if (origen == Origen.PRODUCTO) idRemoto else null,
                            costoUnitario = if (origen == Origen.PRODUCTO) costo else 0.0,
                            fotoProducto = foto,
                            notas = e?.notas.orEmpty(),
                            creada = e?.creada ?: System.currentTimeMillis()
                        )
                    )
                }
            }, Modifier.fillMaxWidth())
        }
    }

    if (verFecha) {
        // El selector trabaja en UTC: se le da y se lee el día "de calendario"
        // Sólo de hoy en adelante
        val hoyUtc = aUtc(AgendaViewModel.inicioDelDia(System.currentTimeMillis()))
        val estado = rememberDatePickerState(
            initialSelectedDateMillis = aUtc(dia),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= hoyUtc
                override fun isSelectableYear(year: Int) = year >= Calendar.getInstance().get(Calendar.YEAR)
            }
        )
        DatePickerDialog(
            onDismissRequest = { verFecha = false },
            confirmButton = {
                TextButton(onClick = {
                    estado.selectedDateMillis?.let { elegirDia(deUtc(it)) }
                    verFecha = false
                }) { Text("Listo", color = AlusheGreenDark, fontFamily = Montserrat, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { verFecha = false }) { Text("Cancelar", color = AlusheInkMid) } }
        ) { DatePicker(state = estado) }
    }

    if (verHora) {
        val estado = rememberTimePickerState(initialHour = minutos / 60, initialMinute = minutos % 60, is24Hour = false)
        AlertDialog(
            onDismissRequest = { verHora = false },
            containerColor = AlusheWhite,
            text = { TimePicker(state = estado) },
            confirmButton = {
                TextButton(onClick = { minutos = estado.hour * 60 + estado.minute; verHora = false }) {
                    Text("Listo", color = AlusheGreenDark, fontFamily = Montserrat, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { verHora = false }) { Text("Cancelar", color = AlusheInkMid) } }
        )
    }
}

@Composable
private fun TarjetaPunto(p: PuntoEntrega, elegido: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(124.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(AlusheWhite)
            .border(if (elegido) 2.dp else 1.dp, if (elegido) AlusheGreen else AlusheBorder, RoundedCornerShape(14.dp))
            .bounceClickable { onClick() }
    ) {
        Box(Modifier.fillMaxWidth().height(78.dp)) {
            Imagen(p.refImg, p.nombre, Icons.Default.Storefront, Modifier.fillMaxSize(), 26.dp, AlusheCreamDark)
            if (elegido) {
                Icon(Icons.Default.CheckCircle, null, tint = AlusheGreen,
                    modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(22.dp).clip(RoundedCornerShape(11.dp)).background(AlusheWhite))
            }
        }
        Column(Modifier.padding(8.dp)) {
            Text(p.hora.orEmpty(), fontFamily = Montserrat, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, color = AlusheGreenDark)
            Text(p.nombre, fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = AlusheInk,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun OpcionApartado(a: ApartadoAgendable, elegido: Boolean, onClick: () -> Unit) {
    FilaOpcion(elegido, onClick) {
        FotoProducto(a.foto, a.descripcion, 44.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(a.descripcion, fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AlusheInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${a.clienteNombre} · saldo ${a.saldo.toMXN()}", fontFamily = DmSans, fontSize = 12.sp, color = AlusheInkMid)
        }
    }
}

@Composable
private fun OpcionProducto(p: ProductoUnificado, elegido: Boolean, onClick: () -> Unit) {
    FilaOpcion(elegido, onClick) {
        FotoProducto(p.urlImagen, p.nombre, 44.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(p.nombre, fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AlusheInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${p.precio.toMXN()} · ${p.stockDisponible} disp", fontFamily = DmSans, fontSize = 12.sp,
                color = if (p.stockDisponible > 0) AlusheInkMid else AlusheRed)
        }
    }
}

@Composable
private fun FilaOpcion(elegido: Boolean, onClick: () -> Unit, contenido: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ShapeCard)
            .background(if (elegido) AlusheGreenSurface else AlusheWhite)
            .border(if (elegido) 1.5.dp else 1.dp, if (elegido) AlusheGreen else AlusheBorder, ShapeCard)
            .bounceClickable { onClick() }
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = contenido
    )
}

// ── Recordatorios ─────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecordatoriosSheet(actuales: Set<Int>, onDismiss: () -> Unit, onGuardar: (Set<Int>) -> Unit) {
    var elegidos by remember { mutableStateOf(actuales) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = AlusheCream,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Recordatorios", fontFamily = PlayfairDisplay, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = AlusheInk)
            Text("Elige cuánto antes de cada entrega te avisa la app. Puedes marcar varios.",
                fontFamily = DmSans, fontSize = 13.sp, color = AlusheInkMid)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                RecordatoriosManager.OPCIONES.forEach { min ->
                    Chip(RecordatoriosManager.etiqueta(min), min in elegidos, Modifier.weight(1f), compacto = true) {
                        elegidos = if (min in elegidos) elegidos - min else elegidos + min
                    }
                }
            }
            if (elegidos.isEmpty()) {
                Text("Sin ninguno marcado, la agenda no avisará.", fontFamily = DmSans, fontSize = 12.sp, color = AlusheRed)
            }
            AlusheButton("Guardar", { onGuardar(elegidos) }, Modifier.fillMaxWidth())
        }
    }
}

// ── Piezas pequeñas ───────────────────────────────────────────────────────────

@Composable
private fun Seccion(texto: String) {
    Text(texto, fontFamily = Montserrat, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp,
        letterSpacing = 1.sp, color = AlusheInkLight, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Segmentos(opciones: List<String>, seleccionado: Int, onElegir: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(ShapePill).background(AlusheWhite).border(1.dp, AlusheBorder, ShapePill).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        opciones.forEachIndexed { i, o ->
            val activo = i == seleccionado
            Text(
                o,
                fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                color = if (activo) AlusheCream else AlusheInkMid,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.weight(1f).clip(ShapePill).background(if (activo) AlusheInk else AlusheWhite)
                    .bounceClickable { onElegir(i) }.padding(vertical = 9.dp)
            )
        }
    }
}

@Composable
private fun Chip(
    texto: String,
    activo: Boolean,
    modifier: Modifier = Modifier,
    compacto: Boolean = false,
    alerta: Boolean = false,
    onClick: () -> Unit
) {
    val fondo = when { alerta -> AlusheRedSurface; activo -> AlusheGreen; else -> AlusheWhite }
    val borde = when { alerta -> AlusheRed; activo -> AlusheGreen; else -> AlusheBorder }
    Text(
        texto,
        fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 13.sp,
        color = when { alerta -> AlusheRed; activo -> AlusheInk; else -> AlusheInkMid },
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = modifier
            .clip(ShapePill)
            .background(fondo)
            .border(1.dp, borde, ShapePill)
            .bounceClickable { onClick() }
            .padding(horizontal = if (compacto) 2.dp else 14.dp, vertical = 8.dp)
    )
}

@Composable
private fun Campo(
    etiqueta: String,
    valor: String,
    onCambio: (String) -> Unit,
    numerico: Boolean = false,
    telefonoTeclado: Boolean = false,
    mayusculas: Boolean = false,
    icono: androidx.compose.ui.graphics.vector.ImageVector? = null
) {
    OutlinedTextField(
        value = valor,
        onValueChange = onCambio,
        label = { Text(etiqueta, fontFamily = Montserrat, fontWeight = FontWeight.SemiBold, fontSize = 12.sp) },
        prefix = if (numerico) ({ Text("$ ", fontFamily = DmSans) }) else null,
        leadingIcon = icono?.let { { Icon(it, null, tint = AlusheInkLight) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = when {
                numerico -> KeyboardType.Decimal
                telefonoTeclado -> KeyboardType.Phone
                else -> KeyboardType.Text
            },
            capitalization = if (mayusculas) KeyboardCapitalization.Sentences else KeyboardCapitalization.None
        ),
        shape = ShapeCard,
        modifier = Modifier.fillMaxWidth(),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = AlusheGreen,
            focusedLabelColor = AlusheGreenDark,
            cursorColor = AlusheGreen,
            unfocusedContainerColor = AlusheWhite,
            focusedContainerColor = AlusheWhite
        )
    )
}

/**
 * ¿La fecha elegida ya pasó? Al editar, si no se movió la hora de una
 * entrega que ya estaba atrasada, se deja guardar (p. ej. corregir el monto).
 */
private fun yaPaso(fecha: Long, existente: EntregaEntity?): Boolean =
    fecha < System.currentTimeMillis() && fecha != existente?.fecha

/** Hoy: la siguiente hora en punto (que no haya pasado). Otro día: 4:00 pm, cuando empiezan los puntos. */
private fun horaSugerida(dia: Long): Int {
    val ahora = System.currentTimeMillis()
    if (dia != AgendaViewModel.inicioDelDia(ahora)) return 16 * 60
    val minutosAhora = ((ahora - dia) / 60_000L).toInt()
    return ((minutosAhora / 60 + 1) * 60).coerceAtMost(23 * 60)
}

private fun formatoMonto(v: Double): String = if (v % 1.0 == 0.0) v.toLong().toString() else "%.2f".format(v)

private fun String.aNumero(): Double? = replace(",", "").replace("$", "").trim().toDoubleOrNull()?.takeIf { it >= 0 }

/** Medianoche local → la misma fecha a medianoche UTC (lo que espera el DatePicker) */
private fun aUtc(local: Long): Long {
    val c = Calendar.getInstance().apply { timeInMillis = local }
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear(); set(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

private fun deUtc(utc: Long): Long {
    val c = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utc }
    return Calendar.getInstance().apply {
        clear(); set(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}
