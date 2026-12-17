package com.shortdramamaker.ai.feature.billing

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.gms.ads.rewarded.ServerSideVerificationOptions
import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.common.getOrNull
import com.shortdramamaker.ai.core.designsystem.ErrorBanner
import com.shortdramamaker.ai.core.designsystem.GradientButton
import com.shortdramamaker.ai.core.designsystem.SdmCard
import com.shortdramamaker.ai.core.domain.ConfigRepository
import com.shortdramamaker.ai.core.domain.UserRepository
import com.shortdramamaker.ai.core.model.CreditPackage
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject

/** Google's published test ad unit for rewarded ads. Replace via BuildConfig in production. */
const val TEST_REWARDED_AD_UNIT = "ca-app-pub-3940256099942544/5224354917"

data class StoreItem(val pkg: CreditPackage, val details: ProductDetails?) {
    val price: String? get() = details?.oneTimePurchaseOfferDetails?.formattedPrice
        ?: details?.subscriptionOfferDetails?.firstOrNull()?.pricingPhases?.pricingPhaseList?.firstOrNull()?.formattedPrice
}

data class BillingUi(
    val billingEnabled: Boolean = false,
    val subscriptionsEnabled: Boolean = false,
    val adsEnabled: Boolean = false,
    val items: List<StoreItem> = emptyList(),
    val balance: Int? = null,
    val busy: Boolean = false,
    val message: String? = null,
    val error: String? = null,
)

/** Credits are granted only after the server verifies the purchase token with Google Play,
 * and each token can grant once (no client-side trust). */
@HiltViewModel
class BillingViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val users: UserRepository,
    private val config: ConfigRepository,
) : ViewModel() {
    private val _ui = MutableStateFlow(BillingUi())
    val ui: StateFlow<BillingUi> = _ui.asStateFlow()

    private val client: BillingClient = BillingClient.newBuilder(context)
        .setListener { result, purchases -> onPurchases(result, purchases) }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .build()

    init { load() }

    fun load() = viewModelScope.launch {
        val pk = users.packages().getOrNull()
        val flags = config.config.value.flags
        _ui.update {
            it.copy(billingEnabled = pk?.billingEnabled == true, subscriptionsEnabled = pk?.subscriptionsEnabled == true,
                adsEnabled = flags["ads_enabled"]?.jsonPrimitive?.booleanOrNull == true,
                items = pk?.packages.orEmpty().map { p -> StoreItem(p, null) },
                balance = users.user.value?.creditBalance)
        }
        if (pk?.billingEnabled == true) connect(pk.packages)
    }

    private fun connect(packages: List<CreditPackage>) {
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                    _ui.update { it.copy(error = "Google Play billing is unavailable on this device") }; return
                }
                listOf(BillingClient.ProductType.INAPP to "consumable", BillingClient.ProductType.SUBS to "subscription")
                    .forEach { (type, kind) ->
                        val ids = packages.filter { it.kind == kind }.map { it.productId }
                        if (ids.isEmpty()) return@forEach
                        val params = QueryProductDetailsParams.newBuilder().setProductList(ids.map {
                            QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(type).build()
                        }).build()
                        client.queryProductDetailsAsync(params) { _, res ->
                            val details = res.productDetailsList.associateBy { it.productId }
                            _ui.update { s -> s.copy(items = s.items.map { i -> details[i.pkg.productId]?.let { d -> i.copy(details = d) } ?: i }) }
                        }
                    }
            }
            override fun onBillingServiceDisconnected() = Unit
        })
    }

    fun buy(activity: Activity, item: StoreItem) {
        val d = item.details ?: run { _ui.update { it.copy(error = "This product isn't available yet") }; return }
        val product = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).apply {
            d.subscriptionOfferDetails?.firstOrNull()?.offerToken?.let(::setOfferToken)
        }.build()
        val uid = users.user.value?.id ?: return
        client.launchBillingFlow(activity, BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(product)).setObfuscatedAccountId(uid).build())
    }

    private fun onPurchases(result: BillingResult, purchases: List<Purchase>?) {
        if (result.responseCode != BillingClient.BillingResponseCode.OK || purchases == null) return
        purchases.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }.forEach { p ->
            viewModelScope.launch {
                val productId = p.products.first()
                val kind = _ui.value.items.firstOrNull { it.pkg.productId == productId }?.pkg?.kind ?: "consumable"
                when (val r = users.verifyPurchase(productId, p.purchaseToken, kind)) {
                    is AppResult.Success -> {
                        if (kind == "consumable") client.consumeAsync(ConsumeParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) { _, _ -> }
                        else if (!p.isAcknowledged) client.acknowledgePurchase(
                            AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) { }
                        _ui.update { it.copy(message = "${r.data.amount} credits added", balance = r.data.balanceAfter) }
                    }
                    is AppResult.Failure -> _ui.update { it.copy(error = r.error.message) }
                }
            }
        }
    }

    /** Rewarded ad: the server grants credits only on AdMob's signed SSV callback. */
    fun watchAd(activity: Activity) {
        val uid = users.user.value?.id ?: return
        _ui.update { it.copy(busy = true) }
        MobileAds.initialize(context) {}
        RewardedAd.load(context, TEST_REWARDED_AD_UNIT, AdRequest.Builder().build(), object : RewardedAdLoadCallback() {
            override fun onAdLoaded(ad: RewardedAd) {
                ad.setServerSideVerificationOptions(ServerSideVerificationOptions.Builder().setUserId(uid).build())
                _ui.update { it.copy(busy = false) }
                ad.show(activity) { _ ->
                    _ui.update { it.copy(message = "Thanks! Your credits will appear in a moment.") }
                    viewModelScope.launch { users.refresh() }
                }
            }
            override fun onAdFailedToLoad(error: LoadAdError) { _ui.update { it.copy(busy = false, error = "No ad available right now") } }
        })
    }

    override fun onCleared() { client.endConnection() }
}

@Composable
fun BillingScreen(onBack: () -> Unit, vm: BillingViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val activity = LocalContext.current as? Activity
    Scaffold(topBar = {
        TopAppBar(title = { Text("Get credits") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ui.balance?.let { Text("Balance: $it credits", style = MaterialTheme.typography.headlineSmall) }
            Text("AI video generation uses paid cloud processing, so each generation costs credits. You'll always see the cost before you start.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            ui.error?.let { ErrorBanner(it) }
            ui.message?.let { Text(it, color = MaterialTheme.colorScheme.tertiary) }
            if (!ui.billingEnabled) SdmCard { Text("Credit packs and subscriptions are coming soon. Claim your daily reward from your profile in the meantime.") }
            else ui.items.filter { it.pkg.kind == "consumable" || ui.subscriptionsEnabled }.forEach { item ->
                SdmCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${item.pkg.credits} credits" + if (item.pkg.kind == "subscription") " / period" else "",
                                style = MaterialTheme.typography.titleMedium)
                            Text(item.details?.name ?: item.pkg.productId, style = MaterialTheme.typography.labelMedium)
                        }
                        GradientButton(item.price ?: "…", onClick = { activity?.let { vm.buy(it, item) } }, enabled = item.details != null)
                    }
                }
            }
            if (ui.adsEnabled) OutlinedButton(onClick = { activity?.let(vm::watchAd) }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) {
                Text("Watch a short ad for free credits")
            }
        }
    }
}
