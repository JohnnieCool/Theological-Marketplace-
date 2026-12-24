package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class ChurchEvent(
    @DocumentId val id: String = "",
    val userId: String = "",
    val visibility: String = "congregation",
    val title: String = "",
    val description: String = "",
    val category: String = "Service",
    val date: String = "",
    val time: String = "",
    val location: String = "",
    val organizer: String = "",
    val status: String = "SCHEDULED",
    val capacity: Int = 200,
    val rsvpCount: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class EventRsvp(
    @DocumentId val id: String = "",
    val userId: String = "",
    val attending: Boolean = false,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PrayerRequest(
    @DocumentId val id: String = "",
    val userId: String = "",
    val visibility: String = "congregation",
    val authorName: String = "",
    val title: String = "",
    val content: String = "",
    val category: String = "Healing",
    val prayerCount: Int = 0,
    val answered: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Announcement(
    @DocumentId val id: String = "",
    val userId: String = "",
    val visibility: String = "congregation",
    val title: String = "",
    val message: String = "",
    val priority: String = "NORMAL",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class StudyProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val studyPoints: Int = 0,
    val lessonsCompleted: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

enum class BiblicalSkillLevel(
    val levelNumber: Int,
    val title: String,
    val subtitle: String,
    val scriptureAnchor: String,
    val minPoints: Int,
    val nextLevelPoints: Int?,
    val focusDescription: String,
    val samplePrompts: List<String>
) {
    SEEKER(
        levelNumber = 1,
        title = "Seeker",
        subtitle = "Pure Spiritual Milk",
        scriptureAnchor = "1 Peter 2:2",
        minPoints = 0,
        nextLevelPoints = 100,
        focusDescription = "Foundational Gospel truths, the grace of Jesus Christ, and approachable Scripture walkthroughs.",
        samplePrompts = listOf(
            "Explain John 3:16 simply",
            "How do I start reading the Bible?",
            "Why does Jesus call Himself the Good Shepherd?"
        )
    ),
    DISCIPLE(
        levelNumber = 2,
        title = "Disciple",
        subtitle = "Walking in His Word",
        scriptureAnchor = "John 8:31",
        minPoints = 100,
        nextLevelPoints = 250,
        focusDescription = "Daily obedience, prayer rhythms, Beatitudes, and applying Jesus' teachings to everyday decisions.",
        samplePrompts = listOf(
            "How do I practice forgiveness like Matthew 18?",
            "Walk me through the Lord's Prayer",
            "Quiz me on the Fruit of the Spirit"
        )
    ),
    BEREAN(
        levelNumber = 3,
        title = "Berean",
        subtitle = "Examining Scripture Daily",
        scriptureAnchor = "Acts 17:11",
        minPoints = 250,
        nextLevelPoints = 500,
        focusDescription = "Cross-referencing Old & New Testaments, historical context, and verifying claims directly in Scripture.",
        samplePrompts = listOf(
            "How does Isaiah 53 point to the Cross?",
            "Compare faith & works in Romans 4 and James 2",
            "Test my knowledge on the Book of Acts"
        )
    ),
    WORKER(
        levelNumber = 4,
        title = "Worker",
        subtitle = "Rightly Dividing Truth",
        scriptureAnchor = "2 Timothy 2:15",
        minPoints = 500,
        nextLevelPoints = 900,
        focusDescription = "Sound hermeneutics, covenant theology, epistle structure, and guarding against misinterpretation.",
        samplePrompts = listOf(
            "Explain the New Covenant in Hebrews 8-10",
            "What is the context of Philippians 4:13?",
            "Give me a doctrinal study challenge"
        )
    ),
    SHEPHERD(
        levelNumber = 5,
        title = "Shepherd-Teacher",
        subtitle = "Solid Food & Equipping",
        scriptureAnchor = "Hebrews 5:14",
        minPoints = 900,
        nextLevelPoints = null,
        focusDescription = "Discipling others, pastoral apologetics, leading small-group studies, and teaching sound doctrine in love.",
        samplePrompts = listOf(
            "Help me outline a small-group lesson on Ephesians 4",
            "How do I answer tough questions about suffering?",
            "Challenge me with an elder-level Bible discussion"
        )
    );

    companion object {
        fun fromPoints(points: Int): BiblicalSkillLevel {
            return entries.lastOrNull { points >= it.minPoints } ?: SEEKER
        }
    }
}

data class BibleChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val levelTitle: String = ""
)

data class DevotionalInsight(
    val title: String = "",
    val scripture: String = "",
    val historicalContext: String = "",
    val reflection: String = "",
    val actionSteps: List<String> = emptyList(),
    val prayer: String = ""
)

data class MinistryInsights(
    val totalEvents: Int = 0,
    val liveNowCount: Int = 0,
    val totalRsvps: Int = 0,
    val totalCapacity: Int = 0,
    val topCategory: String = "Service",
    val categoryCounts: Map<String, Int> = emptyMap(),
    val totalPrayers: Int = 0,
    val totalPrayersLifted: Int = 0,
    val answeredPrayersCount: Int = 0,
    val nextEvent: ChurchEvent? = null
)

@Keep
@IgnoreExtraProperties
data class ShopItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val visibility: String = "congregation",
    val sellerName: String = "Ministry Team",
    val name: String = "",
    val description: String = "",
    val category: String = "Books",
    val fulfillmentType: String = "CHURCH_PICKUP",
    val supplierName: String = "Will of the Son Sanctuary",
    val shippingEstimate: String = "Sunday Pickup",
    val priceCents: Int = 0,
    val stockCount: Int = 25,
    val poolSharePercent: Int = 10,
    val inStock: Boolean = true,
    val featured: Boolean = false,
    val productUrl: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class CartLineItem(
    val item: ShopItem,
    val quantity: Int = 1
)

@Keep
@IgnoreExtraProperties
data class ShopOrder(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sellerUserId: String = "",
    val customerName: String = "",
    val customerEmail: String = "",
    val itemsSummary: String = "",
    val totalCents: Int = 0,
    val poolContributionCents: Int = 0,
    val itemCount: Int = 1,
    val fulfillmentMethod: String = "Church Pickup",
    val shippingAddress: String = "",
    val paymentGatewayUrl: String = "",
    val status: String = "PENDING",
    val notes: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PoolRequest(
    @DocumentId val id: String = "",
    val userId: String = "",
    val visibility: String = "congregation",
    val requesterName: String = "",
    val title: String = "",
    val description: String = "",
    val category: String = "Groceries",
    val requestedCents: Int = 5000,
    val fundedCents: Int = 0,
    val status: String = "OPEN",
    val paymentLink: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PoolContribution(
    @DocumentId val id: String = "",
    val userId: String = "",
    val visibility: String = "congregation",
    val contributorName: String = "",
    val targetRequestId: String = "",
    val targetTitle: String = "",
    val amountCents: Int = 0,
    val sourceType: String = "MEMBER_PLEDGE",
    val gatewayNote: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

data class PoolSummary(
    val totalPooledCents: Int = 0,
    val totalDisbursedCents: Int = 0,
    val availablePoolCents: Int = 0,
    val openRequestsCount: Int = 0
)


