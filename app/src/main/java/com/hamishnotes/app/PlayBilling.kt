package com.hamishnotes.app

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryPurchasesParams
import com.revenuecat.purchases.CacheFetchPolicy
import com.revenuecat.purchases.CustomerInfo
import com.revenuecat.purchases.LogLevel
import com.revenuecat.purchases.Package
import com.revenuecat.purchases.PurchaseParams
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.PurchasesConfiguration
import com.revenuecat.purchases.PurchasesErrorCode
import com.revenuecat.purchases.PurchasesException
import com.revenuecat.purchases.PurchasesTransactionException
import com.revenuecat.purchases.awaitCustomerInfo
import com.revenuecat.purchases.awaitLogIn
import com.revenuecat.purchases.awaitLogOut
import com.revenuecat.purchases.awaitOfferings
import com.revenuecat.purchases.awaitPurchase
import com.revenuecat.purchases.awaitRestore
import com.revenuecat.purchases.interfaces.UpdatedCustomerInfoListener
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * الاشتراك عبر RevenueCat (فوق Google Play Billing): منتج سنوي واحد مع تجربة مجانية،
 * في عرض RevenueCat الحالي (Offering «default»، حزمة سنوية).
 *
 * معرّف المستخدم في RevenueCat = معرّف المستخدم في Supabase، فيُربط الاشتراك بالحساب.
 * التطبيق لا يقرر وحده أن الاشتراك فعّال: الخادم (دالة license) يسأل RevenueCat، ويفحص Play Integrity،
 * ثم يصدر القسيمة الموقّعة.
 *
 * حالة الحق «premium» (entitlement) تأتي من CustomerInfo: يرسلها RevenueCat عند كل تغيّر (شراء، تجديد، انتهاء)
 * عبر UpdatedCustomerInfoListener. في نسخ التجربة (مفتاح Test Store) هي مصدر Premium مباشرة؛ في نسخة المتجر
 * هي إشارة فقط تجعل التطبيق يطلب قسيمة جديدة من الخادم فورًا.
 *
 * عميل Google Play Billing المباشر هنا للقراءة فقط (رمز الشراء الحالي): الخادم يحتاجه ليلغي التجديد
 * عند حذف الحساب، لأن RevenueCat لا يملك أمر إلغاء لاشتراكات Google Play.
 */
internal object PlayBilling {
    sealed interface BuyResult {
        /** اكتمل الشراء. token: رمز شراء Google Play (قد يكون null نادرًا). */
        data class Bought(val token: String?) : BuyResult
        data object Cancelled : BuyResult
        /** هذا الاشتراك مربوط بحساب آخر في RevenueCat. */
        data object OtherAccount : BuyResult
        /** لا خدمات Google Play، أو RevenueCat غير مُعدّ، أو لا منتج. */
        data object Unavailable : BuyResult
        data object Failed : BuyResult
    }

    enum class RestoreResult { OK, OTHER_ACCOUNT, FAILED }

    /** معرّف الحق (entitlement) في لوحة RevenueCat، ويضم المنتج السنوي «yearly». */
    const val ENTITLEMENT = "premium"

    /** هل الحق «premium» فعّال في آخر CustomerInfo من RevenueCat. */
    var entitled by mutableStateOf(false)
        private set
    /** يُستدعى عند تغيّر الحق (على الخيط الرئيسي). */
    var onEntitlementChanged: ((Boolean) -> Unit)? = null

    fun hasPremium(info: CustomerInfo): Boolean = info.entitlements.active[ENTITLEMENT] != null

    /** يحدّث الحالة من CustomerInfo (من المستمع، أو من نتيجة شراء/استعادة). */
    fun apply(info: CustomerInfo) {
        val now = hasPremium(info)
        if (now != entitled) {
            entitled = now
            onEntitlementChanged?.invoke(now)
        }
    }

    private var reader: BillingClient? = null
    private var pkg: Package? = null

    /** السعر السنوي كما تعرضه Google Play بعملة المستخدم (مثل "US$4.00")؛ null قبل التحميل. */
    var price by mutableStateOf<String?>(null)
        private set
    /** هل التجربة المجانية متاحة لهذا الحساب (لا تُعرض لمن جرّبها من قبل). */
    var trialAvailable by mutableStateOf(true)
        private set
    var busy by mutableStateOf(false)
        private set

    val configured: Boolean get() = BuildConfig.REVENUECAT_API_KEY.isNotBlank() && Purchases.isConfigured

    fun init(context: Context) {
        if (BuildConfig.REVENUECAT_API_KEY.isBlank() || Purchases.isConfigured) return
        // مفتاح Test Store (test_) يجعل RevenueCat يغلق التطبيق في نسخ release، فيُستخدم في نسخ debug فقط
        if (BuildConfig.REVENUECAT_API_KEY.startsWith("test_") && !BuildConfig.DEBUG) return
        val c = context.applicationContext
        try {
            // سجلات مفصّلة في نسخ التجربة فقط
            Purchases.logLevel = if (BuildConfig.TEST_PREMIUM) LogLevel.DEBUG else LogLevel.WARN
            Purchases.configure(
                PurchasesConfiguration.Builder(c, BuildConfig.REVENUECAT_API_KEY)
                    .appUserID(Cloud.userId)
                    .build()
            )
            // كل تغيّر في الاشتراك (ومنها القيمة المخزّنة عند الإعداد) يصل هنا
            Purchases.sharedInstance.updatedCustomerInfoListener = UpdatedCustomerInfoListener { apply(it) }
        } catch (t: Throwable) {
            // جهاز بلا خدمات Google أو خطأ في الإعداد: المجاني يعمل كما هو
            return
        }
        reader = BillingClient.newBuilder(c)
            // للقراءة فقط: الشراء نفسه يمر عبر RevenueCat
            .setListener { _, _ -> }
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .enableAutoServiceReconnection()
            .build()
    }

