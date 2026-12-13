package id.sch.smkmutukemlagi.pinjamtei.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.sch.smkmutukemlagi.pinjamtei.BuildConfig
import id.sch.smkmutukemlagi.pinjamtei.data.AppUpdateManager
import id.sch.smkmutukemlagi.pinjamtei.data.UpdateInfo
import id.sch.smkmutukemlagi.pinjamtei.data.model.InventoryItem
import id.sch.smkmutukemlagi.pinjamtei.data.model.User
import id.sch.smkmutukemlagi.pinjamtei.data.repository.AuthRepository
import id.sch.smkmutukemlagi.pinjamtei.data.repository.FirestoreRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AdminInventoryViewModel(
    private val authRepo: AuthRepository = AuthRepository(),
    private val firestoreRepo: FirestoreRepository = FirestoreRepository()
) : ViewModel() {

    private val _currentUser = MutableStateFlow<User?>(null)
    val currentUser: StateFlow<User?> = _currentUser.asStateFlow()

    private val _items = MutableStateFlow<List<InventoryItem>>(emptyList())
    val items: StateFlow<List<InventoryItem>> = _items.asStateFlow()

    val searchQuery = MutableStateFlow("")
    val kondisiFilter = MutableStateFlow("Semua")
    val activeTahunAjaran = MutableStateFlow("2026/2027")

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _successMessage = MutableStateFlow<String?>(null)
    val successMessage: StateFlow<String?> = _successMessage.asStateFlow()

    private val _updateInfo = MutableStateFlow<UpdateInfo?>(null)
    val updateInfo: StateFlow<UpdateInfo?> = _updateInfo.asStateFlow()

    private val _isCheckingUpdate = MutableStateFlow(false)
    val isCheckingUpdate: StateFlow<Boolean> = _isCheckingUpdate.asStateFlow()

    private val _isDownloadingUpdate = MutableStateFlow(false)
    val isDownloadingUpdate: StateFlow<Boolean> = _isDownloadingUpdate.asStateFlow()

    private val _updateStatusMessage = MutableStateFlow<String?>(null)
    val updateStatusMessage: StateFlow<String?> = _updateStatusMessage.asStateFlow()

    // Daftar terfilter secara reaktif
    val filteredItems: StateFlow<List<InventoryItem>> = combine(
        _items,
        searchQuery,
        kondisiFilter
    ) { itemList, query, filter ->
        itemList.filter { item ->
            val matchesQuery = query.isBlank() ||
                    item.namaBarang.contains(query, ignoreCase = true) ||
                    item.kodeBarang.contains(query, ignoreCase = true) ||
                    item.spesifikasiMerk.contains(query, ignoreCase = true) ||
                    item.lokasiRak.contains(query, ignoreCase = true)

            val matchesKondisi = filter == "Semua" || item.kondisi.equals(filter, ignoreCase = true)

            matchesQuery && matchesKondisi
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun checkSavedSession(context: Context) {
        val saved = authRepo.getSavedUser(context)
        if (saved != null) {
            _currentUser.value = saved
            listenToInventory()
        }
    }

    fun login(identifier: String, pass: String, context: Context, onSuccess: () -> Unit) {
        if (identifier.isBlank() || pass.isBlank()) {
            _errorMessage.value = "Email/Username dan Password tidak boleh kosong!"
            return
        }

        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null

            val result = authRepo.login(identifier, pass, context)
            _isLoading.value = false

            result.onSuccess { user ->
                _currentUser.value = user
                _successMessage.value = "Selamat datang, ${user.name}! (${user.roleTitle})"
                listenToInventory()
                firestoreRepo.addActivityLog(
                    action = "LOGIN",
                    category = "Akun",
                    description = "Masuk ke aplikasi Android (${user.roleTitle})",
                    user = user,
                    tahunAjaran = activeTahunAjaran.value
                )
                onSuccess()
            }.onFailure { err ->
                _errorMessage.value = err.message ?: "Gagal masuk ke sistem."
            }
        }
    }

    fun logout(context: Context, onLoggedOut: () -> Unit) {
        val actor = _currentUser.value
        if (actor != null) {
            viewModelScope.launch {
                firestoreRepo.addActivityLog(
                    action = "LOGOUT",
                    category = "Akun",
                    description = "Keluar dari aplikasi Android",
                    user = actor,
                    tahunAjaran = activeTahunAjaran.value
                )
            }
        }
        authRepo.logout(context)
        _currentUser.value = null
        _items.value = emptyList()
        onLoggedOut()
    }

    private fun listenToInventory() {
        viewModelScope.launch {
            firestoreRepo.getInventoryItemsFlow(activeTahunAjaran.value).collect { list ->
                _items.value = list
            }
        }
    }

    fun saveItem(item: InventoryItem, isEdit: Boolean, onSuccess: () -> Unit) {
        if (item.namaBarang.isBlank() || item.kodeBarang.isBlank()) {
            _errorMessage.value = "Nama barang dan kode barang wajib diisi!"
            return
        }

        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null

            val result = if (isEdit) {
                firestoreRepo.updateItem(item)
            } else {
                // Beri nomor urut otomatis jika baru
                val nextNo = (_items.value.maxOfOrNull { it.no } ?: 0) + 1
                firestoreRepo.addItem(item.copy(no = nextNo))
            }
            _isLoading.value = false

            result.onSuccess {
                _successMessage.value = if (isEdit) "Barang '${item.namaBarang}' berhasil diperbarui!" else "Barang baru '${item.namaBarang}' berhasil disimpan!"
                firestoreRepo.addActivityLog(
                    action = if (isEdit) "EDIT_BARANG" else "TAMBAH_BARANG",
                    category = if (isEdit) "Perubahan Data Barang" else "Penambahan Alat & Bahan",
                    description = if (isEdit) {
                        "Memperbarui data \"${item.namaBarang}\" (${item.kodeBarang}) — jumlah: ${item.jumlah} ${item.satuan}, kondisi: ${item.kondisi}"
                    } else {
                        "Menambahkan alat/bahan \"${item.namaBarang}\" (${item.kodeBarang}) sebanyak ${item.jumlah} ${item.satuan} di ${item.lokasiRak}"
                    },
                    user = _currentUser.value,
                    itemName = item.namaBarang,
                    itemCode = item.kodeBarang,
                    itemQty = item.jumlah,
                    itemUnit = item.satuan,
                    tahunAjaran = item.tahunAjaran.ifBlank { activeTahunAjaran.value }
                )
                onSuccess()
            }.onFailure { err ->
                _errorMessage.value = "Gagal menyimpan barang: ${err.message}"
            }
        }
    }

    fun deleteItem(itemId: String) {
        val targetItem = getItemById(itemId)
        viewModelScope.launch {
            _isLoading.value = true
            val result = firestoreRepo.deleteItem(itemId)
            _isLoading.value = false

            result.onSuccess {
                _successMessage.value = "Barang berhasil dihapus dari master inventaris."
                firestoreRepo.addActivityLog(
                    action = "HAPUS_BARANG",
                    category = "Perubahan Data Barang",
                    description = "Menghapus barang \"${targetItem?.namaBarang ?: itemId}\" (${targetItem?.kodeBarang ?: "-"}) dari Master Inventaris",
                    user = _currentUser.value,
                    itemName = targetItem?.namaBarang ?: "",
                    itemCode = targetItem?.kodeBarang ?: "",
                    itemQty = targetItem?.jumlah,
                    itemUnit = targetItem?.satuan ?: "",
                    tahunAjaran = targetItem?.tahunAjaran?.ifBlank { activeTahunAjaran.value } ?: activeTahunAjaran.value
                )
            }.onFailure { err ->
                _errorMessage.value = "Gagal menghapus barang: ${err.message}"
            }
        }
    }

    fun getItemById(id: String): InventoryItem? {
        return _items.value.find { it.id == id }
    }

    fun clearMessages() {
        _errorMessage.value = null
        _successMessage.value = null
    }

    fun checkForUpdates(context: Context, manual: Boolean = false) {
        if (_isCheckingUpdate.value || _isDownloadingUpdate.value) return
        viewModelScope.launch {
            _isCheckingUpdate.value = true
            val info = AppUpdateManager(context.applicationContext).checkForUpdates()
            _isCheckingUpdate.value = false

            if (info.isUpdateAvailable) {
                _updateStatusMessage.value = null
                _updateInfo.value = info
            } else if (manual) {
                if (info.latestVersionName.isNotBlank()) {
                    _successMessage.value = "Aplikasi sudah versi terbaru (v${BuildConfig.VERSION_NAME})."
                } else {
                    _errorMessage.value = "Belum ada rilis tersedia di GitHub atau koneksi bermasalah."
                }
            }
        }
    }

    fun installUpdate(context: Context) {
        val info = _updateInfo.value ?: return
        if (_isDownloadingUpdate.value) return
        viewModelScope.launch {
            _isDownloadingUpdate.value = true
            _updateStatusMessage.value = "Menyiapkan unduhan dari GitHub..."
            val success = AppUpdateManager(context.applicationContext).downloadAndInstallApk(
                urlStr = info.downloadUrl,
                expectedSha256 = info.sha256,
                onProgress = { msg -> _updateStatusMessage.value = msg }
            )
            _isDownloadingUpdate.value = false
            if (success) {
                _updateInfo.value = null
                _updateStatusMessage.value = null
            }
        }
    }

    fun dismissUpdateDialog() {
        if (!_isDownloadingUpdate.value) {
            _updateInfo.value = null
            _updateStatusMessage.value = null
        }
    }
}
