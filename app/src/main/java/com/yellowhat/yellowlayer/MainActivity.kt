package com.yellowhat.yellowlayer

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.yellowhat.yellowlayer.ui.theme.YellowLayerTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.amnezia.awg.GoBackend
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

data class SavedBundle(
    val id: String,
    val name: String,
    val bundle: String
)

private object BundleStore {
    private const val PREFS = "yellowlayer_bundles"
    private const val KEY_ITEMS = "items"
    private const val KEY_SELECTED_ID = "selected_id"

    fun load(context: Context): List<SavedBundle> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ITEMS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val id = obj.optString("id")
                    val name = obj.optString("name")
                    val bundle = obj.optString("bundle")
                    if (id.isNotBlank() && bundle.isNotBlank()) {
                        add(SavedBundle(id = id, name = name.ifBlank { "Профиль" }, bundle = bundle))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveAll(context: Context, items: List<SavedBundle>) {
        val arr = JSONArray()
        for (item in items) {
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("bundle", item.bundle)
                }
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ITEMS, arr.toString())
            .apply()
    }

    fun loadSelectedId(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SELECTED_ID, null)

    fun saveSelectedId(context: Context, id: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .apply {
                if (id == null) remove(KEY_SELECTED_ID) else putString(KEY_SELECTED_ID, id)
            }
            .apply()
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            YellowLayerTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    VpnConnectRoute(modifier = Modifier.padding(innerPadding))
                }
            }
        }
    }
}

@Composable
fun VpnConnectRoute(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val connected by AwgVpnService.isRunning.collectAsState()
    val status by AwgVpnService.statusText.collectAsState()

    var savedBundles by remember { mutableStateOf(BundleStore.load(context)) }
    var selectedId by rememberSaveable { mutableStateOf(BundleStore.loadSelectedId(context)) }

    val initialSelected = remember {
        savedBundles.firstOrNull { it.id == selectedId }
    }
    var profileName by rememberSaveable { mutableStateOf(initialSelected?.name ?: "") }
    var bundle by rememberSaveable { mutableStateOf(initialSelected?.bundle ?: "") }

    fun saveCurrentBundle() {
        val trimmedBundle = bundle.trim()
        if (trimmedBundle.isEmpty()) return

        val existing = savedBundles.firstOrNull { it.bundle == trimmedBundle }
        val resolvedName = profileName.trim().ifEmpty {
            existing?.name ?: "Профиль ${savedBundles.size + 1}"
        }

        val updatedList: List<SavedBundle>
        val newSelectedId: String
        if (existing != null) {
            newSelectedId = existing.id
            updatedList = savedBundles.map {
                if (it.id == existing.id) it.copy(name = resolvedName) else it
            }
        } else {
            val created = SavedBundle(
                id = UUID.randomUUID().toString(),
                name = resolvedName,
                bundle = trimmedBundle
            )
            newSelectedId = created.id
            updatedList = listOf(created) + savedBundles
        }

        savedBundles = updatedList
        selectedId = newSelectedId
        profileName = resolvedName
        bundle = trimmedBundle
        BundleStore.saveAll(context, updatedList)
        BundleStore.saveSelectedId(context, newSelectedId)
    }

    fun selectBundle(item: SavedBundle) {
        selectedId = item.id
        profileName = item.name
        bundle = item.bundle
        BundleStore.saveSelectedId(context, item.id)
    }

    fun deleteBundle(item: SavedBundle) {
        val updated = savedBundles.filterNot { it.id == item.id }
        savedBundles = updated
        BundleStore.saveAll(context, updated)
        if (selectedId == item.id) {
            selectedId = null
            BundleStore.saveSelectedId(context, null)
        }
    }

    fun startVpn() {
        val intent = Intent(context, AwgVpnService::class.java).apply {
            action = AwgVpnService.ACTION_CONNECT
            putExtra(AwgVpnService.EXTRA_BUNDLE, bundle.trim())
        }
        context.startService(intent)
    }

    fun stopVpn() {
        val intent = Intent(context, AwgVpnService::class.java).apply {
            action = AwgVpnService.ACTION_DISCONNECT
        }
        context.startService(intent)
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            startVpn()
        }
    }

    VpnConnectScreen(
        profileName = profileName,
        onProfileNameChange = { profileName = it },
        bundle = bundle,
        onBundleChange = {
            bundle = it
            if (selectedId != null && savedBundles.none { b -> b.id == selectedId && b.bundle == it.trim() }) {
                selectedId = null
            }
        },
        savedBundles = savedBundles,
        selectedId = selectedId,
        onSaveBundle = ::saveCurrentBundle,
        onSelectBundle = ::selectBundle,
        onDeleteBundle = ::deleteBundle,
        connected = connected,
        status = status,
        onToggle = {
            if (!connected) {
                val prepIntent = VpnService.prepare(context)
                if (prepIntent != null) {
                    vpnPermissionLauncher.launch(prepIntent)
                } else {
                    startVpn()
                }
            } else {
                stopVpn()
            }
        },
        modifier = modifier
    )
}

