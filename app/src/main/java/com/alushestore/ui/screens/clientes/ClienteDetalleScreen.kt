package com.alushestore.ui.screens.clientes

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alushestore.data.local.entities.AbonoEntity
import com.alushestore.data.local.entities.ApartadoConAbonos
import com.alushestore.data.local.entities.ClienteEntity
import com.alushestore.data.local.entities.EstadoApartado
import com.alushestore.data.local.entities.MetodoPago
import com.alushestore.data.local.entities.TipoApartado
import com.alushestore.data.repository.CartItem
import com.alushestore.domain.ProductoUnificado
import com.alushestore.ui.components.*
import com.alushestore.ui.theme.*
import com.alushestore.viewmodel.ClienteDetalleViewModel

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ClienteDetalleScreen(
    viewModel: ClienteDetalleViewModel,
    onBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val cliente = uiState.cliente

    LaunchedEffect(uiState.mensaje) {
        uiState.mensaje?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.mensajeMostrado()
        }
    }

    // Si el cliente ya no existe (p. ej. se eliminó), regresar
    LaunchedEffect(uiState.isLoading, cliente) {
        if (!uiState.isLoading && cliente == null) onBack()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = AlusheCream,
        topBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AlusheInk)
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack, modifier = Modifier.bounce()) {
                        Icon(Icons.Default.ArrowBack, "Regresar", tint = AlusheCream)
                    }
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(ShapePill)
                            .background(AlusheGreen.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            cliente?.nombre?.take(1)?.uppercase() ?: "",
                            fontFamily = Montserrat,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 16.sp,
                            color = AlusheGreen
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            cliente?.nombre ?: "",
                            fontFamily = Montserrat,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 16.sp,
                            color = AlusheCream,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!cliente?.telefono.isNullOrBlank()) {
                            Text(
                                cliente!!.telefono,
                                fontFamily = DmSans,
                                fontSize = 12.sp,
                                color = AlusheCream.copy(alpha = 0.65f)
                            )
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { viewModel.abrirAddApartadoSheet() },
                containerColor = AlusheGreen,
                contentColor = AlusheWhite,
                shape = ShapePill,
                modifier = Modifier
                    .bounce()
                    .shadow(8.dp, ShapePill, spotColor = AlusheGreen.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Add, null, modifier = Modifier.size(20.dp))
                    Text(
                        "Apartado / pedido",
                        fontFamily = Montserrat,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }
        }
    ) { paddingValues ->
        if (uiState.isLoading) {
            Box(Modifier.fillMaxSize().padding(paddingValues), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AlusheGreen)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(paddingValues),
                contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 120.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StatCard(
                            label = "Por cobrar",
                            valor = uiState.saldoPendiente.toMXN(),
                            modifier = Modifier.weight(1f),
                            esDestacada = true
                        )
                        StatCard(
                            label = "Pendientes",
                            valor = uiState.countPendientes.toString(),
                            modifier = Modifier.weight(1f),
                            accentColor = AlusheInk
                        )
                    }
                }

                if (!cliente?.notas.isNullOrBlank()) {
                    item {
                        Text(
                            cliente!!.notas,
                            fontFamily = DmSans,
                            fontSize = 13.sp,
                            color = AlusheInkMid,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                }

                if (uiState.apartados.isEmpty()) {
                    item {
                        EmptyState(
                            titulo = "Sin apartados ni pedidos",
                            subtitulo = "Toca el botón verde para anotar lo que este cliente aparta o pide",
                            emoji = "📦",
                            modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp)
                        )
                    }
                } else {
                    items(uiState.apartados, key = { it.apartado.id }) { item ->
                        Box(modifier = Modifier.animateItemPlacement()) {
                            ApartadoCard(
                                item = item,
                                onEdit = { viewModel.abrirEditApartadoSheet(item) },
                                onDelete = { viewModel.eliminarApartado(item.apartado.id) },
                                onEntregar = {
                                    // Con varias piezas siempre se elige qué se lleva
                                    if (item.estaLiquidado && !item.tienePiezas) {
                                        viewModel.confirmarEntrega(
                                            apartadoId = item.apartado.id,
                                            teniaSaldo = false,
                                            liquidarSaldo = false
                                        )
                                    } else {
                                        viewModel.abrirEntregarSheet(item)
                                    }
                                },
                                onCancelar = { viewModel.marcarCancelado(item.apartado) },
                                onReactivar = { viewModel.reactivar(item.apartado) },
                                onAbonar = { viewModel.abrirAbonarSheet(item) },
                                onEliminarAbono = { abono -> viewModel.eliminarAbono(abono) },
                                onVerComprobante = { viewModel.abrirComprobante(item) }
                            )
                        }
                    }
                }
            }
        }
    }

    ClienteDetalleModals(
        viewModel = viewModel,
        cliente = uiState.cliente
    )
}

// ── Modals ────────────────────────────────────────────────────────────────────

@Composable
private fun ClienteDetalleModals(
    viewModel: ClienteDetalleViewModel,
    cliente: ClienteEntity?
) {
    val showAddSheet by viewModel.showAddApartadoSheet.collectAsStateWithLifecycle()
    val apartadoEditando by viewModel.apartadoEditando.collectAsStateWithLifecycle()
    val apartadoParaAbonar by viewModel.apartadoParaAbonar.collectAsStateWithLifecycle()
    val apartadoParaEntregar by viewModel.apartadoParaEntregar.collectAsStateWithLifecycle()
    val apartadoParaComprobante by viewModel.apartadoParaComprobante.collectAsStateWithLifecycle()

    if (showAddSheet) {
        val catalogo by viewModel.productosCatalogo.collectAsStateWithLifecycle()
        ApartadoSheet(
            catalogo = catalogo,
            onDismiss = { viewModel.cerrarAddApartadoSheet() },
            onSaveNuevo = { descripcion, monto, anticipo, notas, tipo, vincularBase, metodo, piezas ->
                viewModel.agregarApartado(
                    descripcion = descripcion,
                    monto = monto,
                    anticipo = anticipo,
                    notas = notas,
                    tipo = tipo,
                    vincularBaseActiva = vincularBase,
                    metodoPago = metodo,
                    piezas = piezas
                )
                viewModel.cerrarAddApartadoSheet()
            }
        )
    }

    apartadoEditando?.let { itemEditando ->
        val catalogo by viewModel.productosCatalogo.collectAsStateWithLifecycle()
        ApartadoSheet(
            apartadoInicial = itemEditando,
            catalogo = catalogo,
            onDismiss = { viewModel.cerrarEditApartadoSheet() },
            onSaveEdicionPiezas = { carrito, monto, notas ->
                viewModel.editarPiezas(itemEditando.apartado.id, carrito, monto, notas)
                viewModel.cerrarEditApartadoSheet()
            },
            onSaveEdicion = { descripcion, monto, notas, tipo ->
                viewModel.editarApartado(
                    itemEditando.apartado.copy(
                        descripcion = descripcion,
                        monto = monto,
                        notas = notas,
                        tipo = tipo
                    )
                )
                viewModel.cerrarEditApartadoSheet()
            }
        )
    }

    apartadoParaAbonar?.let { apartadoConAbonos ->
        AbonarSheet(
            apartadoConAbonos = apartadoConAbonos,
            onDismiss = { viewModel.cerrarAbonarSheet() },
            onSave = { monto, nota, vincularBase, metodo ->
                viewModel.registrarAbono(
                    apartadoId = apartadoConAbonos.apartado.id,
                    monto = monto,
                    nota = nota,
                    vincularBaseActiva = vincularBase,
                    metodoPago = metodo
                )
                viewModel.cerrarAbonarSheet()
            }
        )
    }

    apartadoParaEntregar?.takeIf { it.tienePiezas }?.let { itemEntregar ->
        EntregarPiezasSheet(
            item = itemEntregar,
            onDismiss = { viewModel.cerrarEntregarSheet() },
            onConfirmar = { seleccion, cobrar, vincularBase, metodo ->
                viewModel.entregarPiezas(
                    apartadoId = itemEntregar.apartado.id,
                    seleccion = seleccion,
                    cobrar = cobrar,
                    vincularBaseActiva = vincularBase,
                    metodoPago = metodo
                )
                viewModel.cerrarEntregarSheet()
            }
        )
    }

    apartadoParaEntregar?.takeIf { !it.tienePiezas }?.let { itemEntregar ->
        EntregarApartadoSheet(
            apartadoConAbonos = itemEntregar,
            onDismiss = { viewModel.cerrarEntregarSheet() },
            onConfirmar = { liquidarSaldo, vincularBase, metodo ->
                viewModel.confirmarEntrega(
                    apartadoId = itemEntregar.apartado.id,
                    teniaSaldo = !itemEntregar.estaLiquidado,
                    liquidarSaldo = liquidarSaldo,
                    vincularBaseActiva = vincularBase,
                    metodoPago = metodo
                )
                viewModel.cerrarEntregarSheet()
            }
        )
    }

    if (apartadoParaComprobante != null && cliente != null) {
        ComprobanteDialog(
            cliente = cliente,
            item = apartadoParaComprobante!!,
            onDismiss = { viewModel.cerrarComprobante() }
        )
    }
}

