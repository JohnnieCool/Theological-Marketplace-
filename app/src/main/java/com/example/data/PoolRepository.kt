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

class PoolRepository(private val db: FirebaseFirestore) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth
    private val requestsCollection = db.collection("pool_requests")
    private val contributionsCollection = db.collection("pool_contributions")

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Please sign in with Google to participate in the Common Assistance Pool.")
    }

    fun observePoolRequests(): Flow<List<PoolRequest>> = flow {
        val uid = requireUserId()
        emitAll(
            requestsCollection
                .whereEqualTo("visibility", "congregation")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        PoolRequest::class.java,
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
                        handleFirestoreError(exceptionToLog, OperationType.LIST, "pool_requests")
                    }
                    throw firestoreError ?: error
                }
        )
    }

    fun observePoolContributions(): Flow<List<PoolContribution>> = flow {
        val uid = requireUserId()
        emitAll(
            contributionsCollection
                .whereEqualTo("visibility", "congregation")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        PoolContribution::class.java,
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
                        handleFirestoreError(exceptionToLog, OperationType.LIST, "pool_contributions")
                    }
                    throw firestoreError ?: error
                }
        )
    }

    suspend fun createPoolRequest(
        requesterName: String,
        title: String,
        description: String,
        category: String,
        requestedCents: Int,
        paymentLink: String
    ): Result<Unit> {
        var docPath = "pool_requests"
        return try {
            val uid = requireUserId()
            val cleanTitle = title.trim().take(120)
            val cleanDesc = description.trim().take(1000)
            require(cleanTitle.isNotEmpty() && cleanDesc.isNotEmpty()) {
                "Please enter a title and description of your need."
            }
            val cleanName = requesterName.trim()
                .ifEmpty { auth.currentUser?.displayName ?: "Congregation Member" }
                .take(80)
            val cleanCategory = if (category in ALLOWED_CATEGORIES) category else "Groceries"
            val cleanRequested = requestedCents.coerceIn(100, 5000000)
            val cleanLink = ShopRepository.sanitizeHttpsUrl(paymentLink)

            val docRef = requestsCollection.document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "visibility" to "congregation",
                    "requesterName" to cleanName,
                    "title" to cleanTitle,
                    "description" to cleanDesc,
                    "category" to cleanCategory,
                    "requestedCents" to cleanRequested,
                    "fundedCents" to 0,
                    "status" to "OPEN",
                    "paymentLink" to cleanLink,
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

    suspend fun contributeToPool(
        contributorName: String,
        targetRequest: PoolRequest?,
        amountCents: Int,
        gatewayNote: String
    ): Result<Unit> {
        var docPath = "pool_contributions"
        return try {
            val uid = requireUserId()
            val cleanAmount = amountCents.coerceIn(100, 10000000)
            val cleanContributor = contributorName.trim()
                .ifEmpty { auth.currentUser?.displayName ?: "Generous Member" }
                .take(80)
            val cleanNote = gatewayNote.trim()
                .ifEmpty { "Pledged via Will of the Son Gateway" }
                .take(200)
            val targetId = targetRequest?.id ?: ""
            val targetTitle = (targetRequest?.title ?: "General Common Assistance Pool").take(120)

            db.runBatch { batch ->
                val contribRef = contributionsCollection.document()
                docPath = contribRef.path
                batch.set(
                    contribRef,
                    mapOf(
                        "userId" to uid,
                        "visibility" to "congregation",
                        "contributorName" to cleanContributor,
                        "targetRequestId" to targetId,
                        "targetTitle" to targetTitle,
                        "amountCents" to cleanAmount,
                        "sourceType" to "MEMBER_PLEDGE",
                        "gatewayNote" to cleanNote,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )

                if (targetRequest != null && targetRequest.id.isNotBlank()) {
                    val reqRef = requestsCollection.document(targetRequest.id)
                    val newTotal = targetRequest.fundedCents + cleanAmount
                    val nextStatus = if (newTotal >= targetRequest.requestedCents) "FUNDED" else "OPEN"
                    batch.update(
                        reqRef,
                        mapOf(
                            "fundedCents" to FieldValue.increment(cleanAmount.toLong()),
                            "status" to nextStatus,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }.await()

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun markDisbursed(requestId: String): Result<Unit> {
        val docPath = "pool_requests/$requestId"
        return try {
            requireUserId()
            require(requestId.isNotBlank()) { "Invalid request ID." }
            requestsCollection.document(requestId).update(
                mapOf(
                    "status" to "DISBURSED",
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
        val ALLOWED_CATEGORIES = listOf("Groceries", "Rent & Utilities", "Medical", "Shop Resource", "Emergency")
    }
}
