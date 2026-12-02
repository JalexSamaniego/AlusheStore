package com.alushestore.ui.screens.agenda

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.alushestore.data.local.entities.EntregaEntity
import com.alushestore.data.local.entities.EstadoEntrega
import com.alushestore.data.local.entities.TipoEntrega
import com.alushestore.ui.components.*
import com.alushestore.ui.theme.*
import com.alushestore.viewmodel.AgendaViewModel
import com.alushestore.viewmodel.DiaAgenda
import com.alushestore.workers.AgendaRecordatorios
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val esMX = Locale("es", "MX")

@Composable
fun AgendaScreen(
    viewModel: AgendaViewModel,
    onBack: () -> Unit,
    entregaInicial: Long? = null
) {
    val dia by viewModel.dia.collectAsStateWithLifecycle()
    val entregas by viewModel.entregasDelDia.collectAsStateWithLifecycle()
    val franja by viewModel.franja.collectAsStateWithLifecycle()
    val ahora by viewModel.ahora.collectAsStateWithLifecycle()
    val enfocada by viewModel.enfocada.collectAsStateWithLifecycle()
    val mensaje by viewModel.mensaje.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var editando by remember { mutableStateOf<EntregaEntity?>(null) }
    var creando by remember { mutableStateOf(false) }
    var verRecordatorios by remember { mutableStateOf(false) }
    var cobrarDirecto by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(entregaInicial) { entregaInicial?.let { viewModel.enfocarPorId(it); cobrarDirecto = true } }
    LaunchedEffect(mensaje) {
        mensaje?.let { snackbar.showSnackbar(it); viewModel.mensajeMostrado() }
    }

    val hoy = AgendaViewModel.inicioDelDia(System.currentTimeMillis())
    val esHoy = dia == hoy
    val pendientes = entregas.filter { it.esPendiente }
    val cerradas = entregas.filterNot { it.esPendiente }
    // La siguiente parada: la primera que no lleva más de media hora atrasada
    val siguiente = if (esHoy) pendientes.firstOrNull { it.fecha >= ahora - 30 * 60_000L } ?: pendientes.firstOrNull()
    else pendientes.firstOrNull()
    val resto = pendientes.filter { it.id != siguiente?.id }

    Scaffold(
        containerColor = AlusheCream,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            AgendaHeader(
                dia = dia,
                pendientes = pendientes.size,
                porCobrar = pendientes.sumOf { it.total },
                onBack = onBack,
                onRecordatorios = { verRecordatorios = true }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { creando = true },
                containerColor = AlusheGreen,
                contentColor = AlusheInk,
                shape = ShapePill,
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("Agendar", fontFamily = Montserrat, fontWeight = FontWeight.Bold) },
                modifier = Modifier.bounce()
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { FranjaDias(franja, dia, hoy) { viewModel.elegirDia(it) } }

            if (entregas.isEmpty()) {
                item {
                    EmptyState(
                        titulo = if (esHoy) "Sin entregas hoy" else "Sin entregas este día",
                        subtitulo = "Toca \"Agendar\" para apartar un punto y una hora",
                        emoji = "📍",
                        modifier = Modifier.padding(top = 32.dp)
                    )
                }
            }

            siguiente?.let { e ->
                item {
                    Etiqueta(
                        when {
                            !esHoy -> "PRIMERA PARADA"
                            e.fecha < ahora - 60_000L -> "PENDIENTE · ERA HACE ${tiempo(((ahora - e.fecha) / 60_000L).toInt())}"
                            else -> "SIGUIENTE PARADA · ${cuentaRegresiva(e.fecha, ahora)}"
                        }
                    )
                }
                item(key = "hero-${e.id}") {
                    ParadaDestacada(
                        entrega = e,
                        onAbrir = { viewModel.enfocar(e) },
                        onEntregada = { cobrarDirecto = true; viewModel.enfocar(e) },
                        onMapa = { abrirMapa(context, e) },
                        onWhatsApp = { abrirWhatsApp(context, e) }
                    )
                }
            }

            if (resto.isNotEmpty()) {
                item { Etiqueta("DESPUÉS") }
                items(resto, key = { it.id }) { e ->
                    ParadaCompacta(e, atrasada = esHoy && e.fecha < ahora - 30 * 60_000L,
                        onAbrir = { viewModel.enfocar(e) }, onMapa = { abrirMapa(context, e) })
                }
            }

            if (cerradas.isNotEmpty()) {
                item { Etiqueta("HECHAS Y CANCELADAS") }
                items(cerradas, key = { it.id }) { e ->
                    ParadaCompacta(e, atrasada = false, onAbrir = { viewModel.enfocar(e) }, onMapa = null)
                }
            }
        }
    }

    enfocada?.let { e ->
        EntregaDetalleSheet(
            entrega = e,
            cobrarAlAbrir = cobrarDirecto,
            onDismiss = { viewModel.enfocar(null); cobrarDirecto = false },
            onEntregada = { metodo -> viewModel.marcarEntregada(e, metodo); cobrarDirecto = false },
            onMapa = { abrirMapa(context, e) },
            onWhatsApp = { abrirWhatsApp(context, e) },
            onEditar = { viewModel.enfocar(null); editando = e },
            onCancelar = { viewModel.cancelar(e) },
            onEliminar = { viewModel.eliminar(e) }
        )
    }

    if (creando || editando != null) {
        NuevaEntregaSheet(
            viewModel = viewModel,
            existente = editando,
            diaInicial = dia,
            onDismiss = { creando = false; editando = null },
            onGuardar = { viewModel.guardar(it); creando = false; editando = null }
        )
    }

    if (verRecordatorios) {
        val actuales by viewModel.recordatorios.collectAsStateWithLifecycle()
        RecordatoriosSheet(
            actuales = actuales,
            onDismiss = { verRecordatorios = false },
            onGuardar = { viewModel.guardarRecordatorios(it); verRecordatorios = false }
        )
    }
}