// ── ApartadoCard ──────────────────────────────────────────────────────────────

@Composable
private fun ApartadoCard(
    item: ApartadoConAbonos,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onEntregar: () -> Unit,
    onCancelar: () -> Unit,
    onReactivar: () -> Unit,
    onAbonar: () -> Unit,
    onEliminarAbono: (AbonoEntity) -> Unit,
    onVerComprobante: () -> Unit
) {
    val apartado = item.apartado
    val abonos = item.abonos
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showCancelDialog by remember { mutableStateOf(false) }
    var showEntregarLiquidadoDialog by remember { mutableStateOf(false) }
    var abonoAEliminar by remember { mutableStateOf<AbonoEntity?>(null) }
    var expandedAbonos by remember { mutableStateOf(false) }
    val pendiente = apartado.estado == EstadoApartado.PENDIENTE
    val tienePiezaReservada = apartado.productoId != null || apartado.productoRemotoId != null || item.tienePiezas

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .bounce()
            .shadow(3.dp, ShapeCardLg, ambientColor = Color(0x08000000), spotColor = Color(0x08000000))
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (pendiente) AlusheWhite else AlusheWhite.copy(alpha = 0.7f)
            ),
            shape = ShapeCardLg,
            elevation = CardDefaults.cardElevation(0.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, AlusheBorder)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {

                // Badges + fecha
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Pill(
                        text = if (apartado.tipo == TipoApartado.PEDIDO) "Pedido" else "Apartado",
                        background = AlusheCreamDark,
                        color = AlusheInkMid
                    )
                    when (apartado.estado) {
                        EstadoApartado.PENDIENTE -> {
                            if (item.entregaParcial) {
                                Pill("Parcial", Color(0xFFFAEEDA), Color(0xFF633806))
                            } else if (item.estaLiquidado) {
                                Pill("Liquidado", AlusheGreenSurface, AlusheGreenDark)
                            } else {
                                Pill("Pendiente", AlusheGreenSurface, AlusheGreenDark)
                            }
                        }
                        EstadoApartado.ENTREGADO -> Pill("Entregado", AlusheInk, AlusheCream)
                        EstadoApartado.CANCELADO -> Pill("Cancelado", AlusheRedSurface, AlusheRed)
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        apartado.fecha.toFechaCorta(),
                        fontFamily = DmSans,
                        fontSize = 11.sp,
                        color = AlusheInkLight
                    )
                }

                if (item.tienePiezas) {
                    // Varias piezas: cada una con su foto y lo que ya se llevó
                    Text(
                        "${item.piezas.sumOf { it.cantidad }} piezas",
                        fontFamily = Montserrat,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = AlusheInk
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        item.piezas.forEach { pieza ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                com.alushestore.ui.screens.agenda.FotoProducto(pieza.fotoUrl, pieza.nombre, 32.dp)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (pieza.cantidad > 1) "${pieza.nombre} ×${pieza.cantidad}" else pieza.nombre,
                                    fontFamily = DmSans, fontSize = 13.sp, color = AlusheInk,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                val (etiqueta, color) = when {
                                    pieza.pendientes == 0 -> "✓ entregada" to AlusheGreenDark
                                    pieza.entregadas > 0 -> "${pieza.entregadas} de ${pieza.cantidad}" to Color(0xFF854F0B)
                                    apartado.estado == EstadoApartado.PENDIENTE -> "pendiente" to AlusheInkLight
                                    else -> "" to AlusheInkLight
                                }
                                if (etiqueta.isNotEmpty()) {
                                    Text(etiqueta, fontFamily = Montserrat, fontWeight = FontWeight.SemiBold,
                                        fontSize = 11.sp, color = color)
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        apartado.descripcion,
                        fontFamily = Montserrat,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = AlusheInk
                    )
                }

                if (apartado.notas.isNotBlank()) {
                    Text(
                        apartado.notas,
                        fontFamily = DmSans,
                        fontSize = 12.sp,
                        color = AlusheInkMid
                    )
                }

                // Montos siempre sincronizados con ApartadoConAbonos
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Monto("Total", apartado.monto.toMXN(), AlusheInk, Modifier.weight(1f))
                    Monto(
                        "Abonado",
                        item.totalAbonado.toMXN(),
                        AlusheInkMid,
                        Modifier.weight(1f)
                    )
                    Monto(
                        "Resta",
                        if (pendiente) item.saldoRestante.toMXN() else "—",
                        if (pendiente) (if (item.estaLiquidado) AlusheGreenDark else AlusheRed) else AlusheInkLight,
                        Modifier.weight(1f)
                    )
                }

                // ── Historial de Abonos y Acción Rápida de Abonar ──
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier
                            .clip(ShapePill)
                            .clickable { expandedAbonos = !expandedAbonos }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            if (expandedAbonos) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (expandedAbonos) "Ocultar abonos" else "Ver abonos",
                            modifier = Modifier.size(16.dp),
                            tint = AlusheInkMid
                        )
                        Text(
                            "Abonos (${abonos.size})",
                            fontFamily = Montserrat,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = AlusheInkMid
                        )
                    }

                    if (pendiente && !item.estaLiquidado) {
                        Box(
                            modifier = Modifier
                                .clip(ShapePill)
                                .background(AlusheGreenSurface)
                                .bounceClickable { onAbonar() }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Default.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp),
                                    tint = AlusheGreenDark
                                )
                                Text(
                                    "Registrar abono",
                                    fontFamily = Montserrat,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    color = AlusheGreenDark
                                )
                            }
                        }
                    }
                }

                // Desplegable de abonos con animación fluida
                AnimatedVisibility(
                    visible = expandedAbonos,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ShapeCard)
                            .background(AlusheCream.copy(alpha = 0.6f))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (abonos.isEmpty()) {
                            Text(
                                "No hay abonos registrados para este apartado.",
                                fontFamily = DmSans,
                                fontSize = 12.sp,
                                color = AlusheInkLight,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                            )
                        } else {
                            abonos.forEach { abono ->
                                key(abono.id) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(ShapeCard)
                                            .background(AlusheWhite)
                                            .border(0.5.dp, AlusheBorder, ShapeCard)
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    abono.fecha.toFechaCorta(),
                                                    fontFamily = DmSans,
                                                    fontSize = 11.sp,
                                                    color = AlusheInkLight
                                                )
                                                if (abono.baseId != null) {
                                                    Text(
                                                        "· En caja",
                                                        fontFamily = Montserrat,
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = 10.sp,
                                                        color = AlusheGreenDark
                                                    )
                                                }
                                            }
                                            if (abono.nota.isNotBlank()) {
                                                Text(
                                                    abono.nota,
                                                    fontFamily = DmSans,
                                                    fontSize = 12.sp,
                                                    color = AlusheInkMid
                                                )
                                            }
                                        }
                                        Text(
                                            "+ ${abono.monto.toMXN()}",
                                            fontFamily = Montserrat,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            color = AlusheGreenDark
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        IconButton(
                                            onClick = { abonoAEliminar = abono },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Close,
                                                contentDescription = "Eliminar abono",
                                                tint = AlusheRed.copy(alpha = 0.55f),
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Acciones
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (pendiente) {
                        TextButton(
                            onClick = {
                                if (item.estaLiquidado && !item.tienePiezas) {
                                    showEntregarLiquidadoDialog = true
                                } else {
                                    onEntregar()
                                }
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = AlusheGreenDark)
                        ) {
                            Icon(Icons.Default.CheckCircle, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (item.tienePiezas) "Entregar…" else "Entregado",
                                fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 13.sp
                            )
                        }
                        TextButton(
                            onClick = { showCancelDialog = true },
                            colors = ButtonDefaults.textButtonColors(contentColor = AlusheInkLight)
                        ) {
                            Text("Cancelar", fontFamily = Montserrat, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                    } else {
                        TextButton(
                            onClick = onReactivar,
                            colors = ButtonDefaults.textButtonColors(contentColor = AlusheInkMid)
                        ) {
                            Icon(Icons.Default.Restore, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Reactivar", fontFamily = Montserrat, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onVerComprobante, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Default.ReceiptLong,
                            contentDescription = "Comprobante",
                            tint = AlusheGreenDark,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(onClick = onEdit, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.Edit, "Editar", tint = AlusheInkMid, modifier = Modifier.size(17.dp))
                    }
                    IconButton(onClick = { showDeleteDialog = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.Delete, "Eliminar", tint = AlusheRed.copy(alpha = 0.55f), modifier = Modifier.size(17.dp))
                    }
                }
            }
        }
    }

    if (showEntregarLiquidadoDialog) {
        AlertDialog(
            onDismissRequest = { showEntregarLiquidadoDialog = false },
            containerColor = AlusheWhite,
            title = { Text("¿Marcar como entregado?", fontFamily = Montserrat, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "\"${apartado.descripcion}\" ya está liquidado (${apartado.monto.toMXN()}). Se marcará como entregado.",
                    fontFamily = DmSans
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { showEntregarLiquidadoDialog = false; onEntregar() },
                    colors = ButtonDefaults.textButtonColors(contentColor = AlusheGreenDark)
                ) { Text("Confirmar entrega", fontFamily = Montserrat, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showEntregarLiquidadoDialog = false }) {
                    Text("Volver", fontFamily = Montserrat, color = AlusheInkMid)
                }
            }
        )
    }

    if (showCancelDialog) {
        val etiqueta = if (apartado.tipo == TipoApartado.PEDIDO) "pedido" else "apartado"
        val detalleStock = when {
            item.tienePiezas -> " Las piezas que no se ha llevado volverán a estar disponibles."
            tienePiezaReservada -> " La pieza reservada volverá a estar disponible."
            else -> ""
        }
        val detalleAbonos = if (abonos.any { it.baseId != null }) {
            "\n\nSi reembolsaste algún abono en efectivo, puedes quitarlo desde la lista de Abonos para descontarlo de la base abierta."
        } else ""
        AlertDialog(
            onDismissRequest = { showCancelDialog = false },
            containerColor = AlusheWhite,
            title = { Text("¿Cancelar $etiqueta?", fontFamily = Montserrat, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "\"${apartado.descripcion}\" pasará a cancelado y dejará de sumar en Por cobrar.$detalleStock$detalleAbonos",
                    fontFamily = DmSans
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { showCancelDialog = false; onCancelar() },
                    colors = ButtonDefaults.textButtonColors(contentColor = AlusheRed)
                ) { Text("Sí, cancelar", fontFamily = Montserrat, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showCancelDialog = false }) {
                    Text("Volver", fontFamily = Montserrat, color = AlusheInkMid)
                }
            }
        )
    }

    if (showDeleteDialog) {
        val avisoBase = if (abonos.any { it.baseId != null }) {
            " Los abonos registrados en la base abierta actual también se revertirán."
        } else ""
        val avisoStock = if (pendiente && tienePiezaReservada) {
            if (item.tienePiezas) " Las piezas que no se ha llevado volverán al stock disponible."
            else " La pieza reservada volverá al stock disponible."
        } else ""
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            containerColor = AlusheWhite,
            title = { Text("¿Eliminar registro?", fontFamily = Montserrat, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Se eliminará \"${apartado.descripcion}\" por ${apartado.monto.toMXN()}.$avisoStock$avisoBase Esta acción no se puede deshacer.",
                    fontFamily = DmSans
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { showDeleteDialog = false; onDelete() },
                    colors = ButtonDefaults.textButtonColors(contentColor = AlusheRed)
                ) { Text("Eliminar", fontFamily = Montserrat, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Cancelar", fontFamily = Montserrat, color = AlusheInkMid)
                }
            }
        )
    }

    abonoAEliminar?.let { abono ->
        val avisoCaja = if (abono.baseId != null) {
            " Si la base donde se cobró sigue abierta, también se descontará de la caja."
        } else ""
        AlertDialog(
            onDismissRequest = { abonoAEliminar = null },
            containerColor = AlusheWhite,
            title = { Text("¿Eliminar abono?", fontFamily = Montserrat, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Se eliminará el abono de ${abono.monto.toMXN()} (${abono.fecha.toFechaCorta()}). El saldo pendiente aumentará.$avisoCaja",
                    fontFamily = DmSans
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        abonoAEliminar = null
                        onEliminarAbono(abono)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = AlusheRed)
                ) { Text("Eliminar abono", fontFamily = Montserrat, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { abonoAEliminar = null }) {
                    Text("Cancelar", fontFamily = Montserrat, color = AlusheInkMid)
                }
            }
        )
    }
}

@Composable
private fun Pill(text: String, background: Color, color: Color) {
    Box(
        modifier = Modifier
            .clip(ShapePill)
            .background(background)
            .padding(horizontal = 9.dp, vertical = 3.dp)
    ) {
        Text(
            text.uppercase(),
            fontFamily = Montserrat,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 9.sp,
            letterSpacing = 0.6.sp,
            color = color
        )
    }
}

@Composable
private fun Monto(label: String, valor: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            label.uppercase(),
            fontFamily = Montserrat,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 9.sp,
            letterSpacing = 0.8.sp,
            color = AlusheInkLight
        )
        Text(
            valor,
            fontFamily = Montserrat,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 14.sp,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// ── ApartadoSheet (agregar / editar) ──────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ApartadoSheet(
    apartadoInicial: ApartadoConAbonos? = null,
    /** Catálogo para apartar una pieza concreta. Vacío al editar. */
    catalogo: List<ProductoUnificado> = emptyList(),
    onDismiss: () -> Unit,
    onSaveEdicion: (descripcion: String, monto: Double, notas: String, tipo: TipoApartado) -> Unit = { _, _, _, _ -> },
    /** Al editar un apartado con productos: cómo queda el carrito y el total */
    onSaveEdicionPiezas: (carrito: List<CartItem>, monto: Double, notas: String) -> Unit = { _, _, _ -> },
    onSaveNuevo: ((
        descripcion: String,
        monto: Double,
        anticipo: Double,
        notas: String,
        tipo: TipoApartado,
        vincularBaseActiva: Boolean,
        metodoPago: MetodoPago,
        piezas: List<CartItem>
    ) -> Unit)? = null
) {
    val esEdicion = apartadoInicial != null
    val entidad = apartadoInicial?.apartado
    val abonadoActual = apartadoInicial?.totalAbonado ?: 0.0
    val tienePiezaReservada = entidad?.productoId != null || entidad?.productoRemotoId != null ||
        apartadoInicial?.tienePiezas == true

    var tipo by remember { mutableStateOf(entidad?.tipo ?: TipoApartado.APARTADO) }
    var descripcion by remember { mutableStateOf(entidad?.descripcion ?: "") }
    var monto by remember { mutableStateOf(entidad?.monto?.toInputText() ?: "") }
    // Editar piezas: apartados pendientes con productos (de varias piezas o
    // viejos de una sola, que al guardar pasan al formato de varias)
    val legadoConProducto = entidad?.productoId != null || entidad?.productoRemotoId != null
    val editaPiezas = esEdicion && entidad?.estado == EstadoApartado.PENDIENTE &&
        entidad.tipo == TipoApartado.APARTADO &&
        (apartadoInicial?.tienePiezas == true || legadoConProducto)

    /** Las piezas con que abre la edición, como estaban guardadas */
    val piezasIniciales = remember {
        when {
            !editaPiezas -> emptyList()
            apartadoInicial?.tienePiezas == true -> apartadoInicial.piezas
            else -> listOf(
                com.alushestore.data.local.entities.ApartadoPiezaEntity(
                    apartadoId = entidad!!.id,
                    productoId = entidad.productoId,
                    productoRemotoId = entidad.productoRemotoId,
                    nombre = entidad.descripcion,
                    cantidad = 1,
                    precioUnitario = entidad.monto,
                    costoUnitario = entidad.costoUnitario ?: 0.0
                )
            )
        }
    }
    fun productoDe(p: com.alushestore.data.local.entities.ApartadoPiezaEntity) = ProductoUnificado(
        idLocal = p.productoId,
        idRemoto = p.productoRemotoId,
        nombre = p.nombre,
        costo = p.costoUnitario,
        precio = p.precioUnitario,
        origen = if (p.productoId != null) com.alushestore.domain.OrigenProducto.LOCAL else com.alushestore.domain.OrigenProducto.WEB,
        urlImagen = p.fotoUrl
    )
    /** Ya reservadas para este apartado: se pueden volver a usar al editar */
    val reservadas = remember { piezasIniciales.associate { productoDe(it).clave to it.pendientes } }
    /** Lo que el cliente ya se llevó no se puede quitar */
    val minimas = remember { piezasIniciales.associate { productoDe(it).clave to it.entregadas } }

    // Carrito del apartado, igual que el del POS
    var carrito by remember {
        mutableStateOf(piezasIniciales.map { CartItem(productoDe(it), it.cantidad, it.precioUnitario) })
    }
    /** null = el total sigue a la suma de las piezas; texto = lo ajustó a mano */
    var totalManual by remember { mutableStateOf<String?>(null) }
    var buscarProducto by remember { mutableStateOf("") }
    val subtotalCarrito = carrito.sumOf { it.subtotal }
    val piezasEnCarrito = carrito.sumOf { it.cantidad }
    // Al editar se conserva el descuento que ya tenía
    val descuentoInicial = remember {
        if (editaPiezas) piezasIniciales.sumOf { it.subtotal } - (entidad?.monto ?: 0.0) else 0.0
    }
    val totalSugerido = (subtotalCarrito - descuentoInicial).coerceAtLeast(0.0)

    /** Piezas libres en el catálogo ahora (lo de la lista puede venir de una copia) */
    fun disponiblesDe(p: ProductoUnificado): Int =
        (catalogo.firstOrNull { it.clave == p.clave }?.stockDisponible ?: p.stockDisponible).coerceAtLeast(0)
    fun maximoDe(p: ProductoUnificado): Int = disponiblesDe(p) + (reservadas[p.clave] ?: 0)

    fun cambiarCantidad(p: ProductoUnificado, delta: Int) {
        val idx = carrito.indexOfFirst { it.producto.clave == p.clave }
        val actual = if (idx >= 0) carrito[idx].cantidad else 0
        val minimo = minimas[p.clave] ?: 0
        val nueva = (actual + delta).coerceIn(minimo, maximoDe(p).coerceAtLeast(minimo))
        if (delta > 0 && nueva > actual) com.alushestore.audio.Sonidos.reproducir(com.alushestore.audio.Sonido.AGREGAR)
        carrito = when {
            nueva == 0 -> carrito.filterNot { it.producto.clave == p.clave }
            idx >= 0 -> carrito.toMutableList().also { it[idx] = it[idx].copy(cantidad = nueva) }
            else -> carrito + CartItem(p, nueva)
        }
    }
    var anticipo by remember { mutableStateOf("") }
    var metodoPagoAnticipo by remember { mutableStateOf(MetodoPago.EFECTIVO) }
    var vincularBaseAnticipo by remember { mutableStateOf(true) }
    var notas by remember { mutableStateOf(entidad?.notas ?: "") }
    var errorDescripcion by remember { mutableStateOf(false) }
    var errorMontoMensaje by remember { mutableStateOf<String?>(null) }
    var errorAnticipo by remember { mutableStateOf(false) }

    val anticipoPositivo = !esEdicion && (anticipo.toMontoOrNull() ?: 0.0) > 0.0

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val fieldColors = OutlinedTextFieldDefaults.colors(
        unfocusedContainerColor = AlusheWhite,
        focusedContainerColor = AlusheWhite,
        focusedBorderColor = AlusheGreen,
        focusedLabelColor = AlusheGreen,
        cursorColor = AlusheGreen
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AlusheCream,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 14.dp, bottom = 4.dp)
                    .size(width = 40.dp, height = 4.dp)
                    .clip(ShapePill)
                    .background(AlusheBorder)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .padding(bottom = 36.dp)
                .imePadding()
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .height(28.dp)
                        .clip(ShapePill)
                        .background(AlusheGreen)
                )
                Text(
                    if (esEdicion) "Editar registro" else "Nuevo registro",
                    fontFamily = PlayfairDisplay,
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp,
                    color = AlusheInk
                )
            }

            if (tienePiezaReservada) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ShapeCard)
                        .background(AlusheGreenSurface)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Inventory2, contentDescription = null, tint = AlusheGreenDark, modifier = Modifier.size(16.dp))
                    Text(
                        if (apartadoInicial?.tienePiezas == true) "Apartado con piezas reservadas del catálogo"
                        else "Apartado con pieza reservada del catálogo",
                        fontFamily = DmSans,
                        fontSize = 12.sp,
                        color = AlusheGreenDark
                    )
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TipoApartado.values().forEach { opcion ->
                        FilterChip(
                            selected = tipo == opcion,
                            onClick = {
                                tipo = opcion
                                // Un pedido es algo que aún no está en stock: no lleva piezas
                                if (opcion == TipoApartado.PEDIDO) { carrito = emptyList(); totalManual = null }
                            },
                            label = {
                                Text(
                                    if (opcion == TipoApartado.PEDIDO) "Pedido" else "Apartado",
                                    fontFamily = Montserrat,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                            },
                            shape = ShapePill,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AlusheGreen,
                                selectedLabelColor = AlusheWhite
                            )
                        )
                    }
                }
            }

            // Apartado nuevo: se arma como el carrito del POS. Elegir del
            // catálogo reserva las piezas de verdad; si no se elige nada, se
            // puede seguir escribiendo a mano como antes.
            if ((!esEdicion || editaPiezas) && tipo == TipoApartado.APARTADO && (catalogo.isNotEmpty() || carrito.isNotEmpty())) {
                OutlinedTextField(
                    value = buscarProducto,
                    onValueChange = { buscarProducto = it },
                    label = { Text("Buscar producto", fontFamily = Montserrat,
                        fontWeight = FontWeight.SemiBold, fontSize = 12.sp) },
                    placeholder = { Text("Nombre o SKU", fontFamily = DmSans) },
                    leadingIcon = { Icon(Icons.Default.Search, null, tint = AlusheInkLight) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = ShapeCard,
                    colors = fieldColors
                )

                val qNorm = ProductoUnificado.normalizar(buscarProducto)
                val qRaw = buscarProducto.trim().lowercase()
                if (qRaw.length >= 2) {
                    val encontrados = catalogo.filter { p ->
                        (qNorm.isNotBlank() && ProductoUnificado.normalizar(p.nombre).contains(qNorm)) ||
                            p.nombre.lowercase().contains(qRaw) ||
                            (p.sku?.lowercase()?.contains(qRaw) == true)
                    }.sortedByDescending { it.stockDisponible > 0 }.take(8)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        encontrados.forEach { p ->
                            FilaPiezaCarrito(
                                producto = p,
                                cantidad = carrito.find { it.producto.clave == p.clave }?.cantidad ?: 0,
                                disponibles = disponiblesDe(p),
                                maximo = maximoDe(p),
                                minimo = minimas[p.clave] ?: 0,
                                onMas = { cambiarCantidad(p, +1) },
                                onMenos = { cambiarCantidad(p, -1) }
                            )
                        }
                        if (encontrados.isEmpty()) {
                            Text(
                                "Nada con ese nombre o SKU. Puedes escribirlo a mano abajo.",
                                fontFamily = DmSans, fontSize = 11.sp, color = AlusheInkLight
                            )
                        }
                    }
                }

                // Lo que ya va en el apartado (al buscar ya se ve arriba, no se repite)
                if (carrito.isNotEmpty() && buscarProducto.trim().length < 2) {
                    Text(
                        "EN EL APARTADO",
                        fontFamily = Montserrat, fontWeight = FontWeight.ExtraBold,
                        fontSize = 10.sp, letterSpacing = 1.sp, color = AlusheInkLight
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        carrito.forEach { item ->
                            FilaPiezaCarrito(
                                producto = item.producto,
                                cantidad = item.cantidad,
                                disponibles = disponiblesDe(item.producto),
                                maximo = maximoDe(item.producto),
                                minimo = minimas[item.producto.clave] ?: 0,
                                onMas = { cambiarCantidad(item.producto, +1) },
                                onMenos = { cambiarCantidad(item.producto, -1) }
                            )
                        }
                    }
                }
            }

            // Con piezas en el carrito la descripción se arma sola
            if ((esEdicion && !editaPiezas) || (!esEdicion && carrito.isEmpty())) {
                OutlinedTextField(
                    value = descripcion,
                    onValueChange = { descripcion = it; errorDescripcion = false },
                    label = { Text("Qué aparta / pidió *", fontFamily = Montserrat,
                        fontWeight = FontWeight.SemiBold, fontSize = 12.sp) },
                    placeholder = { Text("Ej: Bolsa negra, 2 blusas talla M", fontFamily = DmSans) },
                    modifier = Modifier.fillMaxWidth(),
                    isError = errorDescripcion,
                    supportingText = if (errorDescripcion) {
                        { Text("Escribe qué es", fontFamily = DmSans) }
                    } else null,
                    shape = ShapeCard,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    colors = fieldColors
                )
            }

            if (editaPiezas) {
                ResumenCarritoApartado(
                    piezas = piezasEnCarrito,
                    subtotal = subtotalCarrito,
                    total = totalManual ?: totalSugerido.toInputText(),
                    onTotal = { totalManual = it; errorMontoMensaje = null },
                    anticipo = "",
                    onAnticipo = {},
                    errorTotal = errorMontoMensaje,
                    errorAnticipo = false,
                    abonado = abonadoActual
                )
            } else if (esEdicion) {
                OutlinedTextField(
                    value = monto,
                    onValueChange = { monto = it; errorMontoMensaje = null },
                    label = { Text("Total (MXN) *", fontFamily = Montserrat,
                        fontWeight = FontWeight.SemiBold, fontSize = 12.sp) },
                    placeholder = { Text("0.00", fontFamily = DmSans) },
                    modifier = Modifier.fillMaxWidth(),
                    isError = errorMontoMensaje != null,
                    supportingText = errorMontoMensaje?.let { msg ->
                        { Text(msg, fontFamily = DmSans) }
                    },
                    singleLine = true,
                    shape = ShapeCard,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = fieldColors
                )

                // Los pagos se administran desde Abonos para que nunca se descuadren de la caja
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = AlusheWhite),
                    shape = ShapeCard,
                    border = androidx.compose.foundation.BorderStroke(1.dp, AlusheBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Abonado registrado",
                                fontFamily = Montserrat,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = AlusheInk
                            )
                            Text(
                                "Para agregar o quitar pagos usa Abonos en la tarjeta",
                                fontFamily = DmSans,
                                fontSize = 11.sp,
                                color = AlusheInkLight
                            )
                        }
                        Text(
                            abonadoActual.toMXN(),
                            fontFamily = Montserrat,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            color = AlusheGreenDark
                        )
                    }
                }
            } else if (carrito.isNotEmpty()) {
                ResumenCarritoApartado(
                    piezas = piezasEnCarrito,
                    subtotal = subtotalCarrito,
                    total = totalManual ?: subtotalCarrito.toInputText(),
                    onTotal = { totalManual = it; errorMontoMensaje = null; errorAnticipo = false },
                    anticipo = anticipo,
                    onAnticipo = { anticipo = it; errorAnticipo = false },
                    errorTotal = errorMontoMensaje,
                    errorAnticipo = errorAnticipo
                )
                AnimatedVisibility(
                    visible = anticipoPositivo,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetodoPagoSelector(
                            seleccionado = metodoPagoAnticipo,
                            onSeleccionar = { metodoPagoAnticipo = it }
                        )
                        SwitchBaseActivaCard(
                            titulo = "Ingresar anticipo en base activa",
                            subtitulo = "Suma el anticipo como venta en la base abierta actual",
                            checked = vincularBaseAnticipo,
                            onCheckedChange = { vincularBaseAnticipo = it }
                        )
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = monto,
                        onValueChange = { monto = it; errorMontoMensaje = null; errorAnticipo = false },
                        label = { Text("Total (MXN) *", fontFamily = Montserrat,
                            fontWeight = FontWeight.SemiBold, fontSize = 12.sp) },
                        placeholder = { Text("0.00", fontFamily = DmSans) },
                        modifier = Modifier.weight(1f),
                        isError = errorMontoMensaje != null,
                        supportingText = errorMontoMensaje?.let { msg ->
                            { Text(msg, fontFamily = DmSans) }
                        },
                        singleLine = true,
                        shape = ShapeCard,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        colors = fieldColors
                    )
                    OutlinedTextField(
                        value = anticipo,
                        onValueChange = { anticipo = it; errorAnticipo = false },
                        label = { Text("Anticipo", fontFamily = Montserrat,
                            fontWeight = FontWeight.SemiBold, fontSize = 12.sp) },
                        placeholder = { Text("0.00", fontFamily = DmSans) },
                        modifier = Modifier.weight(1f),
                        isError = errorAnticipo,
                        supportingText = if (errorAnticipo) {
                            { Text("No puede pasar del total", fontFamily = DmSans) }
                        } else null,
                        singleLine = true,
                        shape = ShapeCard,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        colors = fieldColors
                    )
                }

                // Cuando hay anticipo inicial > 0, pedir método de pago y opción de ingresar a base activa
                AnimatedVisibility(
                    visible = anticipoPositivo,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetodoPagoSelector(
                            seleccionado = metodoPagoAnticipo,
                            onSeleccionar = { metodoPagoAnticipo = it }
                        )
                        SwitchBaseActivaCard(
                            titulo = "Ingresar anticipo en base activa",
                            subtitulo = "Suma el anticipo como venta en la base abierta actual",
                            checked = vincularBaseAnticipo,
                            onCheckedChange = { vincularBaseAnticipo = it }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = notas,
                onValueChange = { notas = it },
                label = { Text("Notas (opcional)", fontFamily = Montserrat,
                    fontWeight = FontWeight.SemiBold, fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 2,
                shape = ShapeCard,
                colors = fieldColors
            )

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AlusheButton(
                    text = "Cancelar",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    variante = ButtonVariante.OUTLINE
                )
                AlusheButton(
                    text = when {
                        esEdicion -> "Guardar"
                        carrito.isNotEmpty() -> "Apartar"
                        else -> "Agregar"
                    },
                    onClick = {
                        val conPiezas = (!esEdicion && carrito.isNotEmpty()) || editaPiezas
                        val montoD = when {
                            editaPiezas -> totalManual?.toMontoOrNull() ?: totalSugerido
                            conPiezas -> totalManual?.toMontoOrNull() ?: subtotalCarrito
                            else -> monto.toMontoOrNull()
                        }
                        errorDescripcion = !conPiezas && descripcion.isBlank()
                        errorMontoMensaje = when {
                            editaPiezas && carrito.isEmpty() -> "Debe quedar al menos una pieza (o elimina el apartado)"
                            montoD == null || montoD <= 0.0 -> "Monto inválido"
                            esEdicion && montoD + 0.001 < abonadoActual ->
                                "Menor a lo abonado (${abonadoActual.toMXN()})"
                            else -> null
                        }

                        if (editaPiezas) {
                            if (errorMontoMensaje == null) onSaveEdicionPiezas(carrito, montoD!!, notas.trim())
                        } else if (esEdicion) {
                            if (!errorDescripcion && errorMontoMensaje == null) {
                                onSaveEdicion(descripcion.trim(), montoD!!, notas.trim(), tipo)
                            }
                        } else {
                            val anticipoD = if (anticipo.isBlank()) 0.0 else anticipo.toMontoOrNull()
                            errorAnticipo = anticipoD == null || anticipoD < 0.0 ||
                                (montoD != null && anticipoD > montoD + 0.001)
                            if (!errorDescripcion && errorMontoMensaje == null && !errorAnticipo) {
                                onSaveNuevo?.invoke(
                                    descripcion.trim(),
                                    montoD!!,
                                    anticipoD!!,
                                    notas.trim(),
                                    tipo,
                                    vincularBaseAnticipo,
                                    metodoPagoAnticipo,
                                    if (conPiezas) carrito else emptyList()
                                )
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    variante = ButtonVariante.VERDE
                )
            }
        }
    }
}

// ── Carrito del apartado ──────────────────────────────────────────────────────

/** Una pieza con su foto, precio, disponibles y el − n + del POS */
@Composable
private fun FilaPiezaCarrito(
    producto: ProductoUnificado,
    cantidad: Int,
    /** Libres ahora en el catálogo */
    disponibles: Int = producto.stockDisponible,
    /** Tope: libres más las que ya tenía reservadas este apartado */
    maximo: Int = producto.stockDisponible,
    /** Las que el cliente ya se llevó: no se pueden quitar */
    minimo: Int = 0,
    onMas: () -> Unit,
    onMenos: () -> Unit
) {
    val sinStock = maximo <= 0
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ShapeCard)
            .background(if (cantidad > 0) AlusheGreenSurface else AlusheWhite)
            .border(if (cantidad > 0) 1.5.dp else 1.dp, if (cantidad > 0) AlusheGreen else AlusheBorder, ShapeCard)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        com.alushestore.ui.screens.agenda.FotoProducto(producto.urlImagen, producto.nombre, 40.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                producto.nombre,
                fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                color = AlusheInk, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                "${producto.precio.toMXN()} · $disponibles disp" + if (minimo > 0) " · $minimo entregada(s)" else "",
                fontFamily = DmSans, fontSize = 11.sp,
                color = if (sinStock) AlusheRed else AlusheInkMid
            )
        }
        if (cantidad == 0) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(ShapePill)
                    .background(if (sinStock) AlusheBorder else AlusheGreen)
                    .then(if (sinStock) Modifier else Modifier.bounceClickable { onMas() }),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Add, "Agregar", tint = if (sinStock) AlusheInkLight else AlusheInk, modifier = Modifier.size(18.dp))
            }
        } else {
            Row(
                modifier = Modifier.clip(ShapePill).background(AlusheWhite).border(1.dp, AlusheBorder, ShapePill),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onMenos, enabled = cantidad > minimo, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Remove, "Quitar una", tint = if (cantidad > minimo) AlusheGreenDark else AlusheInkLight, modifier = Modifier.size(16.dp))
                }
                Text("$cantidad", fontFamily = Montserrat, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = AlusheInk)
                IconButton(
                    onClick = onMas,
                    enabled = cantidad < maximo,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        Icons.Default.Add, "Agregar una",
                        tint = if (cantidad < maximo) AlusheGreenDark else AlusheInkLight,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

/** La barra oscura del POS: piezas, total (editable para descuento) y anticipo */
@Composable
private fun ResumenCarritoApartado(
    piezas: Int,
    subtotal: Double,
    total: String,
    onTotal: (String) -> Unit,
    anticipo: String,
    onAnticipo: (String) -> Unit,
    errorTotal: String?,
    errorAnticipo: Boolean,
    /** Al editar: lo ya abonado, en lugar del campo de anticipo */
    abonado: Double? = null
) {
    val totalD = total.toMontoOrNull()
    val descuento = totalD?.let { subtotal - it }?.takeIf { it > 0.009 }
    val coloresOscuros = OutlinedTextFieldDefaults.colors(
        focusedTextColor = AlusheCream,
        unfocusedTextColor = AlusheCream,
        focusedContainerColor = AlusheInk,
        unfocusedContainerColor = AlusheInk,
        focusedBorderColor = AlusheGreen,
        unfocusedBorderColor = AlusheCream.copy(alpha = 0.3f),
        focusedLabelColor = AlusheGreen,
        unfocusedLabelColor = AlusheCream.copy(alpha = 0.7f),
        cursorColor = AlusheGreen,
        focusedPrefixColor = AlusheCream,
        unfocusedPrefixColor = AlusheCream
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ShapeCardLg)
            .background(AlusheInk)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (piezas == 1) "1 pieza" else "$piezas piezas",
                fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AlusheCream,
                modifier = Modifier.weight(1f)
            )
            if (descuento != null) {
                Text(
                    subtotal.toMXN(),
                    fontFamily = DmSans, fontSize = 12.sp, color = AlusheCream.copy(alpha = 0.5f),
                    textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "−${descuento.toMXN()}",
                    fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = AlusheGreen
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = total,
                onValueChange = onTotal,
                label = { Text("Total", fontFamily = Montserrat, fontWeight = FontWeight.SemiBold, fontSize = 12.sp) },
                prefix = { Text("$ ", fontFamily = DmSans) },
                isError = errorTotal != null,
                supportingText = errorTotal?.let { { Text(it, fontFamily = DmSans) } },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = ShapeCard,
                colors = coloresOscuros,
                modifier = Modifier.weight(1f)
            )
            if (abonado != null) {
                // Editando: los pagos se manejan desde Abonos; aquí sólo se ven
                Column(Modifier.weight(1f).padding(top = 6.dp)) {
                    Text("ABONADO", fontFamily = Montserrat, fontWeight = FontWeight.ExtraBold,
                        fontSize = 9.sp, letterSpacing = 0.8.sp, color = AlusheCream.copy(alpha = 0.6f))
                    Text(abonado.toMXN(), fontFamily = Montserrat, fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp, color = AlusheGreen)
                    val saldo = ((totalD ?: 0.0) - abonado).coerceAtLeast(0.0)
                    Text("Saldo ${saldo.toMXN()}", fontFamily = DmSans, fontSize = 11.sp, color = AlusheCream.copy(alpha = 0.8f))
                }
            } else {
                OutlinedTextField(
                    value = anticipo,
                    onValueChange = onAnticipo,
                    label = { Text("Anticipo", fontFamily = Montserrat, fontWeight = FontWeight.SemiBold, fontSize = 12.sp) },
                    prefix = { Text("$ ", fontFamily = DmSans) },
                    isError = errorAnticipo,
                    supportingText = if (errorAnticipo) { { Text("No puede pasar del total", fontFamily = DmSans) } } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = ShapeCard,
                    colors = coloresOscuros,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Text(
            if (abonado != null) "Lo que agregues se reserva y lo que quites vuelve al stock. El total conserva el descuento que tenía; puedes cambiarlo."
            else "Puedes cambiar el total para hacer descuento. El saldo es ese total menos lo que abone.",
            fontFamily = DmSans, fontSize = 11.sp, color = AlusheCream.copy(alpha = 0.6f)
        )
    }
}

// ── AbonarSheet ───────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AbonarSheet(
    apartadoConAbonos: ApartadoConAbonos,
    onDismiss: () -> Unit,
    onSave: (monto: Double, nota: String, vincularBaseActiva: Boolean, metodo: MetodoPago) -> Unit
) {
    val apartado = apartadoConAbonos.apartado
    val saldoRestante = apartadoConAbonos.saldoRestante
    var monto by remember { mutableStateOf("") }
    var nota by remember { mutableStateOf("") }
    var metodoPago by remember { mutableStateOf(MetodoPago.EFECTIVO) }
    var vincularBase by remember { mutableStateOf(true) }
    var errorMontoMensaje by remember { mutableStateOf<String?>(null) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val fieldColors = OutlinedTextFieldDefaults.colors(
        unfocusedContainerColor = AlusheWhite,
        focusedContainerColor = AlusheWhite,
        focusedBorderColor = AlusheGreen,
        focusedLabelColor = AlusheGreen,
        cursorColor = AlusheGreen
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AlusheCream,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 14.dp, bottom = 4.dp)
                    .size(width = 40.dp, height = 4.dp)
                    .clip(ShapePill)
                    .background(AlusheBorder)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .padding(bottom = 36.dp)
                .imePadding()
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .height(28.dp)
                        .clip(ShapePill)
                        .background(AlusheGreen)
                )
                Column {
                    Text(
                        "Registrar Abono",
                        fontFamily = PlayfairDisplay,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                        color = AlusheInk
                    )
                    Text(
                        apartado.descripcion,
                        fontFamily = DmSans,
                        fontSize = 13.sp,
                        color = AlusheInkMid
                    )
                }
            }

            // Tarjeta resumen del saldo
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = AlusheWhite),
                shape = ShapeCardLg,
                border = androidx.compose.foundation.BorderStroke(1.dp, AlusheBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Monto("Total", apartado.monto.toMXN(), AlusheInk)
                    Monto("Abonado", apartadoConAbonos.totalAbonado.toMXN(), AlusheInkMid)
                    Monto("Saldo Restante", saldoRestante.toMXN(), AlusheGreenDark)
                }
            }

            // Monto del abono
            OutlinedTextField(
                value = monto,
                onValueChange = { monto = it; errorMontoMensaje = null },
                label = { Text("Monto del abono (MXN) *", fontFamily = Montserrat,
                    fontWeight = FontWeight.SemiBold, fontSize = 12.sp) },
                placeholder = { Text("0.00", fontFamily = DmSans) },
                modifier = Modifier.fillMaxWidth(),
                isError = errorMontoMensaje != null,
                supportingText = errorMontoMensaje?.let { msg ->
                    { Text(msg, fontFamily = DmSans) }
                },
                singleLine = true,
                shape = ShapeCard,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                colors = fieldColors
            )

            // Sugerencias rápidas de monto
            if (saldoRestante > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val sugerencias = mutableListOf<Double>()
                    if (saldoRestante > 100) sugerencias.add(100.0)
                    if (saldoRestante > 200) sugerencias.add(200.0)
                    if (saldoRestante > 500) sugerencias.add(500.0)
                    sugerencias.add(saldoRestante)

                    sugerencias.forEach { sug ->
                        val esLiquidar = sug == saldoRestante
                        Box(
                            modifier = Modifier
                                .clip(ShapePill)
                                .background(if (esLiquidar) AlusheGreenSurface else AlusheCreamDark)
                                .clickable { monto = sug.toInputText(); errorMontoMensaje = null }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = if (esLiquidar) "Liquidar (${sug.toMXN()})" else "+$${sug.toInt()}",
                                fontFamily = Montserrat,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = if (esLiquidar) AlusheGreenDark else AlusheInkMid
                            )
                        }
                    }
                }
            }

            MetodoPagoSelector(seleccionado = metodoPago, onSeleccionar = { metodoPago = it })

            OutlinedTextField(
                value = nota,
                onValueChange = { nota = it },
                label = { Text("Nota (opcional)", fontFamily = Montserrat,
                    fontWeight = FontWeight.SemiBold, fontSize = 12.sp) },
                placeholder = { Text("Ej: Lo dejó su hermana", fontFamily = DmSans) },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 2,
                shape = ShapeCard,
                colors = fieldColors
            )

            SwitchBaseActivaCard(
                titulo = "Ingresar en base de caja activa",
                subtitulo = "Suma este abono como venta en la base abierta actual",
                checked = vincularBase,
                onCheckedChange = { vincularBase = it }
            )

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AlusheButton(
                    text = "Cancelar",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    variante = ButtonVariante.OUTLINE
                )
                AlusheButton(
                    text = "Guardar abono",
                    onClick = {
                        val montoD = monto.toMontoOrNull()
                        errorMontoMensaje = when {
                            montoD == null || montoD <= 0.0 -> "Ingresa un monto válido mayor a 0"
                            montoD > saldoRestante + 0.01 -> "Supera el saldo restante (${saldoRestante.toMXN()})"
                            else -> null
                        }
                        if (errorMontoMensaje == null && montoD != null) {
                            onSave(montoD.coerceAtMost(saldoRestante), nota.trim(), vincularBase, metodoPago)
                        }
                    },
                    modifier = Modifier.weight(1f),
                    variante = ButtonVariante.VERDE
                )
            }
        }
    }
}

