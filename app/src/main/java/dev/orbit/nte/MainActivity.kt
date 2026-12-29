package dev.orbit.nte

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import androidx.core.net.toUri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import android.widget.Toast

class MainActivity:ComponentActivity() {
    private lateinit var store:Store
    private var overlays by mutableStateOf(false)
    private var games by mutableStateOf(mapOf<String,String>())
    private val projection=registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if(result.resultCode==Activity.RESULT_OK && result.data!=null) {
            startForegroundService(Intent(this,ScreenService::class.java).putExtra("token",result.data))
        } else Live.report("未授权屏幕共享，可随时重试")
    }
    private val notification=registerForActivityResult(ActivityResultContracts.RequestPermission()) { share() }
    private fun share() {
        val manager=getSystemService(MediaProjectionManager::class.java)
        val request=if(Build.VERSION.SDK_INT>=34)
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            else manager.createScreenCaptureIntent()
        projection.launch(request)
    }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Diagnostics.cleanup(this)
        store=Store(this)
        setContent {
            val rev by Live.revisions.collectAsState()
            val cfg=remember(rev) { store.load() }
            Orbit(cfg,games,overlays,remember(rev) { store.marks(cfg.pkg) },
                save={ store.save(it); ScreenService.active?.reset() },
                remove={ store.clear(cfg.pkg,it); ScreenService.active?.reset() },
                onAction={ action ->
                    runCatching {
                        when(action) {
                            "access" -> startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            "float" -> startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,"package:$packageName".toUri()))
                            "share" -> if(Build.VERSION.SDK_INT>=33 && !getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled())
                                notification.launch(android.Manifest.permission.POST_NOTIFICATIONS) else share()
                            "stop" -> ScreenService.active?.stopSelf()
                            "game" -> startActivity(requireNotNull(packageManager.getLaunchIntentForPackage(cfg.pkg)))
                            "pause" -> ScreenService.active?.pause()
                        }
                    }.onFailure { Toast.makeText(this,"无法打开，请在系统设置中检查权限和游戏版本",Toast.LENGTH_LONG).show() }
                })
        }
    }
    @Suppress("DEPRECATION")
    override fun onResume() {
        super.onResume()
        overlays=Settings.canDrawOverlays(this)
        games=packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { (pkg,label) -> pkg!=packageName && (pkg.startsWith("com.hottagames.yh.") ||
                label.trim() in setOf("异环","異環") || label.startsWith("Neverness to Everness",true)
                || label.equals("NTE",true)) }.toMap()
        if(games.size==1 && store.load().pkg !in games) {
            store.save(store.load().copy(pkg=games.keys.first()))
            ScreenService.active?.reset()
        }
    }
}