// ── Encabezado ────────────────────────────────────────────────────────────────

@Composable
private fun AgendaHeader(
    dia: Long,
    pendientes: Int,
    porCobrar: Double,
    onBack: () -> Unit,
    onRecordatorios: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(AlusheInk)
            .statusBarsPadding()
            .padding(horizontal = 4.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.bounce()) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Regresar", tint = AlusheCream)
            }
            Icon(Icons.Default.EventNote, null, tint = AlusheGreen, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Agenda", fontFamily = Montserrat, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, color = AlusheCream)
                Text(
                    buildString {
                        append(SimpleDateFormat("EEEE d 'de' MMMM", esMX).format(Date(dia)).replaceFirstChar { it.uppercase() })
                        if (pendientes > 0) append(" · $pendientes por entregar · ${porCobrar.toMXN()}")
                    },
                    fontFamily = DmSans, fontSize = 12.sp, color = AlusheGreen,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onRecordatorios, modifier = Modifier.bounce()) {
                Icon(Icons.Default.NotificationsActive, "Recordatorios", tint = AlusheCream.copy(alpha = 0.85f))
            }
        }
    }
}

// ── Franja de días ────────────────────────────────────────────────────────────

@Composable
private fun FranjaDias(dias: List<DiaAgenda>, seleccionado: Long, hoy: Long, onElegir: (Long) -> Unit) {
    val letra = SimpleDateFormat("EEE", esMX)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(dias, key = { it.inicio }) { d ->
            val activo = d.inicio == seleccionado
            Column(
                modifier = Modifier
                    .width(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (activo) AlusheInk else AlusheWhite)
                    .border(1.dp, if (activo) AlusheInk else AlusheBorder, RoundedCornerShape(14.dp))
                    .bounceClickable { onElegir(d.inicio) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    if (d.inicio == hoy) "HOY" else letra.format(Date(d.inicio)).take(3).uppercase(),
                    fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 10.sp,
                    color = if (activo) AlusheGreen else AlusheInkLight
                )
                Text(
                    SimpleDateFormat("d", esMX).format(Date(d.inicio)),
                    fontFamily = Montserrat, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp,
                    color = if (activo) AlusheCream else AlusheInk
                )
                Spacer(Modifier.height(3.dp))
                Box(
                    Modifier.size(6.dp).clip(CircleShape)
                        .background(if (d.pendientes > 0) AlusheGreen else Color.Transparent)
                )
            }
        }
    }
}

// ── Tarjetas ──────────────────────────────────────────────────────────────────

@Composable
private fun Etiqueta(texto: String) {
    Text(
        texto,
        fontFamily = Montserrat, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp,
        letterSpacing = 1.sp, color = AlusheInkLight,
        modifier = Modifier.padding(top = 4.dp)
    )
}