// ── EntregarApartadoSheet (liquidar saldo al entregar) ────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EntregarApartadoSheet(
    apartadoConAbonos: ApartadoConAbonos,
    onDismiss: () -> Unit,
    onConfirmar: (liquidarSaldo: Boolean, vincularBaseActiva: Boolean, metodoPago: MetodoPago) -> Unit
) {
    val apartado = apartadoConAbonos.apartado
    val saldoRestante = apartadoConAbonos.saldoRestante
    var liquidarSaldo by remember { mutableStateOf(true) }
    var metodoPago by remember { mutableStateOf(MetodoPago.EFECTIVO) }
    var vincularBase by remember { mutableStateOf(true) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AlusheCream,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 14.dp, bottom = 4.dp)
                    .size(width = 40.dp, height = 4.dp)
                    .clip(ShapePill)
                    .background(AlusheBorder)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .padding(bottom = 36.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .height(28.dp)
                        .clip(ShapePill)
                        .background(AlusheGreen)
                )
                Column {
                    Text(
                        "Entregar y liquidar",
                        fontFamily = PlayfairDisplay,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                        color = AlusheInk
                    )
                    Text(
                        apartado.descripcion,
                        fontFamily = DmSans,
                        fontSize = 13.sp,
                        color = AlusheInkMid
                    )
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = AlusheWhite),
                shape = ShapeCardLg,
                border = androidx.compose.foundation.BorderStroke(1.dp, AlusheBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Monto("Total", apartado.monto.toMXN(), AlusheInk)
                    Monto("Abonado", apartadoConAbonos.totalAbonado.toMXN(), AlusheInkMid)
                    Monto("Por liquidar", saldoRestante.toMXN(), AlusheGreenDark)
                }
            }

            SwitchBaseActivaCard(
                titulo = "Cobrar saldo restante (${saldoRestante.toMXN()})",
                subtitulo = "Registra la liquidación completa al entregar el artículo",
                checked = liquidarSaldo,
                onCheckedChange = { liquidarSaldo = it }
            )

            AnimatedVisibility(
                visible = liquidarSaldo,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    MetodoPagoSelector(
                        seleccionado = metodoPago,
                        onSeleccionar = { metodoPago = it }
                    )
                    SwitchBaseActivaCard(
                        titulo = "Ingresar en base de caja activa",
                        subtitulo = "Suma ${saldoRestante.toMXN()} como venta en la base abierta actual",
                        checked = vincularBase,
                        onCheckedChange = { vincularBase = it }
                    )
                }
            }

            AnimatedVisibility(
                visible = !liquidarSaldo,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ShapeCard)
                        .background(AlusheRedSurface)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = AlusheRed, modifier = Modifier.size(18.dp))
                    Text(
                        "Se marcará como entregado sin registrar el cobro de ${saldoRestante.toMXN()} ni ingresarlo a la caja.",
                        fontFamily = DmSans,
                        fontSize = 12.sp,
                        color = AlusheRed
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AlusheButton(
                    text = "Volver",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    variante = ButtonVariante.OUTLINE
                )
                AlusheButton(
                    text = if (liquidarSaldo) "Cobrar y entregar" else "Solo entregar",
                    onClick = { onConfirmar(liquidarSaldo, vincularBase, metodoPago) },
                    modifier = Modifier.weight(1f),
                    variante = ButtonVariante.VERDE
                )
            }
        }
    }
}

