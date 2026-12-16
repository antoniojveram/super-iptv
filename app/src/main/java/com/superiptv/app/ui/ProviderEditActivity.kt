package com.superiptv.app.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.superiptv.app.AppGraph
import com.superiptv.app.R
import com.superiptv.app.core.Provider
import com.superiptv.app.core.ProviderType
import com.superiptv.app.core.UrlUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID

/** Add or edit a provider: M3U URL, Xtream Codes credentials or a local .m3u file. */
class ProviderEditActivity : FragmentActivity() {

    private lateinit var editName: EditText
    private lateinit var editUrl: EditText
    private lateinit var editServer: EditText
    private lateinit var editUsername: EditText
    private lateinit var editPassword: EditText
    private lateinit var editEpg: EditText
    private lateinit var editUserAgent: EditText
    private lateinit var urlSection: View
    private lateinit var xtreamSection: View
    private lateinit var fileSection: View
    private lateinit var modeTabs: View
    private lateinit var modeM3u: TextView
    private lateinit var modeXtream: TextView
    private lateinit var modeFile: TextView
    private lateinit var editTypeInfo: TextView
    private lateinit var editEpgHelp: TextView
    private lateinit var pickedFileName: TextView
    private lateinit var editError: TextView
    private lateinit var saveBtn: TextView
    private lateinit var saveProgress: ProgressBar
    private lateinit var editTitle: TextView

    private var selectedType: ProviderType = ProviderType.M3U_URL
    private var providerId: Long = 0L
    private var existing: Provider? = null
    private var pickedUri: Uri? = null
    private var pickedDisplayName: String? = null
    private var saving = false

    private val pickFileLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onFilePicked(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_provider_edit)
        applySystemBarPadding(findViewById(R.id.editRoot))

        editName = findViewById(R.id.editName)
        editUrl = findViewById(R.id.editUrl)
        editServer = findViewById(R.id.editServer)
        editUsername = findViewById(R.id.editUsername)
        editPassword = findViewById(R.id.editPassword)
        editEpg = findViewById(R.id.editEpg)
        editUserAgent = findViewById(R.id.editUserAgent)
        urlSection = findViewById(R.id.urlSection)
        xtreamSection = findViewById(R.id.xtreamSection)
        fileSection = findViewById(R.id.fileSection)
        modeTabs = findViewById(R.id.modeTabs)
        modeM3u = findViewById(R.id.modeM3u)
        modeXtream = findViewById(R.id.modeXtream)
        modeFile = findViewById(R.id.modeFile)
        editTypeInfo = findViewById(R.id.editTypeInfo)
        editEpgHelp = findViewById(R.id.editEpgHelp)
        pickedFileName = findViewById(R.id.pickedFileName)
        editError = findViewById(R.id.editError)
        saveBtn = findViewById(R.id.saveProviderBtn)
        saveProgress = findViewById(R.id.saveProgress)
        editTitle = findViewById(R.id.editTitle)

        if (isTelevisionOrTablet()) {
            val content = findViewById<View>(R.id.editContent)
            content.layoutParams = FrameLayout.LayoutParams(620.dp, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
            }
        }

        providerId = intent.getLongExtra(EXTRA_PROVIDER_ID, 0L)
        val initialMode = intent.getStringExtra(EXTRA_MODE)?.let { runCatching { ProviderType.valueOf(it) }.getOrNull() } ?: ProviderType.M3U_URL

        findViewById<View>(R.id.backBtn).setOnClickListener { if (!saving) finish() }
        modeM3u.setOnClickListener { if (!saving) switchType(ProviderType.M3U_URL) }
        modeXtream.setOnClickListener { if (!saving) switchType(ProviderType.XTREAM) }
        modeFile.setOnClickListener { if (!saving) switchType(ProviderType.M3U_FILE) }
        findViewById<View>(R.id.pickFileBtn).setOnClickListener {
            if (!saving) {
                runCatching { pickFileLauncher.launch(arrayOf("*/*")) }
            }
        }
        saveBtn.setOnClickListener { save() }