/** La siguiente parada, grande, con la foto del punto */
@Composable
private fun ParadaDestacada(
    entrega: EntregaEntity,
    onAbrir: () -> Unit,
    onEntregada: () -> Unit,
    onMapa: () -> Unit,
    onWhatsApp: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().bounceClickable { onAbrir() },
        shape = ShapeCardLg,
        colors = CardDefaults.cardColors(containerColor = AlusheWhite),
        border = BorderStroke(1.5.dp, AlusheGreen),
        elevation = CardDefaults.cardElevation(0.dp)
    ) {
        Box(Modifier.fillMaxWidth().height(150.dp)) {
            FotoLugar(entrega, Modifier.fillMaxSize(), tamanoIcono = 44.dp)
            Pastilla(
                hora(entrega.fecha), AlusheInk, AlusheCream,
                Modifier.align(Alignment.TopStart).padding(10.dp)
            )
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .clip(ShapePill)
                    .background(AlusheGreen)
                    .bounceClickable { onMapa() }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Directions, null, tint = AlusheInk, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text("Cómo llegar", fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = AlusheInk)
            }
        }
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (entrega.tipoEntrega == TipoEntrega.DOMICILIO) {
                    Icon(Icons.Default.Home, null, tint = AlusheGreenDark, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    entrega.lugar, fontFamily = Montserrat, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp,
                    color = AlusheInk, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
            }
            FilaProducto(entrega)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AlusheButton("Entregada", onEntregada, Modifier.weight(1f))
                if (entrega.telefono.isNotBlank()) {
                    OutlinedButton(
                        onClick = onWhatsApp,
                        shape = ShapePill,
                        border = BorderStroke(1.dp, AlusheBorder),
                        modifier = Modifier.height(48.dp).bounce()
                    ) {
                        Icon(Icons.Default.Chat, null, tint = AlusheGreenDark, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Avisar", fontFamily = Montserrat, fontWeight = FontWeight.Bold, color = AlusheInk)
                    }
                }
            }
        }
    }
}

/** Producto con su foto, para quién es y cuánto se cobra */
@Composable
internal fun FilaProducto(entrega: EntregaEntity) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FotoProducto(entrega.fotoProducto, entrega.descripcion, 52.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                entrega.descripcion, fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                color = AlusheInk, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            val para = entrega.clienteNombre.takeIf { it.isNotBlank() }?.let { "$it · " }.orEmpty()
            Text(
                "${para}cobrar ${entrega.total.toMXN()}" + if (entrega.envio > 0) " (incluye ${entrega.envio.toMXN()} de envío)" else "",
                fontFamily = DmSans, fontSize = 12.sp, color = AlusheInkMid
            )
        }
    }
}

@Composable
private fun ParadaCompacta(
    entrega: EntregaEntity,
    atrasada: Boolean,
    onAbrir: () -> Unit,
    onMapa: (() -> Unit)?
) {
    val cerrada = !entrega.esPendiente
    Card(
        modifier = Modifier.fillMaxWidth().bounceClickable { onAbrir() },
        shape = ShapeCard,
        colors = CardDefaults.cardColors(containerColor = if (cerrada) AlusheWhite.copy(alpha = 0.6f) else AlusheWhite),
        border = if (entrega.tipoEntrega == TipoEntrega.DOMICILIO && !cerrada) BorderStroke(1.dp, AlusheGreen) else BorderStroke(1.dp, AlusheBorder),
        elevation = CardDefaults.cardElevation(0.dp)
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp))) {
                FotoLugar(entrega, Modifier.fillMaxSize(), tamanoIcono = 22.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${hora(entrega.fecha)} · ${entrega.lugar}",
                        fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                        color = if (cerrada) AlusheInkLight else AlusheInk,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                    )
                }
                Text(
                    "${entrega.descripcion} · ${entrega.total.toMXN()}",
                    fontFamily = DmSans, fontSize = 12.sp, color = AlusheInkLight,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                when {
                    entrega.estadoEntrega == EstadoEntrega.ENTREGADA -> Pastilla("Entregada", AlusheGreenSurface, AlusheGreenDark, Modifier.padding(top = 4.dp))
                    entrega.estadoEntrega == EstadoEntrega.CANCELADA -> Pastilla("Cancelada", AlusheRedSurface, AlusheRed, Modifier.padding(top = 4.dp))
                    atrasada -> Pastilla("Atrasada", AlusheRedSurface, AlusheRed, Modifier.padding(top = 4.dp))
                    entrega.quienEntrega.isNotBlank() -> Pastilla(entrega.quienEntrega, AlusheCreamDark, AlusheInkMid, Modifier.padding(top = 4.dp))
                }
            }
            FotoProducto(entrega.fotoProducto, entrega.descripcion, 40.dp)
            if (onMapa != null) {
                IconButton(onClick = onMapa, modifier = Modifier.bounce()) {
                    Icon(Icons.Default.Place, "Cómo llegar", tint = AlusheGreenDark)
                }
            }
        }
    }
}

