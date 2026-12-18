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

class EventRepository(private val db: FirebaseFirestore) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth
    private val eventsCollection = db.collection("events")

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Please sign in with Google to manage or RSVP to events.")
    }

    fun observeEvents(): Flow<List<ChurchEvent>> = flow {
        val uid = requireUserId()
        emitAll(
            eventsCollection
                .whereEqualTo("visibility", "congregation")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChurchEvent::class.java,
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
                        handleFirestoreError(exceptionToLog, OperationType.LIST, "events")
                    }
                    throw firestoreError ?: error
                }
        )
    }

    suspend fun addEvent(
        title: String,
        description: String,
        category: String,
        date: String,
        time: String,
        location: String,
        organizer: String,
        status: String,
        capacity: Int
    ): Result<Unit> {
        var docPath = "events"
        return try {
            val uid = requireUserId()
            val cleanTitle = title.trim().take(120)
            require(cleanTitle.isNotEmpty()) { "Event title is required." }
            val cleanCategory = if (category in ALLOWED_CATEGORIES) category else "Service"
            val cleanStatus = if (status in ALLOWED_STATUSES) status else "SCHEDULED"
            val cleanCapacity = capacity.coerceIn(1, 5000)

            val docRef = eventsCollection.document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "visibility" to "congregation",
                "title" to cleanTitle,
                "description" to description.trim().take(1000),
                "category" to cleanCategory,
                "date" to date.trim().ifEmpty { "This Sunday" }.take(60),
                "time" to time.trim().ifEmpty { "10:00 AM" }.take(40),
                "location" to location.trim().ifEmpty { "Main Sanctuary" }.take(120),
                "organizer" to organizer.trim().ifEmpty { auth.currentUser?.displayName ?: "Ministry Team" }.take(80),
                "status" to cleanStatus,
                "capacity" to cleanCapacity,
                "rsvpCount" to 0,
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

    suspend fun updateEvent(
        eventId: String,
        title: String,
        description: String,
        category: String,
        date: String,
        time: String,
        location: String,
        organizer: String,
        status: String,
        capacity: Int
    ): Result<Unit> {
        val docPath = "events/$eventId"
        return try {
            requireUserId()
            require(eventId.isNotBlank()) { "Invalid event ID." }
            val cleanTitle = title.trim().take(120)
            require(cleanTitle.isNotEmpty()) { "Event title is required." }
            val cleanCategory = if (category in ALLOWED_CATEGORIES) category else "Service"
            val cleanStatus = if (status in ALLOWED_STATUSES) status else "SCHEDULED"
            val cleanCapacity = capacity.coerceIn(1, 5000)

            eventsCollection.document(eventId).update(
                mapOf(
                    "title" to cleanTitle,
                    "description" to description.trim().take(1000),
                    "category" to cleanCategory,
                    "date" to date.trim().ifEmpty { "This Sunday" }.take(60),
                    "time" to time.trim().ifEmpty { "10:00 AM" }.take(40),
                    "location" to location.trim().ifEmpty { "Main Sanctuary" }.take(120),
                    "organizer" to organizer.trim().ifEmpty { "Ministry Team" }.take(80),
                    "status" to cleanStatus,
                    "capacity" to cleanCapacity,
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

    suspend fun deleteEvent(eventId: String): Result<Unit> {
        val docPath = "events/$eventId"
        return try {
            requireUserId()
            require(eventId.isNotBlank()) { "Invalid event ID." }
            eventsCollection.document(eventId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun rsvpEvent(eventId: String): Result<Unit> {
        val docPath = "events/$eventId"
        return try {
            val uid = requireUserId()
            require(eventId.isNotBlank()) { "Invalid event ID." }
            val eventRef = eventsCollection.document(eventId)
            val rsvpRef = eventRef.collection("rsvps").document(uid)

            val existingRsvp = rsvpRef.get().await()
            val alreadyAttending = existingRsvp.exists() && (existingRsvp.getBoolean("attending") == true)
            if (alreadyAttending) {
                return Result.success(Unit)
            }

            db.runBatch { batch ->
                batch.update(
                    eventRef,
                    mapOf(
                        "rsvpCount" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.set(
                    rsvpRef,
                    mapOf(
                        "userId" to uid,
                        "attending" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    companion object {
        val ALLOWED_CATEGORIES = listOf("Service", "Youth", "Bible Study", "Outreach", "Prayer")
        val ALLOWED_STATUSES = listOf("SCHEDULED", "LIVE", "COMPLETED")
    }
}
