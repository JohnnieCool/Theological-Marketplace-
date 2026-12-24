package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class ShopRepository(private val db: FirebaseFirestore) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth
    private val itemsCollection = db.collection("shop_items")
    private val ordersCollection = db.collection("shop_orders")
    private val poolContributionsCollection = db.collection("pool_contributions")

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Please sign in with Google to access the Ministry Shop.")
    }

    fun isMinistryAdmin(): Boolean {
        val email = auth.currentUser?.email ?: return false
        return email.equals("Info@willoftheson.com", ignoreCase = true)
    }

    fun observeShopItems(): Flow<List<ShopItem>> = flow {
        val uid = requireUserId()
        emitAll(
            itemsCollection
                .whereEqualTo("visibility", "congregation")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ShopItem::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(
                        compareByDescending<ShopItem> { it.featured }
                            .thenByDescending { it.createdAt?.toDate()?.time ?: 0L }
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, "shop_items")
                    }
                    throw firestoreError ?: error
                }
        )
    }

    fun observeMyOrders(): Flow<List<ShopOrder>> = flow {
        val uid = requireUserId()
        emitAll(
            ordersCollection
                .whereEqualTo("userId", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ShopOrder::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, "shop_orders")
                    }
                    throw firestoreError ?: error
                }
        )
    }

    fun observeSellerOrders(): Flow<List<ShopOrder>> = flow {
        val uid = requireUserId()
        val query = if (isMinistryAdmin()) {
            ordersCollection
        } else {
            ordersCollection.whereEqualTo("sellerUserId", uid)
        }
        emitAll(
            query
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ShopOrder::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, "shop_orders")
                    }
                    throw firestoreError ?: error
                }
        )
    }

    suspend fun addShopItem(
        sellerName: String,
        name: String,
        description: String,
        category: String,
        fulfillmentType: String,
        supplierName: String,
        shippingEstimate: String,
        priceCents: Int,
        stockCount: Int,
        poolSharePercent: Int,
        featured: Boolean,
        productUrl: String
    ): Result<Unit> {
        var docPath = "shop_items"
        return try {
            val uid = requireUserId()
            val cleanName = name.trim().take(120)
            require(cleanName.isNotEmpty()) { "Product name is required." }
            val cleanSeller = sellerName.trim()
                .ifEmpty { auth.currentUser?.displayName ?: "Congregation Seller" }
                .take(80)
            val cleanCategory = if (category in ALLOWED_CATEGORIES) category else "Books"
            val cleanFulfillment = if (fulfillmentType in ALLOWED_FULFILLMENT_TYPES) fulfillmentType else "DROPSHIP"
            val cleanSupplier = supplierName.trim()
                .ifEmpty { if (cleanFulfillment == "DROPSHIP") "Dropship Fulfillment Partner" else "Will of the Son Sanctuary" }
                .take(100)
            val cleanShipping = shippingEstimate.trim()
                .ifEmpty { if (cleanFulfillment == "DROPSHIP") "3-6 business days" else "Sunday Pickup" }
                .take(80)
            val cleanPrice = priceCents.coerceIn(0, 1000000)
            val cleanStock = stockCount.coerceIn(0, 10000)
            val cleanPoolShare = poolSharePercent.coerceIn(0, 100)
            val cleanUrl = sanitizeHttpsUrl(productUrl)

            val docRef = itemsCollection.document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "visibility" to "congregation",
                    "sellerName" to cleanSeller,
                    "name" to cleanName,
                    "description" to description.trim().take(1000),
                    "category" to cleanCategory,
                    "fulfillmentType" to cleanFulfillment,
                    "supplierName" to cleanSupplier,
                    "shippingEstimate" to cleanShipping,
                    "priceCents" to cleanPrice,
                    "stockCount" to cleanStock,
                    "poolSharePercent" to cleanPoolShare,
                    "inStock" to (cleanStock > 0),
                    "featured" to featured,
                    "productUrl" to cleanUrl,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateShopItem(
        itemId: String,
        sellerName: String,
        name: String,
        description: String,
        category: String,
        fulfillmentType: String,
        supplierName: String,
        shippingEstimate: String,
        priceCents: Int,
        stockCount: Int,
        poolSharePercent: Int,
        inStock: Boolean,
        featured: Boolean,
        productUrl: String
    ): Result<Unit> {
        val docPath = "shop_items/$itemId"
        return try {
            requireUserId()
            require(itemId.isNotBlank()) { "Invalid shop item ID." }
            val cleanName = name.trim().take(120)
            require(cleanName.isNotEmpty()) { "Product name is required." }
            val cleanSeller = sellerName.trim().ifEmpty { "Ministry Seller" }.take(80)
            val cleanCategory = if (category in ALLOWED_CATEGORIES) category else "Books"
            val cleanFulfillment = if (fulfillmentType in ALLOWED_FULFILLMENT_TYPES) fulfillmentType else "DROPSHIP"
            val cleanSupplier = supplierName.trim().ifEmpty { "Ministry Partner" }.take(100)
            val cleanShipping = shippingEstimate.trim().ifEmpty { "3-6 business days" }.take(80)
            val cleanPrice = priceCents.coerceIn(0, 1000000)
            val cleanStock = stockCount.coerceIn(0, 10000)
            val cleanPoolShare = poolSharePercent.coerceIn(0, 100)

            itemsCollection.document(itemId).update(
                mapOf(
                    "sellerName" to cleanSeller,
                    "name" to cleanName,
                    "description" to description.trim().take(1000),
                    "category" to cleanCategory,
                    "fulfillmentType" to cleanFulfillment,
                    "supplierName" to cleanSupplier,
                    "shippingEstimate" to cleanShipping,
                    "priceCents" to cleanPrice,
                    "stockCount" to cleanStock,
                    "poolSharePercent" to cleanPoolShare,
                    "inStock" to (inStock && cleanStock > 0),
                    "featured" to featured,
                    "productUrl" to sanitizeHttpsUrl(productUrl),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteShopItem(itemId: String): Result<Unit> {
        val docPath = "shop_items/$itemId"
        return try {
            requireUserId()
            require(itemId.isNotBlank()) { "Invalid shop item ID." }
            itemsCollection.document(itemId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun seedStarterCatalog(): Result<Unit> {
        var docPath = "shop_items"
        return try {
            val uid = requireUserId()
            val existing = itemsCollection
                .whereEqualTo("visibility", "congregation")
                .limit(1)
                .get()
                .await()
            if (!existing.isEmpty) {
                return Result.success(Unit)
            }

            val starters = listOf(
                mapOf(
                    "sellerName" to "Will of the Son Press",
                    "name" to "Will of the Son Study Journal",
                    "description" to "Linen-bound Scripture reflection journal with weekly sermon notes and prayer prompts.",
                    "category" to "Study Guides",
                    "fulfillmentType" to "CHURCH_PICKUP",
                    "supplierName" to "Sanctuary Bookstore",
                    "shippingEstimate" to "Sunday Sanctuary Pickup",
                    "priceCents" to 1800,
                    "stockCount" to 40,
                    "poolSharePercent" to 15,
                    "featured" to true,
                    "productUrl" to "https://www.willoftheson.com/shop"
                ),
                mapOf(
                    "sellerName" to "Will of the Son Merch",
                    "name" to "Ministry Sanctuary Hoodie (Dropship)",
                    "description" to "Print-on-demand heavyweight fleece embroidered with the Will of the Son crest & Psalm 119:105.",
                    "category" to "Apparel",
                    "fulfillmentType" to "DROPSHIP",
                    "supplierName" to "Printful Fulfillment",
                    "shippingEstimate" to "4-6 business days direct ship",
                    "priceCents" to 4200,
                    "stockCount" to 100,
                    "poolSharePercent" to 20,
                    "featured" to true,
                    "productUrl" to "https://www.willoftheson.com/shop"
                ),
                mapOf(
                    "sellerName" to "Teaching Team",
                    "name" to "Walking in Faith 90-Day Book",
                    "description" to "Daily biblical devotional written by the Will of the Son teaching team.",
                    "category" to "Books",
                    "fulfillmentType" to "DROPSHIP",
                    "supplierName" to "Ministry Print Partner",
                    "shippingEstimate" to "3-5 business days direct ship",
                    "priceCents" to 2200,
                    "stockCount" to 75,
                    "poolSharePercent" to 10,
                    "featured" to false,
                    "productUrl" to "https://www.willoftheson.com/shop"
                ),
                mapOf(
                    "sellerName" to "Youth & Outreach",
                    "name" to "Scripture Memory Card Set",
                    "description" to "52 gold-foil verse cards aligned with our 5 Biblical Study Skill Levels.",
                    "category" to "Gifts",
                    "fulfillmentType" to "CHURCH_PICKUP",
                    "supplierName" to "Welcome Desk",
                    "shippingEstimate" to "Sunday Sanctuary Pickup",
                    "priceCents" to 1400,
                    "stockCount" to 50,
                    "poolSharePercent" to 25,
                    "featured" to false,
                    "productUrl" to "https://www.willoftheson.com/shop"
                )
            )

            db.runBatch { batch ->
                starters.forEach { item ->
                    val ref = itemsCollection.document()
                    docPath = ref.path
                    batch.set(
                        ref,
                        item + mapOf(
                            "userId" to uid,
                            "visibility" to "congregation",
                            "inStock" to true,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun placeOrder(
        customerName: String,
        cart: List<CartLineItem>,
        fulfillmentMethod: String,
        shippingAddress: String,
        paymentGatewayUrl: String,
        notes: String
    ): Result<Unit> {
        var docPath = "shop_orders"
        return try {
            val uid = requireUserId()
            require(cart.isNotEmpty()) { "Your bag is empty." }
            val cleanName = customerName.trim()
                .ifEmpty { auth.currentUser?.displayName ?: "Congregation Member" }
                .take(80)
            val cleanEmail = (auth.currentUser?.email ?: "").take(120)
            val cleanMethod = if (fulfillmentMethod in ALLOWED_FULFILLMENT_METHODS) fulfillmentMethod else "Church Pickup"
            val cleanAddress = shippingAddress.trim().take(240)
            val cleanGatewayUrl = sanitizeHttpsUrl(paymentGatewayUrl).ifEmpty { "https://www.willoftheson.com/shop" }

            // Group by seller so each member/admin seller sees & fulfills their own dropship/pickup orders
            val groupedBySeller = cart.groupBy { it.item.userId.ifBlank { uid } }

            db.runBatch { batch ->
                groupedBySeller.forEach { (sellerUid, lines) ->
                    val itemCount = lines.sumOf { it.quantity }.coerceIn(1, 100)
                    val totalCents = lines.sumOf { it.item.priceCents * it.quantity }.coerceIn(0, 10000000)
                    val poolCents = lines.sumOf { line ->
                        ((line.item.priceCents * line.quantity) * line.item.poolSharePercent.coerceIn(0, 100)) / 100
                    }.coerceIn(0, 10000000)
                    val summary = lines.joinToString(", ") { "${it.quantity}x ${it.item.name}" }.take(500)

                    val orderRef = ordersCollection.document()
                    docPath = orderRef.path
                    batch.set(
                        orderRef,
                        mapOf(
                            "userId" to uid,
                            "sellerUserId" to sellerUid,
                            "customerName" to cleanName,
                            "customerEmail" to cleanEmail,
                            "itemsSummary" to summary,
                            "totalCents" to totalCents,
                            "poolContributionCents" to poolCents,
                            "itemCount" to itemCount,
                            "fulfillmentMethod" to cleanMethod,
                            "shippingAddress" to cleanAddress,
                            "paymentGatewayUrl" to cleanGatewayUrl,
                            "status" to "PENDING",
                            "notes" to notes.trim().take(300),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )

                    if (poolCents >= 100) {
                        val contribRef = poolContributionsCollection.document()
                        batch.set(
                            contribRef,
                            mapOf(
                                "userId" to uid,
                                "visibility" to "congregation",
                                "contributorName" to cleanName,
                                "targetRequestId" to "",
                                "targetTitle" to "General Common Assistance Pool",
                                "amountCents" to poolCents,
                                "sourceType" to "SHOP_POOL_SHARE",
                                "gatewayNote" to "Auto-pledged from shop order ($summary)".take(200),
                                "createdAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }
            }.await()

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateOrderStatus(orderId: String, newStatus: String): Result<Unit> {
        val docPath = "shop_orders/$orderId"
        return try {
            requireUserId()
            require(orderId.isNotBlank()) { "Invalid order ID." }
            val cleanStatus = if (newStatus in ALLOWED_ORDER_STATUSES) newStatus else "PENDING"
            ordersCollection.document(orderId).update(
                mapOf(
                    "status" to cleanStatus,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    companion object {
        val ALLOWED_CATEGORIES = listOf("Books", "Apparel", "Study Guides", "Music", "Gifts")
        val ALLOWED_FULFILLMENT_TYPES = listOf("DROPSHIP", "CHURCH_PICKUP")
        val ALLOWED_FULFILLMENT_METHODS = listOf("Church Pickup", "Dropship Delivery", "Website Checkout")
        val ALLOWED_ORDER_STATUSES = listOf("PENDING", "READY", "SHIPPED", "COMPLETED", "CANCELLED")

        fun sanitizeHttpsUrl(raw: String): String {
            val trimmed = raw.trim().take(300)
            return if (trimmed.startsWith("https://", ignoreCase = true)) trimmed else ""
        }
    }
}
