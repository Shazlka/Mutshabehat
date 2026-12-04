package com.shazlka.qiraat

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shazlka.qiraat.cloud.CloudAccount
import com.shazlka.qiraat.cloud.CloudAccountScreen
import com.shazlka.qiraat.cloud.LiveSync
import com.shazlka.qiraat.reader.ReaderScreen
import com.shazlka.qiraat.reader.ReaderState
import com.shazlka.qiraat.reader.ReaderViewModel
import com.shazlka.qiraat.ui.QiraatTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val cloudAccount by lazy { CloudAccount.get(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        handleCallback(intent)
        setContent {
            val accountId = cloudAccount.id
            val owner = remember(accountId) {
                object : ViewModelStoreOwner {
                    override val viewModelStore = ViewModelStore()
                }
            }
            DisposableEffect(owner) {
                onDispose { owner.viewModelStore.clear() }
            }
            val model: ReaderViewModel = viewModel(
                viewModelStoreOwner = owner,
                factory = ViewModelProvider.AndroidViewModelFactory.getInstance(application),
            )
            val preparing = cloudAccount.preparing
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner, model, accountId, preparing) {
                if (accountId == null || preparing) return@DisposableEffect onDispose {}
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_PAUSE) {
                        model.flushDwellForBackground()
                        LiveSync.flushPending()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
            LaunchedEffect(model, accountId, preparing) {
                if (accountId == null || preparing) return@LaunchedEffect
                repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    snapshotFlow { model.state }.first { it is ReaderState.Ready }
                    try {
                        LiveSync.loop(cloudAccount, model)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Throwable) {
                        // SyncEngine already surfaces sync errors on cloudAccount.
                    }
                }
            }
            key(accountId) {
                QiraatTheme {
                    if (preparing && model.state is ReaderState.Ready) {
                        CloudAccountScreen(model, isSetup = true, onBack = { model.finishCloudSetup() })
                    } else {
                        ReaderScreen(model)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleCallback(intent)
    }

    private fun handleCallback(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme == "com.shazlka.qiraat" && uri.host == "cloud" &&
            (uri.path == "/callback" || uri.path?.startsWith("/callback") == true)
        ) {
            lifecycleScope.launch {
                runCatching { cloudAccount.finishSignIn(uri) }
            }
            setIntent(Intent(this, MainActivity::class.java))
        }
    }
}
