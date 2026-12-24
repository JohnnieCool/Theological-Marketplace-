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

class ShopViewModel(
    appContext: Context,
    val currentUserId: String = ""
) : ViewModel() {
    private val shopRepo = ShopRepository(appContext)
    private val poolRepo = PoolRepository(appContext)

    val isAdminUser: Boolean = shopRepo.isMinistryAdmin()

    private val _actionMessage = MutableStateFlow<String?>(null)
    val actionMessage: StateFlow<String?> = _actionMessage.asStateFlow()

    val shopItemsState: StateFlow<UiState<List<ShopItem>>> = shopRepo.observeShopItems()
        .map<List<ShopItem>, UiState<List<ShopItem>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(UiState.Error((firestoreError ?: error).message ?: "Failed to load shop catalog"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val myOrdersState: StateFlow<UiState<List<ShopOrder>>> = shopRepo.observeMyOrders()
        .map<List<ShopOrder>, UiState<List<ShopOrder>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(UiState.Error((firestoreError ?: error).message ?: "Failed to load your orders"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val sellerOrdersState: StateFlow<UiState<List<ShopOrder>>> = shopRepo.observeSellerOrders()
        .map<List<ShopOrder>, UiState<List<ShopOrder>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(UiState.Error((firestoreError ?: error).message ?: "Failed to load seller orders"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val poolRequestsState: StateFlow<UiState<List<PoolRequest>>> = poolRepo.observePoolRequests()
        .map<List<PoolRequest>, UiState<List<PoolRequest>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(UiState.Error((firestoreError ?: error).message ?: "Failed to load Common Assistance Pool"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val poolContributionsState: StateFlow<UiState<List<PoolContribution>>> = poolRepo.observePoolContributions()
        .map<List<PoolContribution>, UiState<List<PoolContribution>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(UiState.Error((firestoreError ?: error).message ?: "Failed to load pool contributions"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val poolSummary: StateFlow<PoolSummary> = combine(poolRequestsState, poolContributionsState) { reqState, contribState ->
        val requests = (reqState as? UiState.Success)?.data.orEmpty()
        val contribs = (contribState as? UiState.Success)?.data.orEmpty()
        val totalPooled = contribs.sumOf { it.amountCents }
        val totalDisbursed = requests.filter { it.status == "DISBURSED" }.sumOf { it.fundedCents }
        PoolSummary(
            totalPooledCents = totalPooled,
            totalDisbursedCents = totalDisbursed,
            availablePoolCents = (totalPooled - totalDisbursed).coerceAtLeast(0),
            openRequestsCount = requests.count { it.status == "OPEN" }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), PoolSummary())

    private val _cart = MutableStateFlow<List<CartLineItem>>(emptyList())
    val cart: StateFlow<List<CartLineItem>> = _cart.asStateFlow()

    val cartTotalCount: StateFlow<Int> = _cart
        .map { items -> items.sumOf { it.quantity } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), 0)

    val cartTotalCents: StateFlow<Int> = _cart
        .map { items -> items.sumOf { it.item.priceCents * it.quantity } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), 0)

    val cartPoolShareCents: StateFlow<Int> = _cart
        .map { items ->
            items.sumOf { line ->
                ((line.item.priceCents * line.quantity) * line.item.poolSharePercent.coerceIn(0, 100)) / 100
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), 0)

    fun clearMessage() {
        _actionMessage.value = null
    }

    fun addToCart(item: ShopItem) {
        if (!item.inStock || item.stockCount <= 0) {
            _actionMessage.value = "${item.name} is currently out of stock."
            return
        }
        val current = _cart.value.toMutableList()
        val index = current.indexOfFirst { it.item.id == item.id }
        if (index >= 0) {
            val existing = current[index]
            if (existing.quantity < item.stockCount) {
                current[index] = existing.copy(quantity = existing.quantity + 1)
                _cart.value = current
                _actionMessage.value = "Added another ${item.name} to bag."
            } else {
                _actionMessage.value = "Maximum available quantity reached for ${item.name}."
            }
        } else {
            current.add(CartLineItem(item = item, quantity = 1))
            _cart.value = current
            _actionMessage.value = "Added ${item.name} to bag."
        }
    }

    fun decrementCartItem(itemId: String) {
        val current = _cart.value.toMutableList()
        val index = current.indexOfFirst { it.item.id == itemId }
        if (index >= 0) {
            val existing = current[index]
            if (existing.quantity > 1) {
                current[index] = existing.copy(quantity = existing.quantity - 1)
            } else {
                current.removeAt(index)
            }
            _cart.value = current
        }
    }

    fun removeFromCart(itemId: String) {
        _cart.value = _cart.value.filterNot { it.item.id == itemId }
    }

    fun placeOrder(
        customerName: String,
        fulfillmentMethod: String,
        shippingAddress: String,
        paymentGatewayUrl: String,
        notes: String,
        onSuccess: () -> Unit = {}
    ) {
        val snapshotCart = _cart.value
        if (snapshotCart.isEmpty()) return
        viewModelScope.launch {
            val result = shopRepo.placeOrder(
                customerName = customerName,
                cart = snapshotCart,
                fulfillmentMethod = fulfillmentMethod,
                shippingAddress = shippingAddress,
                paymentGatewayUrl = paymentGatewayUrl,
                notes = notes
            )
            if (result.isSuccess) {
                _cart.value = emptyList()
                _actionMessage.value = "Order submitted! Track fulfillment in My Orders."
                onSuccess()
            } else {
                _actionMessage.value = result.exceptionOrNull()?.localizedMessage ?: "Failed to submit order."
            }
        }
    }

    fun cancelMyOrder(orderId: String) {
        viewModelScope.launch {
            val result = shopRepo.updateOrderStatus(orderId, "CANCELLED")
            _actionMessage.value = if (result.isSuccess) {
                "Order cancelled."
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Could not cancel order."
            }
        }
    }

    fun updateSellerOrderStatus(orderId: String, status: String) {
        viewModelScope.launch {
            val result = shopRepo.updateOrderStatus(orderId, status)
            _actionMessage.value = if (result.isSuccess) {
                "Order updated to $status."
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Unable to update order status."
            }
        }
    }

    fun addShopItem(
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
    ) {
        viewModelScope.launch {
            val result = shopRepo.addShopItem(
                sellerName = sellerName,
                name = name,
                description = description,
                category = category,
                fulfillmentType = fulfillmentType,
                supplierName = supplierName,
                shippingEstimate = shippingEstimate,
                priceCents = priceCents,
                stockCount = stockCount,
                poolSharePercent = poolSharePercent,
                featured = featured,
                productUrl = productUrl
            )
            _actionMessage.value = if (result.isSuccess) {
                "Product published to Ministry Shop."
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Failed to publish product."
            }
        }
    }

    fun updateShopItem(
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
    ) {
        viewModelScope.launch {
            val result = shopRepo.updateShopItem(
                itemId = itemId,
                sellerName = sellerName,
                name = name,
                description = description,
                category = category,
                fulfillmentType = fulfillmentType,
                supplierName = supplierName,
                shippingEstimate = shippingEstimate,
                priceCents = priceCents,
                stockCount = stockCount,
                poolSharePercent = poolSharePercent,
                inStock = inStock,
                featured = featured,
                productUrl = productUrl
            )
            _actionMessage.value = if (result.isSuccess) {
                "Product updated in Ministry Shop."
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Failed to update product."
            }
        }
    }

    fun deleteShopItem(itemId: String) {
        viewModelScope.launch {
            val result = shopRepo.deleteShopItem(itemId)
            _actionMessage.value = if (result.isSuccess) {
                "Product removed from shop."
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Only the product seller or admin can remove this item."
            }
        }
    }

    fun seedStarterCatalog() {
        viewModelScope.launch {
            val result = shopRepo.seedStarterCatalog()
            _actionMessage.value = if (result.isSuccess) {
                "Starter Ministry Shop catalog loaded."
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Failed to load starter catalog."
            }
        }
    }

    fun createPoolRequest(
        requesterName: String,
        title: String,
        description: String,
        category: String,
        requestedCents: Int,
        paymentLink: String
    ) {
        viewModelScope.launch {
            val result = poolRepo.createPoolRequest(requesterName, title, description, category, requestedCents, paymentLink)
            _actionMessage.value = if (result.isSuccess) {
                "Assistance request shared with the Common Pool."
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Failed to post assistance request."
            }
        }
    }

    fun contributeToPool(
        contributorName: String,
        targetRequest: PoolRequest?,
        amountCents: Int,
        gatewayNote: String
    ) {
        viewModelScope.launch {
            val result = poolRepo.contributeToPool(contributorName, targetRequest, amountCents, gatewayNote)
            _actionMessage.value = if (result.isSuccess) {
                "Contribution pledge recorded in the Common Pool!"
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Failed to record contribution."
            }
        }
    }

    fun markPoolRequestDisbursed(requestId: String) {
        viewModelScope.launch {
            val result = poolRepo.markDisbursed(requestId)
            _actionMessage.value = if (result.isSuccess) {
                "Marked support as received & disbursed."
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Unable to update status."
            }
        }
    }
}


