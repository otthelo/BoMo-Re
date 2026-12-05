package com.bomore.reader.ui.library

import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bomore.reader.model.BookFormat
import com.bomore.reader.model.EbookEtalase
import com.bomore.reader.model.LocalBook

private const val FILTER_UNGROUPED = "__UNGROUPED__"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    books: List<LocalBook>,
    etalases: List<EbookEtalase> = emptyList(),
    selectedEtalaseId: String? = null,
    formatFilter: BookFormat,
    onSelectEtalase: (String?) -> Unit = {},
    onAddEtalase: (String) -> Unit = {},
    onRenameEtalase: (EbookEtalase, String) -> Unit = { _, _ -> },
    onDeleteEtalase: (EbookEtalase) -> Unit = {},
    onMoveBookToEtalase: (LocalBook, String?) -> Unit = { _, _ -> },
    onPickFile: () -> Unit,
    onOpenBook: (LocalBook) -> Unit,
    onDeleteBook: (LocalBook) -> Unit
) {
    val isEpub = formatFilter == BookFormat.EPUB
    val formatBooks = remember(books, formatFilter) {
        books.filter { it.format == formatFilter }
    }
    val visibleBooks = remember(formatBooks, selectedEtalaseId, isEpub) {
        if (!isEpub || selectedEtalaseId == null) {
            formatBooks
        } else if (selectedEtalaseId == FILTER_UNGROUPED) {
            formatBooks.filter { it.etalaseId == null }
        } else {
            formatBooks.filter { it.etalaseId == selectedEtalaseId }
        }
    }
    val etalaseMap = remember(etalases) { etalases.associateBy { it.id } }

    var showAddEtalaseDialog by remember { mutableStateOf(false) }
    var etalaseToRename by remember { mutableStateOf<EbookEtalase?>(null) }
    var etalaseToDelete by remember { mutableStateOf<EbookEtalase?>(null) }
    var bookToMove by remember { mutableStateOf<LocalBook?>(null) }

    val screenTitle = if (isEpub) "Ebook (EPUB)" else "PDF Reader"

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(screenTitle) },
                actions = {
                    if (isEpub) {
                        TextButton(onClick = { showAddEtalaseDialog = true }) {
                            Icon(
                                imageVector = Icons.Default.CreateNewFolder,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("+ Tambah Etalase")
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onPickFile) {
                Icon(Icons.Default.Add, contentDescription = "Tambah $screenTitle")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (isEpub) {
                // Etalase selector chips
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        FilterChip(
                            selected = selectedEtalaseId == null,
                            onClick = { onSelectEtalase(null) },
                            label = { Text("Semua (${formatBooks.size})") }
                        )
                    }
                    item {
                        val ungroupedCount = formatBooks.count { it.etalaseId == null }
                        FilterChip(
                            selected = selectedEtalaseId == FILTER_UNGROUPED,
                            onClick = { onSelectEtalase(FILTER_UNGROUPED) },
                            label = { Text("Tanpa Etalase ($ungroupedCount)") }
                        )
                    }
                    items(etalases, key = { it.id }) { etalase ->
                        val count = formatBooks.count { it.etalaseId == etalase.id }
                        FilterChip(
                            selected = selectedEtalaseId == etalase.id,
                            onClick = { onSelectEtalase(etalase.id) },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Folder,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text("${etalase.name} ($count)") }
                        )
                    }
                }

                // Active Etalase action bar (Rename / Delete)
                val activeEtalase = etalases.firstOrNull { it.id == selectedEtalaseId }
                if (activeEtalase != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Etalase: ${activeEtalase.name}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Row {
                                IconButton(onClick = { etalaseToRename = activeEtalase }) {
                                    Icon(
                                        Icons.Default.Edit,
                                        contentDescription = "Rename Etalase",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(onClick = { etalaseToDelete = activeEtalase }) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Hapus Etalase",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (visibleBooks.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = if (formatFilter == BookFormat.PDF) {
                                Icons.Default.PictureAsPdf
                            } else {
                                Icons.Default.Book
                            },
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = if (isEpub && selectedEtalaseId != null) {
                                "Belum ada volume di etalase ini"
                            } else {
                                "Daftar $screenTitle Kosong"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (formatFilter == BookFormat.PDF) {
                                "Tekan tombol + di kanan bawah untuk membuka file PDF dari HP Anda."
                            } else {
                                "Tekan tombol + di kanan bawah untuk menambah EPUB, atau tekan + Tambah Etalase untuk mengelompokkan judul & volume."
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
                                etalaseName = book.etalaseId?.let { etalaseMap[it]?.name },
                                showMoveAction = isEpub,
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
            text = { Text("File Ebook di dalamnya tidak ikut terhapus dan akan dipindahkan ke 'Tanpa Etalase'.") },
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookCard(
    book: LocalBook,
    etalaseName: String?,
    showMoveAction: Boolean,
    onClick: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit
) {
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
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = if (book.format == BookFormat.PDF) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(48.dp)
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
                    val shelfSuffix = if (!etalaseName.isNullOrBlank()) " • Etalase: $etalaseName" else ""
                    "EPUB • Bab ${book.lastPage + 1}$shelfSuffix"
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
                placeholder = { Text("Misal: Overlord / Mushoku Tensei") },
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