@Composable
internal fun Pastilla(texto: String, fondo: Color, tinta: Color, modifier: Modifier = Modifier) {
    Text(
        texto,
        fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 11.sp, color = tinta,
        modifier = modifier.clip(ShapePill).background(fondo).padding(horizontal = 9.dp, vertical = 3.dp)
    )
}

// ── Fotos ─────────────────────────────────────────────────────────────────────

/** Foto del punto, o un ícono si es a domicilio o la foto no baja */
@Composable
internal fun FotoLugar(entrega: EntregaEntity, modifier: Modifier, tamanoIcono: Dp) {
    val icono: ImageVector = if (entrega.tipoEntrega == TipoEntrega.DOMICILIO) Icons.Default.Home else Icons.Default.Storefront
    Imagen(entrega.fotoLugar, entrega.lugar, icono, modifier, tamanoIcono,
        fondo = if (entrega.tipoEntrega == TipoEntrega.DOMICILIO) AlusheGreenSurface else AlusheCreamDark)
}

/** La foto del producto, igual que en Stock: si no hay, va su inicial */
@Composable
internal fun FotoProducto(url: String?, nombre: String, tamano: Dp) {
    Box(
        modifier = Modifier.size(tamano).clip(RoundedCornerShape(10.dp)).background(AlusheCreamDark),
        contentAlignment = Alignment.Center
    ) {
        Text(
            nombre.trim().firstOrNull()?.uppercase() ?: "A",
            fontFamily = PlayfairDisplay, fontWeight = FontWeight.Bold,
            fontSize = (tamano.value * 0.4f).sp, color = AlusheGreenDark
        )
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(url).crossfade(true).size(240).build(),
                contentDescription = nombre,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
        }
    }
}

@Composable
internal fun Imagen(url: String?, descripcion: String, icono: ImageVector, modifier: Modifier, tamanoIcono: Dp, fondo: Color) {
    Box(modifier.background(fondo), contentAlignment = Alignment.Center) {
        Icon(icono, null, tint = AlusheGreenDark.copy(alpha = 0.7f), modifier = Modifier.size(tamanoIcono))
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(url).crossfade(true).build(),
                contentDescription = descripcion,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
        }
    }
}

// ── Utilidades ────────────────────────────────────────────────────────────────

/** "6:00 pm", igual que escriben los puntos en la web */
internal fun hora(t: Long): String = SimpleDateFormat("h:mm a", Locale.US).format(Date(t)).lowercase()

private fun cuentaRegresiva(fecha: Long, ahora: Long): String {
    val min = ((fecha - ahora) / 60_000L).toInt()
    return when {
        min <= -1 -> "HACE ${tiempo(-min)}"
        min < 1 -> "AHORA"
        else -> "EN ${tiempo(min)}"
    }
}

private fun tiempo(min: Int): String =
    if (min < 60) "$min MIN" else if (min % 60 == 0) "${min / 60} H" else "${min / 60} H ${min % 60} MIN"

internal fun abrirMapa(context: Context, e: EntregaEntity) {
    runCatching { context.startActivity(AgendaRecordatorios.intentMapa(e)) }
}

/** Abre el chat del cliente con un aviso ya escrito */
internal fun abrirWhatsApp(context: Context, e: EntregaEntity) {
    val digitos = e.telefono.filter { it.isDigit() }
    if (digitos.isEmpty()) return
    val numero = if (digitos.length == 10) "52$digitos" else digitos
    val nombre = e.clienteNombre.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
    val texto = "Hola$nombre, te escribo de AlusheStore. Tu entrega queda a las ${hora(e.fecha)} en ${e.lugar} 🤍"
    val uri = Uri.parse("https://wa.me/$numero?text=" + Uri.encode(texto))
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
