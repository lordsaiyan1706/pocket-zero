package com.pocketzero.presentation.settings

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketzero.data.statements.StatementFileException
import com.pocketzero.data.statements.StatementFileReader
import com.pocketzero.data.statements.StatementImporter
import com.pocketzero.data.statements.StatementImporter.Candidate
import com.pocketzero.data.statements.StatementImporter.Status
import com.pocketzero.domain.statements.ColumnMap
import com.pocketzero.domain.statements.StatementLayout
import com.pocketzero.domain.statements.StatementTable
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

enum class ImportStage { PICK, LOADING, PREVIEW, DONE }

data class StatementImportState(
    val stage: ImportStage = ImportStage.PICK,
    val fileName: String? = null,
    val error: String? = null,
    val table: StatementTable? = null,
    val map: ColumnMap? = null,
    val candidates: List<Candidate> = emptyList(),
    val selected: Set<String> = emptySet(),
    val skipped: Int = 0,
    val imported: Int = 0,
) {
    val headers: List<String> get() = map?.let { table?.rows?.getOrNull(it.headerRow) }.orEmpty()
    val selectedCount: Int get() = candidates.count { it.transaction.id in selected }
    fun count(status: Status) = candidates.count { it.status == status }
}

/** Developer option: import a bank statement (CSV, .xlsx or HTML .xls) into the ledger. Reads the file on the phone only. */
@HiltViewModel
class StatementImportViewModel @Inject constructor(
    private val app: Application,
    private val importer: StatementImporter,
) : ViewModel() {
    private val _state = MutableStateFlow(StatementImportState())
    val state: StateFlow<StatementImportState> = _state.asStateFlow()

    fun open(uri: Uri) = viewModelScope.launch {
        _state.value = StatementImportState(stage = ImportStage.LOADING, fileName = displayName(uri))
        val table = runCatching {
            withContext(Dispatchers.IO) {
                val bytes = app.contentResolver.openInputStream(uri)?.use { input ->
                    val buffer = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(chunk)
                        if (n < 0) break
                        buffer.write(chunk, 0, n)
                        if (buffer.size() > StatementFileReader.MAX_BYTES) throw StatementFileException("This file is too large (over 15 MB).")
                    }
                    buffer.toByteArray()
                } ?: throw StatementFileException("Couldn't open this file.")
                StatementFileReader.read(bytes)
            }
        }.getOrElse { e ->
            _state.update { it.copy(stage = ImportStage.PICK, error = (e as? StatementFileException)?.message ?: "Couldn't read this file.") }
            return@launch
        }
        val map = StatementLayout.detect(table)
        if (map == null) {
            // Let the user point at the columns instead.
            _state.update {
                it.copy(stage = ImportStage.PREVIEW, table = table, map = ColumnMap(headerRow = 0, date = 0, description = null),
                    error = "Couldn't recognise the columns. Choose the header row and columns below.")
            }
            return@launch
        }
        preview(table, map)
    }

    fun setMap(map: ColumnMap) {
        val table = _state.value.table ?: return
        viewModelScope.launch { preview(table, map) }
    }

    /** Picks a header row: its columns are recognised by name where possible. */
    fun setHeaderRow(row: Int) {
        val table = _state.value.table ?: return
        setMap(StatementLayout.mapHeader(table, row) ?: ColumnMap(headerRow = row, date = 0, description = null))
    }

    private suspend fun preview(table: StatementTable, map: ColumnMap) {
        if (!map.usable) {
            _state.update { it.copy(stage = ImportStage.PREVIEW, table = table, map = map, candidates = emptyList(), selected = emptySet(),
                error = "Choose the money out and money in columns, or a single amount column.") }
            return
        }
        _state.update { it.copy(stage = ImportStage.LOADING, table = table, map = map) }
        val p = runCatching { importer.preview(table, map) }.getOrElse {
            _state.update { s -> s.copy(stage = ImportStage.PREVIEW, error = "Couldn't read the transactions with these columns.") }
            return
        }
        _state.update {
            it.copy(
                stage = ImportStage.PREVIEW, candidates = p.candidates, skipped = p.skipped,
                selected = p.candidates.filter { c -> c.status == Status.NEW }.map { c -> c.transaction.id }.toSet(),
                error = if (p.candidates.isEmpty()) "No transactions found with these columns. Check the date and amount columns." else null,
            )
        }
    }

    fun toggle(id: String) = _state.update { s ->
        val c = s.candidates.firstOrNull { it.transaction.id == id } ?: return@update s
        if (c.status == Status.ALREADY_IMPORTED) s else s.copy(selected = if (id in s.selected) s.selected - id else s.selected + id)
    }

    fun import() = viewModelScope.launch {
        val s = _state.value
        val chosen = s.candidates.filter { it.transaction.id in s.selected && it.status != Status.ALREADY_IMPORTED }.map { it.transaction }
        if (chosen.isEmpty()) return@launch
        _state.update { it.copy(stage = ImportStage.LOADING) }
        val n = runCatching { importer.import(chosen) }.getOrElse {
            _state.update { st -> st.copy(stage = ImportStage.PREVIEW, error = "Import failed. Nothing was added.") }
            return@launch
        }
        _state.update { it.copy(stage = ImportStage.DONE, imported = n) }
    }

    fun reset() { _state.value = StatementImportState() }

    private fun displayName(uri: Uri): String? = runCatching {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
