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

class PrayerRepository(private val db: FirebaseFirestore) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth
    private val prayersCollection = db.collection("prayers")

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Please sign in with Google to access the Prayer Wall.")
    }

    fun observePrayers(): Flow<List<PrayerRequest>> = flow {
        val uid = requireUserId()
        emitAll(
            prayersCollection
                .whereEqualTo("visibility", "congregation")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        PrayerRequest::class.java,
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
                        handleFirestoreError(exceptionToLog, OperationType.LIST, "prayers")
                    }
                    throw firestoreError ?: error
                }
        )
    }

    suspend fun addPrayer(
        authorName: String,
        title: String,
        content: String,
        category: String
    ): Result<Unit> {
        var docPath = "prayers"
        return try {
            val uid = requireUserId()
            val cleanTitle = title.trim().take(120)
            val cleanContent = content.trim().take(1000)
            require(cleanTitle.isNotEmpty() && cleanContent.isNotEmpty()) {
                "Title and prayer details are required."
            }
            val cleanCategory = if (category in ALLOWED_CATEGORIES) category else "Guidance"
            val docRef = prayersCollection.document()
            docPath = docRef.path

            val payload = mapOf(
                "userId" to uid,
                "visibility" to "congregation",
                "authorName" to authorName.trim().ifEmpty { auth.currentUser?.displayName ?: "Anonymous" }.take(60),
                "title" to cleanTitle,
                "content" to cleanContent,
                "category" to cleanCategory,
                "prayerCount" to 0,
                "answered" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun incrementPrayerCount(prayerId: String): Result<Unit> {
        val docPath = "prayers/$prayerId"
        return try {
            requireUserId()
            require(prayerId.isNotBlank()) { "Invalid prayer ID." }
            prayersCollection.document(prayerId).update(
                mapOf(
                    "prayerCount" to FieldValue.increment(1L),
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

    suspend fun toggleAnswered(prayerId: String, answered: Boolean): Result<Unit> {
        val docPath = "prayers/$prayerId"
        return try {
            requireUserId()
            require(prayerId.isNotBlank()) { "Invalid prayer ID." }
            prayersCollection.document(prayerId).update(
                mapOf(
                    "answered" to answered,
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
        val ALLOWED_CATEGORIES = listOf("Healing", "Family", "Guidance", "Thanksgiving")
    }
}
