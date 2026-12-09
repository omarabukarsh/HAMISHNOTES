package androidx.activity.compose

import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/** لا يوجد زر رجوع في iPad. */
@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {}

class ManagedActivityResultLauncher<I, O> internal constructor(
    private val contract: ActivityResultContract<I, O>,
    private val callback: () -> (O) -> Unit,
) {
    fun launch(input: I) = contract.launch(input) { callback()(it) }
    fun launch(input: I, options: Any?) = launch(input)
    fun unregister() {}
}

@Composable
fun <I, O> rememberLauncherForActivityResult(contract: ActivityResultContract<I, O>, onResult: (O) -> Unit): ManagedActivityResultLauncher<I, O> {
    val cb = rememberUpdatedState(onResult)
    return remember(contract) { ManagedActivityResultLauncher(contract) { cb.value } }
}
