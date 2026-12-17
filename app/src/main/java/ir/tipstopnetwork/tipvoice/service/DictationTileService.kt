package ir.tipstopnetwork.tipvoice.service

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import ir.tipstopnetwork.tipvoice.TipVoiceApp
import ir.tipstopnetwork.tipvoice.data.AppSettings
import ir.tipstopnetwork.tipvoice.data.ProfileRouting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class DictationTileService : TileService() {

    private var tileScope: CoroutineScope? = null

    override fun onStartListening() {
        super.onStartListening()
        tileScope?.cancel()
        tileScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        tileScope?.launch {
            val settings = (application as TipVoiceApp).settingsRepository.getSettings()
            syncTileState(subtitleFor(settings))
        }
    }

    override fun onStopListening() {
        tileScope?.cancel()
        tileScope = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val scope = tileScope ?: CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val repo = (application as TipVoiceApp).settingsRepository

        scope.launch {
            val settings = repo.getSettings()
            if (!FloatingBubbleService.isRunning.value) {
                FloatingBubbleService.start(this@DictationTileService)
                syncTileState(subtitleFor(settings), activeOverride = true)
            } else if (settings.enabledProfiles.size >= 2) {
                val next = repo.cycleActiveProfile()
                val updated = repo.getSettings()
                val nextName = next?.name ?: "Default"
                Toast.makeText(applicationContext, "Profile: $nextName", Toast.LENGTH_SHORT).show()
                syncTileState(subtitleFor(updated), activeOverride = true)
            } else {
                FloatingBubbleService.stop(this@DictationTileService)
                syncTileState(subtitleFor(settings), activeOverride = false)
            }
        }
    }

    private fun subtitleFor(settings: AppSettings): String {
        val badge = ProfileRouting.badge(settings)
        val name = settings.activeProfile?.name.orEmpty()
        return when {
            badge.equals("Auto", ignoreCase = true) -> listOf(name, "Auto").filter { it.isNotEmpty() }.joinToString(" · ")
            badge.isNotEmpty() && name.isNotEmpty() -> "$name · $badge"
            name.isNotEmpty() -> name
            badge.isNotEmpty() -> badge
            else -> "No profile"
        }
    }

    private fun syncTileState(subtitle: String?, activeOverride: Boolean? = null) {
        val tile = qsTile ?: return
        val isActive = activeOverride ?: FloatingBubbleService.isRunning.value
        tile.state = if (isActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = subtitle?.ifBlank { null } ?: "No profile"
        }
        tile.updateTile()
    }
}