        if (providerId > 0L) {
            editTitle.text = "Editar lista"
            modeTabs.visibility = View.GONE
            lifecycleScope.launch {
                val p = withContext(Dispatchers.IO) { AppGraph.repo.getProvider(providerId) }
                if (p == null) {
                    requireToast("La lista ya no existe")
                    finish()
                    return@launch
                }
                existing = p
                selectedType = p.type
                editName.setText(p.name)
                editUrl.setText(p.url)
                editServer.setText(p.url)
                editUsername.setText(p.username)
                editPassword.setText("")
                editEpg.setText(p.epgUrl)
                editUserAgent.setText(p.userAgent)
                if (p.type == ProviderType.M3U_FILE) {
                    pickedFileName.text = "Archivo actual: ${File(p.url).name}"
                }
                if (p.type == ProviderType.XTREAM) {
                    editPassword.hint = "Dejar en blanco para mantener la actual"
                }
                applyTypeUi()
            }
        } else {
            editTitle.text = "Añadir lista"
            selectedType = initialMode
            applyTypeUi()
        }
    }

    private fun switchType(type: ProviderType) {
        if (type == selectedType) return
        selectedType = type
        editError.visibility = View.GONE
        applyTypeUi()
    }

    private fun applyTypeUi() {
        modeM3u.isSelected = selectedType == ProviderType.M3U_URL
        modeXtream.isSelected = selectedType == ProviderType.XTREAM
        modeFile.isSelected = selectedType == ProviderType.M3U_FILE
        urlSection.showIf(selectedType == ProviderType.M3U_URL)
        xtreamSection.showIf(selectedType == ProviderType.XTREAM)
        fileSection.showIf(selectedType == ProviderType.M3U_FILE)
        val editing = providerId > 0L
        when (selectedType) {
            ProviderType.M3U_URL -> {
                editTypeInfo.text = if (editing) "Lista M3U por URL. Al guardar se volverá a descargar la lista." else
                    "Pega la URL de tu lista M3U / M3U8. Si la lista incluye cabecera url-tvg, la guía EPG se detectará automáticamente."
                editEpgHelp.text = "Opcional. Si la lista ya incluye url-tvg puedes dejarlo vacío."
            }
            ProviderType.XTREAM -> {
                editTypeInfo.text = if (editing) "Cuenta Xtream Codes. Al guardar se volverán a cargar canales, películas, series y guía." else
                    "Introduce la URL y el puerto de tu proveedor Xtream Codes y tus credenciales. Se cargarán canales, películas, series y guía EPG."
                editEpgHelp.text = "Opcional. Si lo dejas vacío se usará automáticamente la guía XMLTV del servidor Xtream."
            }
            ProviderType.M3U_FILE -> {
                editTypeInfo.text = if (editing) "Lista M3U importada desde un archivo. Elige otro archivo solo si quieres reemplazarlo." else
                    "Elige un archivo .m3u o .m3u8 guardado en el dispositivo. Se copiará a la app para que siga disponible aunque muevas el original."
                editEpgHelp.text = "Opcional. Si el archivo incluye url-tvg puedes dejarlo vacío."
            }
        }
    }

    private fun onFilePicked(uri: Uri) {
        val (name, size) = queryFileInfo(uri)
        pickedUri = uri
        pickedDisplayName = name
        pickedFileName.text = if (size > 0) "$name · ${formatBytes(size)}" else name
        editError.visibility = View.GONE
    }

    private fun queryFileInfo(uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "lista.m3u"
        var size = -1L
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && !c.isNull(nameIdx)) name = c.getString(nameIdx)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx)
                }
            }
        } catch (_: Exception) {
        }
        return name to size
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> String.format(Locale.forLanguageTag("es"), "%.1f MB", bytes / 1_048_576f)
        bytes >= 1024 -> String.format(Locale.forLanguageTag("es"), "%.0f KB", bytes / 1024f)
        else -> "$bytes B"
    }

    private fun fail(message: String, field: EditText? = null) {
        editError.text = message
        editError.visibility = View.VISIBLE
        field?.requestFocus()
    }

    private fun setSaving(value: Boolean) {
        saving = value
        saveBtn.isEnabled = !value
        saveBtn.alpha = if (value) 0.6f else 1f
        saveBtn.text = if (value) "Guardando…" else "Guardar y cargar lista"
        saveProgress.showIf(value)
    }

    private fun ensureScheme(raw: String): String {
        val t = raw.trim()
        return if (t.startsWith("http://", true) || t.startsWith("https://", true)) t else "http://$t"
    }

    private fun save() {
        if (saving) return
        editError.visibility = View.GONE
        val nameInput = editName.text?.toString()?.trim().orEmpty()
        val epgInput = editEpg.text?.toString()?.trim().orEmpty()
        val uaInput = editUserAgent.text?.toString()?.trim().orEmpty()
        val usernameInput = editUsername.text?.toString()?.trim().orEmpty()
        val passwordInput = editPassword.text?.toString().orEmpty()
        val editing = existing

        var finalUrl = ""
        var finalPassword: String? = null

        when (selectedType) {
            ProviderType.M3U_URL -> {
                val raw = editUrl.text?.toString()?.trim().orEmpty()
                if (raw.isEmpty()) return fail("Introduce la URL de tu lista M3U.", editUrl)
                if (!UrlUtils.isValidHttpUrl(raw)) return fail("La URL no parece válida. Ejemplo: https://servidor.com/lista.m3u", editUrl)
                finalUrl = ensureScheme(raw)
            }
            ProviderType.XTREAM -> {
                val serverRaw = editServer.text?.toString()?.trim().orEmpty()
                if (serverRaw.isEmpty()) return fail("Introduce la URL o IP del servidor Xtream.", editServer)
                if (!UrlUtils.isValidHttpUrl(serverRaw)) return fail("El servidor no parece una URL válida. Ejemplo: http://servidor.com:8080", editServer)
                finalUrl = UrlUtils.normalizeServerUrl(serverRaw)
                if (usernameInput.isEmpty()) return fail("Introduce el usuario de tu cuenta Xtream.", editUsername)
                if (passwordInput.isBlank()) {
                    if (editing == null || editing.password.isBlank()) return fail("Introduce la contraseña de tu cuenta Xtream.", editPassword)
                    finalPassword = null // keep stored password
                } else {
                    finalPassword = passwordInput
                }
            }
            ProviderType.M3U_FILE -> {
                if (pickedUri == null && editing == null) return fail("Elige un archivo .m3u o .m3u8.")
                finalUrl = editing?.url.orEmpty()
            }
        }
        if (epgInput.isNotEmpty() && !UrlUtils.isValidHttpUrl(epgInput)) {
            return fail("La URL de la guía EPG no parece válida. Ejemplo: https://servidor.com/epg.xml.gz", editEpg)
        }
        val epgFinal = if (epgInput.isEmpty()) "" else ensureScheme(epgInput)

        val name = nameInput.ifEmpty {
            when (selectedType) {
                ProviderType.XTREAM -> runCatching { finalUrl.substringAfter("://").substringBefore('/') }.getOrNull().orEmpty().ifEmpty { "Xtream" }
                ProviderType.M3U_URL -> runCatching { finalUrl.substringAfterLast('/').substringBefore('?').substringBeforeLast('.') }.getOrNull().orEmpty().ifEmpty { "Lista M3U" }
                ProviderType.M3U_FILE -> (pickedDisplayName ?: editing?.name ?: "Lista M3U").substringBeforeLast('.')
            }
        }.take(60)

        setSaving(true)
        lifecycleScope.launch {
            try {
                if (selectedType == ProviderType.M3U_FILE && pickedUri != null) {
                    val internalUrl = withContext(Dispatchers.IO) { copyPlaylistToInternal(pickedUri!!) }
                    // Replace a previous local file if the provider is being edited
                    if (editing != null && editing.isFile && editing.url != internalUrl) {
                        runCatching { File(editing.url).delete() }
                    }
                    finalUrl = internalUrl
                }
                val targetId: Long
                if (editing != null) {
                    withContext(Dispatchers.IO) {
                        AppGraph.repo.updateProviderConfig(
                            id = editing.id, name = name, type = selectedType, url = finalUrl,
                            username = if (selectedType == ProviderType.XTREAM) usernameInput else "",
                            newPassword = finalPassword,
                            epgUrl = epgFinal, userAgent = uaInput,
                        )
                    }
                    targetId = editing.id
                } else {
                    targetId = withContext(Dispatchers.IO) {
                        AppGraph.repo.insertProvider(
                            Provider(
                                name = name, type = selectedType, url = finalUrl,
                                username = if (selectedType == ProviderType.XTREAM) usernameInput else "",
                                password = if (selectedType == ProviderType.XTREAM) passwordInput else "",
                                epgUrl = epgFinal, userAgent = uaInput,
                            )
                        )
                    }
                    AppGraph.setActiveProvider(targetId)
                    AppGraph.prefs.pendingOpenLive = true
                }
                AppGraph.notifyLibraryChanged()
                AppGraph.refreshManager.refresh(targetId, AppGraph.prefs.autoEpg)
                setResult(Activity.RESULT_OK)
                finish()
            } catch (t: Throwable) {
                setSaving(false)
                fail(t.message?.takeIf { it.isNotBlank() } ?: "No se pudo guardar la lista. Inténtalo de nuevo.")
            }
        }
    }

    private fun copyPlaylistToInternal(uri: Uri): String {
        val dir = File(filesDir, "playlists").apply { mkdirs() }
        val dest = File(dir, "provider_${UUID.randomUUID()}.m3u")
        val maxBytes = 150L * 1024 * 1024
        try {
            val input = contentResolver.openInputStream(uri) ?: throw IOException("No se pudo abrir el archivo seleccionado.")
            var total = 0L
            input.use { ins ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > maxBytes) throw IOException("El archivo es demasiado grande (máximo 150 MB).")
                        out.write(buf, 0, n)
                    }
                }
            }
            if (total == 0L) throw IOException("El archivo está vacío.")
            return dest.absolutePath
        } catch (t: Throwable) {
            runCatching { dest.delete() }
            throw t
        }
    }

    private fun requireToast(message: String) {
        runCatching { toast(message) }
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val EXTRA_PROVIDER_ID = "provider_id"
    }
}