// ── EntregarPiezasSheet (entrega total o parcial de varias piezas) ────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EntregarPiezasSheet(
    item: ApartadoConAbonos,
    onDismiss: () -> Unit,
    onConfirmar: (seleccion: Map<Long, Int>, cobrar: Double, vincularBaseActiva: Boolean, metodoPago: MetodoPago) -> Unit
) {
    val pendientes = item.piezas.filter { it.pendientes > 0 }
    // De entrada se lleva todo lo que falta
    val seleccion = remember { mutableStateMapOf<Long, Int>().apply { pendientes.forEach { put(it.id, it.pendientes) } } }
    val saldo = item.saldoRestante
    val unidades = seleccion.values.sum()
    val totalPendiente = pendientes.sumOf { it.pendientes }
    val seLlevaTodo = unidades == totalPendiente

    /** null = sigue la sugerencia (el saldo si se lleva todo, nada si es parcial) */
    var cobrarManual by remember { mutableStateOf<String?>(null) }
    val sugerido = if (seLlevaTodo && saldo > 0.001) saldo.toInputText() else ""
    val cobrarTxt = cobrarManual ?: sugerido
    val cobrarD = if (cobrarTxt.isBlank()) 0.0 else cobrarTxt.toMontoOrNull()
    val errorCobro = cobrarD == null || cobrarD < 0.0 || cobrarD > saldo + 0.001
    var metodoPago by remember { mutableStateOf(MetodoPago.EFECTIVO) }
    var vincularBase by remember { mutableStateOf(true) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        unfocusedContainerColor = AlusheWhite,
        focusedContainerColor = AlusheWhite,
        focusedBorderColor = AlusheGreen,
        focusedLabelColor = AlusheGreen,
        cursorColor = AlusheGreen
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AlusheCream,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .padding(bottom = 36.dp)
                .imePadding()
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Entregar piezas", fontFamily = PlayfairDisplay, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = AlusheInk)
            Text(
                "¿QUÉ SE LLEVA HOY?",
                fontFamily = Montserrat, fontWeight = FontWeight.ExtraBold,
                fontSize = 10.sp, letterSpacing = 1.sp, color = AlusheInkLight
            )

            pendientes.forEach { pieza ->
                val n = seleccion[pieza.id] ?: 0
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ShapeCard)
                        .background(if (n > 0) AlusheGreenSurface else AlusheWhite)
                        .border(1.dp, if (n > 0) AlusheGreen else AlusheBorder, ShapeCard)
                        .clickable { seleccion[pieza.id] = if (n > 0) 0 else pieza.pendientes }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = n > 0,
                        onCheckedChange = { seleccion[pieza.id] = if (it) pieza.pendientes else 0 },
                        colors = CheckboxDefaults.colors(checkedColor = AlusheGreen)
                    )
                    com.alushestore.ui.screens.agenda.FotoProducto(pieza.fotoUrl, pieza.nombre, 36.dp)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(pieza.nombre, fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                            color = AlusheInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (pieza.entregadas > 0) "Faltan ${pieza.pendientes} de ${pieza.cantidad}" else "${pieza.cantidad} apartada(s)",
                            fontFamily = DmSans, fontSize = 11.sp, color = AlusheInkMid
                        )
                    }
                    // Si quedan varias, elige cuántas se lleva
                    if (pieza.pendientes > 1 && n > 0) {
                        Row(
                            modifier = Modifier.clip(ShapePill).background(AlusheWhite).border(1.dp, AlusheBorder, ShapePill),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { seleccion[pieza.id] = (n - 1).coerceAtLeast(0) }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.Remove, "Una menos", tint = AlusheGreenDark, modifier = Modifier.size(15.dp))
                            }
                            Text("$n", fontFamily = Montserrat, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                            IconButton(
                                onClick = { seleccion[pieza.id] = (n + 1).coerceAtMost(pieza.pendientes) },
                                enabled = n < pieza.pendientes,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Default.Add, "Una más",
                                    tint = if (n < pieza.pendientes) AlusheGreenDark else AlusheInkLight,
                                    modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = AlusheWhite),
                shape = ShapeCardLg,
                border = androidx.compose.foundation.BorderStroke(1.dp, AlusheBorder)
            ) {
                Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Monto("Total", item.apartado.monto.toMXN(), AlusheInk)
                    Monto("Abonado", item.totalAbonado.toMXN(), AlusheInkMid)
                    Monto("Saldo", saldo.toMXN(), if (saldo > 0.001) AlusheRed else AlusheGreenDark)
                }
            }

            if (saldo > 0.001) {
                OutlinedTextField(
                    value = cobrarTxt,
                    onValueChange = { cobrarManual = it },
                    label = { Text("Cobrar ahora (opcional)", fontFamily = Montserrat, fontWeight = FontWeight.SemiBold, fontSize = 12.sp) },
                    prefix = { Text("$ ", fontFamily = DmSans) },
                    placeholder = { Text("0", fontFamily = DmSans) },
                    isError = errorCobro,
                    supportingText = if (errorCobro) { { Text("No puede pasar del saldo (${saldo.toMXN()})", fontFamily = DmSans) } } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = ShapeCard,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                AnimatedVisibility(visible = (cobrarD ?: 0.0) > 0.0) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetodoPagoSelector(seleccionado = metodoPago, onSeleccionar = { metodoPago = it })
                        SwitchBaseActivaCard(
                            titulo = "Ingresar en base de caja activa",
                            subtitulo = "Suma el cobro como venta en la base abierta actual",
                            checked = vincularBase,
                            onCheckedChange = { vincularBase = it }
                        )
                    }
                }
                if (seLlevaTodo && !errorCobro && (cobrarD ?: 0.0) < saldo - 0.001) {
                    Text(
                        "Se entregará todo y quedarán ${(saldo - (cobrarD ?: 0.0)).toMXN()} sin cobrar.",
                        fontFamily = DmSans, fontSize = 12.sp, color = AlusheRed
                    )
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AlusheButton(text = "Volver", onClick = onDismiss, modifier = Modifier.weight(1f), variante = ButtonVariante.OUTLINE)
                AlusheButton(
                    text = "Entregar $unidades de $totalPendiente",
                    onClick = {
                        if (unidades > 0 && !errorCobro) {
                            onConfirmar(seleccion.toMap(), cobrarD ?: 0.0, vincularBase, metodoPago)
                        }
                    },
                    enabled = unidades > 0 && !errorCobro,
                    modifier = Modifier.weight(1f),
                    variante = ButtonVariante.VERDE
                )
            }
        }
    }
}

@Composable
private fun SwitchBaseActivaCard(
    titulo: String,
    subtitulo: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ShapeCard)
            .background(AlusheWhite)
            .border(1.dp, AlusheBorder, ShapeCard)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                titulo,
                fontFamily = Montserrat,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                color = AlusheInk
            )
            Text(
                subtitulo,
                fontFamily = DmSans,
                fontSize = 11.sp,
                color = AlusheInkLight
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AlusheWhite,
                checkedTrackColor = AlusheGreen
            )
        )
    }
}

/** 150.0 → "150", 150.5 → "150.5" (para mostrar en el campo de texto) */
private fun Double.toInputText(): String =
    if (this % 1.0 == 0.0) toLong().toString() else toString()

/** Acepta coma o punto decimal */
private fun String.toMontoOrNull(): Double? = trim().replace(',', '.').toDoubleOrNull()