@Composable
fun VpnConnectScreen(
    profileName: String,
    onProfileNameChange: (String) -> Unit,
    bundle: String,
    onBundleChange: (String) -> Unit,
    savedBundles: List<SavedBundle>,
    selectedId: String?,
    onSaveBundle: () -> Unit,
    onSelectBundle: (SavedBundle) -> Unit,
    onDeleteBundle: (SavedBundle) -> Unit,
    connected: Boolean,
    status: String,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedTextField(
            value = profileName,
            onValueChange = onProfileNameChange,
            label = { Text("Название (необязательно)") },
            enabled = !connected,
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = bundle,
            onValueChange = onBundleChange,
            label = { Text("Bundle") },
            enabled = !connected,
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onSaveBundle,
                enabled = !connected && bundle.isNotBlank(),
                modifier = Modifier.weight(1f)
            ) {
                Text("Сохранить")
            }

            Button(
                onClick = onToggle,
                enabled = connected || bundle.isNotBlank(),
                modifier = Modifier.weight(1f)
            ) {
                Text(if (connected) "Отключиться" else "Подключиться")
            }
        }

        Text(
            text = status,
            style = MaterialTheme.typography.bodyMedium
        )

        if (savedBundles.isNotEmpty()) {
            Text(
                text = "Сохранённые бандлы:",
                style = MaterialTheme.typography.titleSmall
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(savedBundles, key = { it.id }) { item ->
                    val isSelected = item.id == selectedId
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !connected) { onSelectBundle(item) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = item.bundle,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            TextButton(
                                onClick = { onDeleteBundle(item) },
                                enabled = !connected
                            ) {
                                Text("Удалить")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun VpnConnectPreview() {
    YellowLayerTheme {
        VpnConnectScreen(
            profileName = "чех",
            onProfileNameChange = {},
            bundle = "pQExODUu...",
            onBundleChange = {},
            savedBundles = listOf(
                SavedBundle("1", "чех", "крч бандл")
            ),
            selectedId = "1",
            onSaveBundle = {},
            onSelectBundle = {},
            onDeleteBundle = {},
            connected = false,
            status = "Статус: отключено",
            onToggle = {}
        )
    }
}

class AwgVpnService : VpnService() {

    private val tunnelHandle = AtomicInteger(-1)
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    private var stopRequested = false

    companion object {
        const val ACTION_CONNECT = "com.yellowhat.yellowlayer.CONNECT"
        const val ACTION_DISCONNECT = "com.yellowhat.yellowlayer.DISCONNECT"
        const val EXTRA_BUNDLE = "bundle"

        val isRunning = MutableStateFlow(false)
        val statusText = MutableStateFlow("Статус: отключено")

        init {
            System.loadLibrary("yellowlayer")
            System.loadLibrary("wg-go")
        }
    }

    private external fun nativePrepareTunnel(bundle: String): Array<String>?
    private external fun nativeDisconnect()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT) {
            disconnectAndStop()
            return START_NOT_STICKY
        }

        val bundle = intent?.getStringExtra(EXTRA_BUNDLE)?.trim().orEmpty()
        if (bundle.isEmpty()) {
            statusText.value = "Ошибка: пустой bundle"
            stopSelf()
            return START_NOT_STICKY
        }

        stopRequested = false

        executor.execute {
            if (stopRequested || tunnelHandle.get() >= 0) return@execute
            try {
                statusText.value = "Подключение по bundle..."
                val res = nativePrepareTunnel(bundle)
                    ?: error("client_prepare_android вернул null")

                if (stopRequested) return@execute

                val parts = res[0].split("/")
                val addr = parts[0]
                val prefix = parts.getOrNull(1)?.toIntOrNull() ?: 24
                val uapiConfig = res[1]

                val pfd = Builder()
                    .setSession("YellowLayer-AWG")
                    .addAddress(addr, prefix)
                    .addRoute("0.0.0.0", 0)
                    .addDnsServer("1.1.1.1")
                    .setMtu(1280)
                    .addDisallowedApplication(packageName)
                    .establish() ?: error("Builder.establish() вернул null")

                if (stopRequested) {
                    runCatching { pfd.close() }
                    return@execute
                }

                val handle = GoBackend.awgTurnOn("awg0", pfd.detachFd(), uapiConfig)
                if (handle < 0) error("awgTurnOn вернул код $handle")

                tunnelHandle.set(handle)
                val sockFd = GoBackend.awgGetSocketV4(handle)
                if (sockFd >= 0) protect(sockFd)

                isRunning.value = true
                statusText.value = "Подключено: $addr"
            } catch (t: Throwable) {
                Log.e("AwgVpnService", "VPN start failed", t)
                statusText.value = "Ошибка: ${t.javaClass.simpleName}: ${t.message}"
                isRunning.value = false
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun disconnectAndStop() {
        stopRequested = true
        executor.execute {
            closeTunnelSync()
            stopSelf()
        }
    }

    private fun closeTunnelSync() {
        val handle = tunnelHandle.getAndSet(-1)
        if (handle >= 0) {
            runCatching { nativeDisconnect() }
                .onFailure { Log.w("AwgVpnService", "nativeDisconnect failed", it) }
            runCatching { GoBackend.awgTurnOff(handle) }
                .onFailure { Log.e("AwgVpnService", "awgTurnOff failed", it) }
        }
        isRunning.value = false
        statusText.value = "Статус: отключено"
    }

    override fun onRevoke() {
        disconnectAndStop()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopRequested = true
        closeTunnelSync()
        executor.shutdownNow()
        super.onDestroy()
    }
}