    /** يربط RevenueCat بالحساب الحالي في Supabase (أو مستخدم مجهول عند الخروج). */
    suspend fun syncUser(userId: String?) {
        if (!configured) return
        val p = Purchases.sharedInstance
        try {
            if (userId != null) {
                if (p.appUserID != userId) p.awaitLogIn(userId)
            } else if (!p.isAnonymous) {
                p.awaitLogOut()
            }
        } catch (e: Throwable) {
        }
        // الأسعار والتجربة تختلف بحسب الحساب
        pkg = null
        refreshCustomerInfo()
    }

    /** يجلب CustomerInfo (من الذاكرة إن كانت حديثة) ويحدّث حالة الحق. */
    suspend fun refreshCustomerInfo(fetch: Boolean = false): CustomerInfo? {
        if (!configured) return null
        return try {
            Purchases.sharedInstance.awaitCustomerInfo(if (fetch) CacheFetchPolicy.FETCH_CURRENT else CacheFetchPolicy.CACHED_OR_FETCHED)
                .also { apply(it) }
        } catch (e: Throwable) {
            // لا إنترنت أو خطأ مؤقت: نُبقي آخر حالة معروفة
            null
        }
    }

    private suspend fun annual(): Package? {
        pkg?.let { return it }
        if (!configured) return null
        val p = try {
            val o = Purchases.sharedInstance.awaitOfferings()
            val current = o.current ?: return null
            current.annual ?: current.availablePackages.firstOrNull()
        } catch (e: Throwable) {
            null
        } ?: return null
        pkg = p
        val product = p.product
        trialAvailable = product.defaultOption?.freePhase != null
        price = product.subscriptionOptions?.basePlan?.fullPricePhase?.price?.formatted ?: product.price.formatted
        return p
    }

    /** يحمّل السعر لعرضه في شاشة الاشتراك. */
    suspend fun load() {
        annual()
    }

    /** يفتح نافذة الدفع من Google عبر RevenueCat، بعد ربط الحساب. */
    suspend fun buy(activity: Activity, userId: String): BuyResult {
        if (!configured) return BuyResult.Unavailable
        syncUser(userId)
        val p = annual() ?: return BuyResult.Unavailable
        busy = true
        return try {
            // RevenueCat يختار العرض الافتراضي: التجربة المجانية إن كان الحساب مؤهلًا لها، وإلا الخطة الأساسية
            val r = Purchases.sharedInstance.awaitPurchase(PurchaseParams.Builder(activity, p).build())
            apply(r.customerInfo)
            BuyResult.Bought(r.storeTransaction.purchaseToken.ifBlank { null })
        } catch (e: PurchasesTransactionException) {
            when {
                e.userCancelled -> BuyResult.Cancelled
                e.code.otherAccount() -> BuyResult.OtherAccount
                e.code == PurchasesErrorCode.PurchaseNotAllowedError || e.code == PurchasesErrorCode.StoreProblemError -> BuyResult.Unavailable
                else -> BuyResult.Failed
            }
        } catch (e: Throwable) {
            BuyResult.Failed
        } finally {
            busy = false
        }
    }

    /** «استعادة الشراء»: يرسل مشتريات Google Play على هذا الجهاز إلى RevenueCat. */
    suspend fun restore(userId: String): RestoreResult {
        if (!configured) return RestoreResult.FAILED
        syncUser(userId)
        return try {
            apply(Purchases.sharedInstance.awaitRestore())
            RestoreResult.OK
        } catch (e: PurchasesException) {
            if (e.code.otherAccount()) RestoreResult.OTHER_ACCOUNT else RestoreResult.FAILED
        } catch (e: Throwable) {
            RestoreResult.FAILED
        }
    }

    /** الشراء مربوط بحساب آخر (عند ضبط RevenueCat على إبقاء الشراء مع حسابه الأصلي). */
    private fun PurchasesErrorCode.otherAccount() = isOtherAccount(this)
    fun isOtherAccount(code: PurchasesErrorCode) = code == PurchasesErrorCode.ReceiptAlreadyInUseError

    private suspend fun ready(): BillingClient? {
        val c = reader ?: return null
        if (c.isReady) return c
        val ok = suspendCancellableCoroutine { k ->
            c.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (k.isActive) k.resume(result.responseCode == BillingClient.BillingResponseCode.OK)
                }

                override fun onBillingServiceDisconnected() {
                    if (k.isActive) k.resume(false)
                }
            })
        }
        return if (ok) c else null
    }

    /** رمز شراء الاشتراك الفعّال في حساب Google على هذا الجهاز، إن وُجد (قراءة فقط). */
    suspend fun ownedToken(): String? {
        val c = ready() ?: return null
        val params = QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()
        return suspendCancellableCoroutine { k ->
            c.queryPurchasesAsync(params) { result, list ->
                if (k.isActive) k.resume(
                    if (result.responseCode == BillingClient.BillingResponseCode.OK)
                        list.firstOrNull { it.purchaseState == Purchase.PurchaseState.PURCHASED && BuildConfig.PREMIUM_PRODUCT in it.products }?.purchaseToken
                    else null
                )
            }
        }
    }
}
