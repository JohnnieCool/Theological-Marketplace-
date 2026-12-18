package com.example.ui.viewmodels

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.UUID

sealed interface UiState<out T> {
    data object Idle : UiState<Nothing>
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

class MinistryViewModel(
    private val appContext: Context,
    private val currentUserId: String
) : ViewModel() {

    private val eventRepo = EventRepository(appContext)
    private val prayerRepo = PrayerRepository(appContext)
    private val announcementRepo = AnnouncementRepository(appContext)

    private val knownEventIds = mutableSetOf<String>()
    private val knownAnnouncementIds = mutableSetOf<String>()
    private var initialEventsLoaded = false
    private var initialAnnouncementsLoaded = false

    private val _notificationsEnabled = MutableStateFlow(NotificationHelper.hasNotificationPermission(appContext))
    val notificationsEnabled: StateFlow<Boolean> = _notificationsEnabled.asStateFlow()

    private val _actionMessage = MutableStateFlow<String?>(null)
    val actionMessage: StateFlow<String?> = _actionMessage.asStateFlow()

    val eventsState: StateFlow<UiState<List<ChurchEvent>>> = eventRepo.observeEvents()
        .onEach { list ->
            if (!initialEventsLoaded) {
                knownEventIds.addAll(list.map { it.id })
                initialEventsLoaded = true
            } else if (_notificationsEnabled.value) {
                val newOnes = list.filter { it.id !in knownEventIds && it.userId != currentUserId }
                newOnes.forEach { event ->
                    NotificationHelper.postMinistryNotification(
                        context = appContext,
                        title = "New Church Event: ${event.title}",
                        body = "${event.date} at ${event.time} • ${event.location}",
                        notificationId = event.id.hashCode()
                    )
                }
                knownEventIds.addAll(list.map { it.id })
            } else {
                knownEventIds.addAll(list.map { it.id })
            }
        }
        .map<List<ChurchEvent>, UiState<List<ChurchEvent>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            emit(UiState.Error(rootError.message ?: "Failed to load events"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val prayersState: StateFlow<UiState<List<PrayerRequest>>> = prayerRepo.observePrayers()
        .map<List<PrayerRequest>, UiState<List<PrayerRequest>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            emit(UiState.Error(rootError.message ?: "Failed to load prayer wall"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val announcementsState: StateFlow<UiState<List<Announcement>>> = announcementRepo.observeAnnouncements()
        .onEach { list ->
            if (!initialAnnouncementsLoaded) {
                knownAnnouncementIds.addAll(list.map { it.id })
                initialAnnouncementsLoaded = true
            } else if (_notificationsEnabled.value) {
                val newOnes = list.filter { it.id !in knownAnnouncementIds && it.userId != currentUserId }
                newOnes.forEach { ann ->
                    NotificationHelper.postMinistryNotification(
                        context = appContext,
                        title = if (ann.priority == "URGENT") "Urgent: ${ann.title}" else ann.title,
                        body = ann.message,
                        notificationId = ann.id.hashCode()
                    )
                }
                knownAnnouncementIds.addAll(list.map { it.id })
            } else {
                knownAnnouncementIds.addAll(list.map { it.id })
            }
        }
        .map<List<Announcement>, UiState<List<Announcement>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            emit(UiState.Error(rootError.message ?: "Failed to load announcements"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val insights: StateFlow<MinistryInsights> = combine(eventsState, prayersState) { evState, prState ->
        val events = (evState as? UiState.Success)?.data.orEmpty()
        val prayers = (prState as? UiState.Success)?.data.orEmpty()
        val categoryCounts = events.groupingBy { it.category }.eachCount()
        val topCategory = categoryCounts.maxByOrNull { it.value }?.key ?: "Service"
        val nextEvent = events.firstOrNull { it.status == "LIVE" }
            ?: events.firstOrNull { it.status == "SCHEDULED" }
            ?: events.firstOrNull()

        MinistryInsights(
            totalEvents = events.size,
            liveNowCount = events.count { it.status == "LIVE" },
            totalRsvps = events.sumOf { it.rsvpCount },
            totalCapacity = events.sumOf { it.capacity }.coerceAtLeast(1),
            topCategory = topCategory,
            categoryCounts = categoryCounts,
            totalPrayers = prayers.size,
            totalPrayersLifted = prayers.sumOf { it.prayerCount },
            answeredPrayersCount = prayers.count { it.answered },
            nextEvent = nextEvent
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), MinistryInsights())

    fun setNotificationsEnabled(enabled: Boolean) {
        _notificationsEnabled.value = enabled
        if (enabled) {
            NotificationHelper.ensureChannel(appContext)
            _actionMessage.value = "Real-time event & announcement alerts enabled."
        }
    }

    fun clearMessage() {
        _actionMessage.value = null
    }

    fun addEvent(
        title: String,
        description: String,
        category: String,
        date: String,
        time: String,
        location: String,
        organizer: String,
        status: String,
        capacity: Int
    ) {
        viewModelScope.launch {
            val result = eventRepo.addEvent(title, description, category, date, time, location, organizer, status, capacity)
            _actionMessage.value = if (result.isSuccess) {
                "Event synced to congregation."
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Failed to create event."
            }
        }
    }

    fun updateEvent(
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
    ) {
        viewModelScope.launch {
            val result = eventRepo.updateEvent(eventId, title, description, category, date, time, location, organizer, status, capacity)
            _actionMessage.value = if (result.isSuccess) {
                "Event updated across congregation."
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Failed to update event."
            }
        }
    }

    fun deleteEvent(eventId: String) {
        viewModelScope.launch {
            val result = eventRepo.deleteEvent(eventId)
            _actionMessage.value = if (result.isSuccess) {
                "Event removed."
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Only the event organizer or admin can delete this event."
            }
        }
    }

    fun rsvpEvent(eventId: String) {
        viewModelScope.launch {
            val result = eventRepo.rsvpEvent(eventId)
            _actionMessage.value = if (result.isSuccess) {
                "RSVP confirmed!"
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Could not confirm RSVP."
            }
        }
    }

    fun addPrayer(authorName: String, title: String, content: String, category: String) {
        viewModelScope.launch {
            val result = prayerRepo.addPrayer(authorName, title, content, category)
            _actionMessage.value = if (result.isSuccess) {
                "Prayer request shared with the congregation."
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Failed to post prayer request."
            }
        }
    }

    fun prayFor(prayerId: String) {
        viewModelScope.launch {
            val result = prayerRepo.incrementPrayerCount(prayerId)
            if (result.isFailure) {
                _actionMessage.value = result.exceptionOrNull()?.localizedMessage ?: "Unable to record prayer."
            }
        }
    }

    fun togglePrayerAnswered(prayer: PrayerRequest) {
        viewModelScope.launch {
            val result = prayerRepo.toggleAnswered(prayer.id, !prayer.answered)
            _actionMessage.value = if (result.isSuccess) {
                if (!prayer.answered) "Praise God! Marked as answered." else "Updated prayer status."
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Only the author or admin can update status."
            }
        }
    }

    fun publishAnnouncement(title: String, message: String, priority: String) {
        viewModelScope.launch {
            val result = announcementRepo.publishAnnouncement(title, message, priority)
            _actionMessage.value = if (result.isSuccess) {
                "Announcement broadcast to congregation."
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Failed to publish announcement."
            }
        }
    }
}

class AiDevotionalViewModel(appContext: Context) : ViewModel() {
    private val aiRepository = AiRepository()
    private val studyProgressRepository = StudyProgressRepository(appContext)

    val studyProfile: StateFlow<StudyProfile> = studyProgressRepository.observeStudyProfile()
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.e("AiDevotionalVM", "Failed to observe study profile", firestoreError ?: error)
            emit(StudyProfile())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), StudyProfile())

    val currentSkillLevel: StateFlow<BiblicalSkillLevel> = studyProfile
        .map { BiblicalSkillLevel.fromPoints(it.studyPoints) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), BiblicalSkillLevel.SEEKER)

    private val _devotionalState = MutableStateFlow<UiState<DevotionalInsight>>(UiState.Idle)
    val devotionalState: StateFlow<UiState<DevotionalInsight>> = _devotionalState.asStateFlow()

    private val _chatMessages = MutableStateFlow<List<BibleChatMessage>>(emptyList())
    val chatMessages: StateFlow<List<BibleChatMessage>> = _chatMessages.asStateFlow()

    private val _streamingReply = MutableStateFlow<String?>(null)
    val streamingReply: StateFlow<String?> = _streamingReply.asStateFlow()

    private val _isChatLoading = MutableStateFlow(false)
    val isChatLoading: StateFlow<Boolean> = _isChatLoading.asStateFlow()

    private val _chatError = MutableStateFlow<String?>(null)
    val chatError: StateFlow<String?> = _chatError.asStateFlow()

    private val _levelUpBanner = MutableStateFlow<BiblicalSkillLevel?>(null)
    val levelUpBanner: StateFlow<BiblicalSkillLevel?> = _levelUpBanner.asStateFlow()

    fun dismissLevelUpBanner() {
        _levelUpBanner.value = null
    }

    private suspend fun grantPointsAndCheckLevelUp(points: Int, incrementLesson: Boolean) {
        val oldPoints = studyProfile.value.studyPoints
        val oldLevel = BiblicalSkillLevel.fromPoints(oldPoints)
        val result = studyProgressRepository.awardStudyPoints(points, incrementLesson)
        if (result.isSuccess) {
            val newLevel = BiblicalSkillLevel.fromPoints(oldPoints + points)
            if (newLevel.levelNumber > oldLevel.levelNumber) {
                _levelUpBanner.value = newLevel
            }
        }
    }

    fun generateDevotional(topic: String) {
        val level = currentSkillLevel.value
        viewModelScope.launch {
            _devotionalState.value = UiState.Loading
            try {
                val item = aiRepository.generateDailyDevotional(topic, level)
                _devotionalState.value = UiState.Success(item)
                grantPointsAndCheckLevelUp(points = 40, incrementLesson = true)
            } catch (e: TimeoutCancellationException) {
                Log.e("AiDevotionalVM", "AI devotional timed out", e)
                _devotionalState.value = UiState.Error("Generation timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("AiDevotionalVM", "AI devotional failed", e)
                _devotionalState.value = UiState.Error(e.localizedMessage ?: "Failed to generate devotional.")
            }
        }
    }

    fun sendBibleChatMessage(userMessage: String) {
        val trimmed = userMessage.trim()
        if (trimmed.isEmpty() || _isChatLoading.value) return

        val level = currentSkillLevel.value
        val previousHistory = _chatMessages.value
        val userEntry = BibleChatMessage(
            id = UUID.randomUUID().toString(),
            isUser = true,
            text = trimmed,
            levelTitle = level.title
        )

        _chatMessages.value = previousHistory + userEntry
        _isChatLoading.value = true
        _chatError.value = null
        _streamingReply.value = ""

        viewModelScope.launch {
            try {
                val reply = aiRepository.streamBibleChatReply(
                    skillLevel = level,
                    history = previousHistory,
                    userMessage = trimmed,
                    onStreamingText = { partial ->
                        _streamingReply.value = partial
                    }
                )
                val mentorEntry = BibleChatMessage(
                    id = UUID.randomUUID().toString(),
                    isUser = false,
                    text = reply,
                    levelTitle = level.title
                )
                _chatMessages.value = _chatMessages.value + mentorEntry
                _streamingReply.value = null
                _isChatLoading.value = false
                grantPointsAndCheckLevelUp(points = 25, incrementLesson = false)
            } catch (e: TimeoutCancellationException) {
                Log.e("AiDevotionalVM", "AI chat timed out", e)
                _streamingReply.value = null
                _isChatLoading.value = false
                _chatError.value = "Mentor response timed out. Please try again."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("AiDevotionalVM", "AI chat failed", e)
                _streamingReply.value = null
                _isChatLoading.value = false
                _chatError.value = e.localizedMessage ?: "Unable to connect to AI Bible Mentor."
            }
        }
    }
}
