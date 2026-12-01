package com.example.verification

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import com.example.model.BlueTickPlan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ResolvedBlueTickOffer(
    val plan: BlueTickPlan,
    val productDetails: ProductDetails?,
    val formattedPrice: String,
    val offerToken: String?
)

data class VerifiedPurchasePayload(
    val plan: BlueTickPlan,
    val formattedPrice: String,
    val purchaseToken: String,
    val orderId: String
)

data class KindredBillingUiState(
    val isConnecting: Boolean = false,
    val isStoreConnected: Boolean = false,
    val isLaunchingPurchase: Boolean = false,
    val offers: Map<BlueTickPlan, ResolvedBlueTickOffer> = BlueTickPlan.entries.associateWith { plan ->
        ResolvedBlueTickOffer(
            plan = plan,
            productDetails = null,
            formattedPrice = plan.defaultPriceDisplay,
            offerToken = null
        )
    },
    val storeAvailabilityMessage: String? = null,
    val lastError: String? = null
)

class KindredBillingManager(
    context: Context,
    private val onVerifiedSubscriptionPurchase: (VerifiedPurchasePayload) -> Unit
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(KindredBillingUiState())
    val uiState: StateFlow<KindredBillingUiState> = _uiState.asStateFlow()

    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, purchases ->
        handlePurchasesUpdated(billingResult, purchases)
    }

    private val billingClient: BillingClient = BillingClient.newBuilder(appContext)
        .setListener(purchasesUpdatedListener)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .enablePrepaidPlans()
                .build()
        )
        .build()

    fun startConnectionAndLoadPlans() {
        if (billingClient.isReady) {
            scope.launch {
                queryProductCatalog()
                queryActiveSubscriptions(notifyIfEmpty = false)
            }
            return
        }
        _uiState.update { it.copy(isConnecting = true, lastError = null) }
        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    _uiState.update {
                        it.copy(
                            isConnecting = false,
                            isStoreConnected = true,
                            storeAvailabilityMessage = null
                        )
                    }
                    scope.launch {
                        queryProductCatalog()
                        queryActiveSubscriptions(notifyIfEmpty = false)
                    }
                } else {
                    val reason = friendlyBillingError(billingResult)
                    _uiState.update {
                        it.copy(
                            isConnecting = false,
                            isStoreConnected = false,
                            storeAvailabilityMessage = reason
                        )
                    }
                }
            }

            override fun onBillingServiceDisconnected() {
                _uiState.update { it.copy(isConnecting = false, isStoreConnected = false) }
            }
        })
    }

    private suspend fun queryProductCatalog() {
        if (!billingClient.isReady) return
        val productList = BlueTickPlan.entries.map { plan ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(plan.productId)
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        }
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productList)
            .build()

        val result = billingClient.queryProductDetails(params)
        if (result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
            _uiState.update {
                it.copy(
                    storeAvailabilityMessage = friendlyBillingError(result.billingResult)
                )
            }
            return
        }

        val detailsByProductId = result.productDetailsList.orEmpty().associateBy { it.productId }
        val resolvedOffers = BlueTickPlan.entries.associateWith { plan ->
            val details = detailsByProductId[plan.productId]
            val selectedOffer = details?.subscriptionOfferDetails?.firstOrNull()
            val pricePhase = selectedOffer?.pricingPhases?.pricingPhaseList?.lastOrNull()
            ResolvedBlueTickOffer(
                plan = plan,
                productDetails = details,
                formattedPrice = pricePhase?.formattedPrice ?: plan.defaultPriceDisplay,
                offerToken = selectedOffer?.offerToken
            )
        }

        val anyLiveProduct = resolvedOffers.values.any { it.productDetails != null && !it.offerToken.isNullOrBlank() }
        val availabilityMsg = if (anyLiveProduct) {
            null
        } else {
            "Google Play Store connected, but Blue Tick subscription SKUs (${BlueTickPlan.entries.joinToString { it.productId }}) are not published in Play Console for this package yet."
        }
        _uiState.update {
            it.copy(
                offers = resolvedOffers,
                storeAvailabilityMessage = availabilityMsg
            )
        }
    }

    fun launchSubscriptionPurchase(activity: Activity, plan: BlueTickPlan) {
        if (!billingClient.isReady) {
            _uiState.update {
                it.copy(
                    lastError = "Google Play Billing is not available on this device. Install from Google Play or sign in to Play Store to subscribe."
                )
            }
            startConnectionAndLoadPlans()
            return
        }
        val offer = _uiState.value.offers[plan]
        val details = offer?.productDetails
        val offerToken = offer?.offerToken
        if (details == null || offerToken.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    lastError = "Subscription SKU '${plan.productId}' is not active in Google Play Console yet. Publish the subscription product in Play Console before purchasing."
                )
            }
            return
        }

        val productDetailsParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .setOfferToken(offerToken)
            .build()

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productDetailsParams))
            .build()

        _uiState.update { it.copy(isLaunchingPurchase = true, lastError = null) }
        val launchResult = billingClient.launchBillingFlow(activity, flowParams)
        if (launchResult.responseCode != BillingClient.BillingResponseCode.OK) {
            _uiState.update {
                it.copy(
                    isLaunchingPurchase = false,
                    lastError = friendlyBillingError(launchResult)
                )
            }
        }
    }

    fun restoreSubscriptions() {
        if (!billingClient.isReady) {
            _uiState.update {
                it.copy(lastError = "Google Play Billing service is not connected on this device.")
            }
            startConnectionAndLoadPlans()
            return
        }
        scope.launch {
            queryActiveSubscriptions(notifyIfEmpty = true)
        }
    }

    private suspend fun queryActiveSubscriptions(notifyIfEmpty: Boolean) {
        if (!billingClient.isReady) return
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .build()
        val result = billingClient.queryPurchasesAsync(params)
        if (result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
            if (notifyIfEmpty) {
                _uiState.update { it.copy(lastError = friendlyBillingError(result.billingResult)) }
            }
            return
        }

        val matchingPurchase = result.purchasesList.firstOrNull { purchase ->
            purchase.purchaseState == Purchase.PurchaseState.PURCHASED &&
                purchase.products.any { BlueTickPlan.fromProductId(it) != null }
        }
        if (matchingPurchase != null) {
            processConfirmedPurchase(matchingPurchase)
        } else if (notifyIfEmpty) {
            _uiState.update {
                it.copy(lastError = "No active Kindred Blue Tick subscription found on this Google Play account.")
            }
        }
    }

    private fun handlePurchasesUpdated(
        billingResult: BillingResult,
        purchases: MutableList<Purchase>?
    ) {
        _uiState.update { it.copy(isLaunchingPurchase = false) }
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val purchased = purchases.orEmpty().firstOrNull {
                    it.purchaseState == Purchase.PurchaseState.PURCHASED
                }
                if (purchased != null) {
                    scope.launch { processConfirmedPurchase(purchased) }
                } else {
                    val pending = purchases.orEmpty().any {
                        it.purchaseState == Purchase.PurchaseState.PENDING
                    }
                    if (pending) {
                        _uiState.update {
                            it.copy(lastError = "Payment is pending confirmation from Google Play. Your Blue Tick will activate once settled.")
                        }
                    }
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                _uiState.update { it.copy(lastError = "Subscription checkout canceled.") }
            }
            else -> {
                _uiState.update { it.copy(lastError = friendlyBillingError(billingResult)) }
            }
        }
    }

    private suspend fun processConfirmedPurchase(purchase: Purchase) {
        if (!purchase.isAcknowledged) {
            val ackParams = AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(purchase.purchaseToken)
                .build()
            val ackResult = billingClient.acknowledgePurchase(ackParams)
            if (ackResult.responseCode != BillingClient.BillingResponseCode.OK) {
                Log.w(TAG, "Failed to acknowledge purchase: ${ackResult.debugMessage}")
            }
        }
        val matchedPlan = purchase.products.firstNotNullOfOrNull { BlueTickPlan.fromProductId(it) }
            ?: return
        val price = _uiState.value.offers[matchedPlan]?.formattedPrice ?: matchedPlan.defaultPriceDisplay
        onVerifiedSubscriptionPurchase(
            VerifiedPurchasePayload(
                plan = matchedPlan,
                formattedPrice = price,
                purchaseToken = purchase.purchaseToken,
                orderId = purchase.orderId.orEmpty()
            )
        )
    }

    fun clearError() {
        _uiState.update { it.copy(lastError = null) }
    }

    fun release() {
        runCatching { billingClient.endConnection() }
        scope.cancel()
    }

    private fun friendlyBillingError(result: BillingResult): String {
        return when (result.responseCode) {
            BillingClient.BillingResponseCode.BILLING_UNAVAILABLE ->
                "Google Play Billing is unavailable on this device or emulator image."
            BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE,
            BillingClient.BillingResponseCode.SERVICE_DISCONNECTED ->
                "Unable to reach Google Play Store right now. Check your connection and Play Store sign-in."
            BillingClient.BillingResponseCode.ITEM_UNAVAILABLE ->
                "This Blue Tick subscription SKU is not available in Google Play Console yet."
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED ->
                "You already own this subscription. Tap 'Restore Subscription' to activate your Blue Tick."
            BillingClient.BillingResponseCode.DEVELOPER_ERROR ->
                "Google Play Billing requires a signed Play-distributed build with published subscription SKUs."
            else -> result.debugMessage.ifBlank {
                "Google Play Billing error (code ${result.responseCode})."
            }
        }
    }

    private companion object {
        const val TAG = "KindredBilling"
    }
}
