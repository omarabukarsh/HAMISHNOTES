package com.hamishnotes.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.revenuecat.purchases.CustomerInfo
import com.revenuecat.purchases.Package
import com.revenuecat.purchases.PurchasesError
import com.revenuecat.purchases.customercenter.CustomerCenterListener
import com.revenuecat.purchases.models.StoreTransaction
import com.revenuecat.purchases.ui.revenuecatui.PaywallDialogOptions
import com.revenuecat.purchases.ui.revenuecatui.PaywallListener
import com.revenuecat.purchases.ui.revenuecatui.customercenter.CustomerCenter
import com.revenuecat.purchases.ui.revenuecatui.customercenter.CustomerCenterOptions
import com.revenuecat.purchases.ui.revenuecatui.utils.Resumable
import kotlinx.coroutines.launch
import com.revenuecat.purchases.ui.revenuecatui.PaywallDialog as RcPaywallDialog

/**
 * شاشة الاشتراك (Paywall) من RevenueCat لعرض «default» الحالي (الحزمة السنوية، المنتج yearly).
 * تصميمها ونصوصها وأسعارها تُدار من لوحة RevenueCat ← Paywalls، دون تحديث التطبيق.
 *
 * قبل الشراء أو الاستعادة: نسخة المتجر تطلب الدخول بـ Google وتربط RevenueCat بالحساب (Premium.readyToBuy)،
 * فلا يُشترى اشتراك على مستخدم مجهول. بعد الشراء: الخادم يتحقق ويصدر القسيمة (Premium.onPaywallPurchase).
 */
@Composable
fun RevenueCatPaywall(onDismiss: () -> Unit) {
    val activity = LocalContext.current.findActivity()
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismiss)
    val options = remember(activity) {
        val listener = object : PaywallListener {
            override fun onPurchasePackageInitiated(rcPackage: Package, resume: Resumable) {
                scope.launch { resume.resume(Premium.readyToBuy(activity)) }
            }

            override fun onRestoreInitiated(resume: Resumable) {
                scope.launch { resume.resume(Premium.readyToBuy(activity)) }
            }

            override fun onPurchaseCompleted(customerInfo: CustomerInfo, storeTransaction: StoreTransaction) =
                Premium.onPaywallPurchase(customerInfo, storeTransaction)

            override fun onPurchaseError(error: PurchasesError) = Premium.onPaywallError(error)

            override fun onRestoreCompleted(customerInfo: CustomerInfo) = Premium.onPaywallRestore(customerInfo)

            override fun onRestoreError(error: PurchasesError) = Premium.onPaywallError(error)
        }
        PaywallDialogOptions.Builder()
            .setDismissRequest { dismiss() }
            .setShouldDisplayDismissButton(true)
            .setListener(listener)
            .build()
    }
    RcPaywallDialog(options)
}

/**
 * مركز العملاء (Customer Center) من RevenueCat: تفاصيل الاشتراك، الإلغاء، تغيير الخطة، الاستعادة، وطلب الدعم.
 * يُفتح من الإعدادات ← الحساب ← «إدارة» لمن لديه Premium. محتواه يُضبط من لوحة RevenueCat ← Customer Center.
 */
@Composable
fun RevenueCatCustomerCenter(onDismiss: () -> Unit) {
    val options = remember {
        CustomerCenterOptions.Builder()
            .setListener(object : CustomerCenterListener {
                override fun onRestoreCompleted(customerInfo: CustomerInfo) = Premium.onPaywallRestore(customerInfo)
                override fun onRestoreFailed(error: PurchasesError) = Premium.onPaywallError(error)
            })
            .build()
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            CustomerCenter(Modifier.fillMaxSize(), options, onDismiss)
        }
    }
}
