package com.bomore.reader.ui.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.bomore.reader.model.BookFormat
import com.bomore.reader.model.EbookEtalase
import com.bomore.reader.model.LocalBook
import java.io.File

const val FILTER_UNGROUPED = "__UNGROUPED__"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    books: List<LocalBook>,
    etalases: List<EbookEtalase> = emptyList(),
    selectedEtalaseId: String? = null,
    isEbookHub: Boolean,
    onSelectEtalase: (String?) -> Unit = {},
    onAddEtalase: (String) -> Unit = {},
    onRenameEtalase: (EbookEtalase, String) -> Unit = { _, _ -> },
    onDeleteEtalase: (EbookEtalase) -> Unit = {},
    onMoveBookToEtalase: (LocalBook, String?) -> Unit = { _, _ -> },
    onPickFiles: () -> Unit,
    onOpenBook: (LocalBook) -> Unit,
    onDeleteBook: (LocalBook) -> Unit
) {
    var etalaseSearchQuery by remember { mutableStateOf("") }
    var showAddEtalaseDialog by remember { mutableStateOf(false) }
    var etalaseToRename by remember { mutableStateOf<EbookEtalase?>(null) }
    var etalaseToDelete by remember { mutableStateOf<EbookEtalase?>(null) }
    var bookToMove by remember { mutableStateOf<LocalBook?>(null) }

    val activeEtalase = remember(etalases, selectedEtalaseId) {
        etalases.firstOrNull { it.id == selectedEtalaseId }
    }

    Scaffold(
        topBar = {
            if (isEbookHub && selectedEtalaseId != null) {
                TopAppBar(
                    title = {
                        Text(
                            text = if (selectedEtalaseId == FILTER_UNGROUPED) {
                                "Tanpa Etalase"
                            } else {
                                "Etalase : ${activeEtalase?.name.orEmpty()}"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { onSelectEtalase(null) }) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Kembali ke daftar etalase")
                        }
                    }
                )
            } else if (!isEbookHub) {
                TopAppBar(title = { Text("PDF Reader") })
            }
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onPickFiles) {
                Icon(Icons.Default.Add, contentDescription = "Tambah File")
            }
        }
    ) { padding ->
        if (isEbookHub && selectedEtalaseId == null) {
            // Main Ebook Etalase List View (matching user mockup)
            val filteredEtalases = remember(etalases, etalaseSearchQuery) {
                if (etalaseSearchQuery.isBlank()) {
                    etalases
                } else {
                    etalases.filter { it.name.contains(etalaseSearchQuery, ignoreCase = true) }
                }
            }
            val ungroupedBooks = remember(books) { books.filter { it.etalaseId == null } }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                // Top-right "+ Tambah Etalase" button
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    FilledTonalButton(
                        onClick = { showAddEtalaseDialog = true },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CreateNewFolder,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("+ Tambah Etalase")
                    }
                }

                // "Search : Cari etalase 🔍"
                OutlinedTextField(
                    value = etalaseSearchQuery,
                    onValueChange = { etalaseSearchQuery = it },
                    placeholder = { Text("Search : Cari etalase") },
                    trailingIcon = { Icon(Icons.Default.Search, contentDescription = "Cari etalase") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                )

                Spacer(Modifier.height(12.dp))

                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    items(filteredEtalases, key = { it.id }) { etalase ->
                        val etalaseBooks = books
                            .filter { it.etalaseId == etalase.id }
                            .sortedBy { it.addedAt }
                        val vol1CoverPath = etalaseBooks.firstOrNull { !it.coverPath.isNullOrBlank() }?.coverPath

                        EtalaseBannerRow(
                            etalase = etalase,
                            volumeCount = etalaseBooks.size,
                            coverPath = vol1CoverPath,
                            onClick = { onSelectEtalase(etalase.id) },
                            onEdit = { etalaseToRename = etalase },
                            onDelete = { etalaseToDelete = etalase }
                        )
                    }

                    if (ungroupedBooks.isNotEmpty() && etalaseSearchQuery.isBlank()) {
                        item(key = FILTER_UNGROUPED) {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectEtalase(FILTER_UNGROUPED) },
                                shape = RoundedCornerShape(12.dp),
                                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Default.Folder,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column {
                                            Text(
                                                text = "Tanpa Etalase",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "${ungroupedBooks.size} file EPUB / PDF",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Text(
                                        text = "Buka",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }

                    if (filteredEtalases.isEmpty() && ungroupedBooks.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 48.dp, start = 24.dp, end = 24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Belum ada etalase atau ebook.\nTekan \"+ Tambah Etalase\" untuk membuat etalase, atau tombol + untuk memilih banyak file EPUB/PDF sekaligus.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // Volume List inside an Etalase OR PDF Reader Tab
            val visibleBooks = remember(books, isEbookHub, selectedEtalaseId) {
                if (!isEbookHub) {
                    books.filter { it.format == BookFormat.PDF }
                } else if (selectedEtalaseId == FILTER_UNGROUPED) {
                    books.filter { it.etalaseId == null }
                } else {
                    books.filter { it.etalaseId == selectedEtalaseId }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                if (visibleBooks.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = if (isEbookHub) Icons.Default.Book else Icons.Default.PictureAsPdf,
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = if (isEbookHub) "Belum ada volume di etalase ini" else "Daftar PDF Kosong",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (isEbookHub) {
                                "Tekan tombol + di kanan bawah untuk memilih beberapa file EPUB atau PDF sekaligus."
                            } else {
                                "Tekan tombol + di kanan bawah untuk memilih satu atau beberapa file PDF."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(visibleBooks, key = { it.id }) { book ->
                            BookCard(
                                book = book,
                                showMoveAction = isEbookHub,
                                onClick = { onOpenBook(book) },
                                onMove = { bookToMove = book },
                                onDelete = { onDeleteBook(book) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddEtalaseDialog) {
        EtalaseNameDialog(
            title = "Tambah Etalase Baru",
            initialName = "",
            confirmLabel = "Simpan",
            onDismiss = { showAddEtalaseDialog = false },
            onConfirm = { name ->
                onAddEtalase(name)
                showAddEtalaseDialog = false
            }
        )
    }

    etalaseToRename?.let { target ->
        EtalaseNameDialog(
            title = "Rename Etalase",
            initialName = target.name,
            confirmLabel = "Ubah Nama",
            onDismiss = { etalaseToRename = null },
            onConfirm = { newName ->
                onRenameEtalase(target, newName)
                etalaseToRename = null
            }
        )
    }

    etalaseToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { etalaseToDelete = null },
            title = { Text("Hapus Etalase '${target.name}'?") },
            text = { Text("File Ebook/PDF di dalamnya tidak ikut terhapus dan akan dipindahkan ke 'Tanpa Etalase'.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteEtalase(target)
                        etalaseToDelete = null
                    }
                ) {
                    Text("Hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = { etalaseToDelete = null }) {
                    Text("Batal")
                }
            }
        )
    }

    bookToMove?.let { targetBook ->
        MoveToEtalaseDialog(
            book = targetBook,
            etalases = etalases,
            onDismiss = { bookToMove = null },
            onSelect = { etalaseId ->
                onMoveBookToEtalase(targetBook, etalaseId)
                bookToMove = null
            }
        )
    }
}

@Composable
private fun EtalaseBannerRow(
    etalase: EbookEtalase,
    volumeCount: Int,
    coverPath: String?,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val hasCover = !coverPath.isNullOrBlank() && File(coverPath).exists()

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(90.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (hasCover) {
                AsyncImage(
                    model = File(coverPath!!),
                    contentDescription = etalase.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.72f),
                                    Color.Black.copy(alpha = 0.50f)
                                )
                            )
                        )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Etalase : ${etalase.name}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (hasCover) Color.White else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "$volumeCount Volume",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hasCover) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Edit",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasCover) Color.White else MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clickable(onClick = onEdit)
                            .padding(horizontal = 6.dp, vertical = 6.dp)
                    )
                    Text(
                        text = "/",
                        color = if (hasCover) Color.White.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Hapus",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasCover) Color(0xFFFF8A80) else MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .clickable(onClick = onDelete)
                            .padding(horizontal = 6.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookCard(
    book: LocalBook,
    showMoveAction: Boolean,
    onClick: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit
) {
    val hasCover = !book.coverPath.isNullOrBlank() && File(book.coverPath).exists()

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = { if (showMoveAction) onMove() }
            ),
        shape = RoundedCornerShape(14.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (hasCover) {
                AsyncImage(
                    model = File(book.coverPath!!),
                    contentDescription = book.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(width = 48.dp, height = 66.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
            } else {
                Surface(
                    color = if (book.format == BookFormat.PDF) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.size(width = 48.dp, height = 66.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (book.format == BookFormat.PDF) {
                                Icons.Default.PictureAsPdf
                            } else {
                                Icons.Default.Book
                            },
                            contentDescription = null,
                            tint = if (book.format == BookFormat.PDF) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                val progressLabel = if (book.format == BookFormat.PDF) {
                    "PDF • Terakhir di halaman ${book.lastPage + 1}"
                } else {
                    "EPUB • Terakhir di bab ${book.lastPage + 1}"
                }
                Text(
                    text = progressLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (showMoveAction) {
                IconButton(onClick = onMove) {
                    Icon(
                        imageVector = Icons.Default.DriveFileMove,
                        contentDescription = "Pindah ke Etalase",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Hapus dari pustaka",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun EtalaseNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nama Etalase / Judul Seri") },
                placeholder = { Text("Misal: Grimgar / Konosuba") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onConfirm(name.trim())
                    }
                }
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}

@Composable
private fun MoveToEtalaseDialog(
    book: LocalBook,
    etalases: List<EbookEtalase>,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pilih Etalase") },
        text = {
            Column {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(null) }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = book.etalaseId == null,
                        onClick = { onSelect(null) }
                    )
                    Text("Tanpa Etalase", modifier = Modifier.padding(start = 8.dp))
                }
                etalases.forEach { etalase ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(etalase.id) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = book.etalaseId == etalase.id,
                            onClick = { onSelect(etalase.id) }
                        )
                        Text(etalase.name, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Tutup")
            }
        }
    )
}
