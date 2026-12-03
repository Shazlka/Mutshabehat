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
import com.shazlka.qiraat.cloud.LiveSync
import com.shazlka.qiraat.cloud.ProgressDataset
import com.shazlka.qiraat.cloud.CloudAccountScreen
import com.shazlka.qiraat.reader.ReaderScreen
import com.shazlka.qiraat.reader.ReaderState
import com.shazlka.qiraat.reader.ReaderViewModel
import com.shazlka.qiraat.ui.QiraatTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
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
                        cloudAccount.flushPendingSync(model)
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
            LaunchedEffect(model, preparing) {
                if (accountId == null || preparing) return@LaunchedEffect
                repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    snapshotFlow { model.state }.first { it is ReaderState.Ready }
                    LiveSync.withSourceSync(
                        syncKhatma = {
                            val ok = cloudAccount.sync(model, dataset = ProgressDataset.KHATMA)
                            when {
                                ProgressDataset.KHATMA in cloudAccount.conflicts -> false to LiveSync.CONFLICT
                                !ok -> false to (cloudAccount.error ?: LiveSync.FAILED)
                                else -> true to null
                            }
                        },
                        schedule = { dataset, delayMs, coalesce ->
                            cloudAccount.scheduleSync(model, dataset, delayMs, coalesce)
                        },
                        flush = { cloudAccount.flushPendingSync(model) },
                        screenSync = { dataset -> cloudAccount.syncOnScreenAppear(model, dataset) },
                    ) {
                        while (isActive) {
                            cloudAccount.sync(model)
                            delay(cloudAccount.liveSyncIntervalMs)
                        }
                    }
                }
            }
            key(accountId) {
                QiraatTheme {
                    if (preparing && model.state is ReaderState.Ready) {
                        CloudAccountScreen(model, isSetup = true, onBack = {})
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

    private fun handleCallback(intent: Intent) {
        val uri = intent.data ?: return
        lifecycleScope.launch { cloudAccount.finishSignIn(uri) }
        setIntent(Intent(this, MainActivity::class.java))
    }
}
