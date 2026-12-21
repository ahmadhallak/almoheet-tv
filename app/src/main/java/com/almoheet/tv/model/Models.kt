package com.almoheet.tv.model

import com.almoheet.tv.BuildConfig

data class DeveloperInfo(
    val name: String,
    val phone: String,
    val whatsapp: String,
    val telegram: String,
    val note: String
)

data class TierFeatures(
    val maxQuality: String, // "MEDIUM" (720p), "HIGH" (1080p), "AUTO" (4K/Best)
    val maxQualityLabel: String,
    val allowLiveTv: Boolean,
    val allowSeries: Boolean,
    val allowMovies: Boolean,
    val allowSportsVod: Boolean,
    val allowKids: Boolean,
    val allowCustomChannels: Boolean,
    val allowBackupStreams: Boolean,
    val allowAutoPlayLastChannel: Boolean,
    val maxFavorites: Int,
    val featureSummaryArabic: List<String>
)

enum class SubscriptionTier(
    val id: String,
    val shortCode: String,
    val arabicName: String,
    val badgeIcon: String,
    val defaultDays: Int,
    val features: TierFeatures
) {
    TRIAL(
        id = "TRIAL",
        shortCode = "T",
        arabicName = "تجربة مجانية",
        badgeIcon = "🎁",
        defaultDays = 3,
        features = TierFeatures(
            maxQuality = "HIGH",
            maxQualityLabel = "HD 720p",
            allowLiveTv = true,
            allowSeries = true,
            allowMovies = true,
            allowSportsVod = true,
            allowKids = true,
            allowCustomChannels = false,
            allowBackupStreams = false,
            allowAutoPlayLastChannel = true,
            maxFavorites = 25,
            featureSummaryArabic = listOf(
                "البث المباشر وقسم الأفلام والمسلسلات",
                "قسم الأطفال KIDS ZONE",
                "حفظ حتى 25 قناة في المفضلة",
                "تجربة مجانية كاملة الميزات"
            )
        )
    ),
    BASIC(
        id = "BASIC",
        shortCode = "B",
        arabicName = "الباقة الأساسية",
        badgeIcon = "⭐",
        defaultDays = 30,
        features = TierFeatures(
            maxQuality = "HIGH",
            maxQualityLabel = "FHD 1080p",
            allowLiveTv = true,
            allowSeries = true,
            allowMovies = true,
            allowSportsVod = true,
            allowKids = true,
            allowCustomChannels = false,
            allowBackupStreams = false,
            allowAutoPlayLastChannel = true,
            maxFavorites = 50,
            featureSummaryArabic = listOf(
                "جميع قنوات البث المباشر بجودة FHD 1080p",
                "مكتبة المسلسلات + قسم الأطفال",
                "حفظ حتى 20 قناة في المفضلة",
                "التشغيل التلقائي لآخر قناة",
                "حماية كاملة لجهاز تلفاز واحد فقط"
            )
        )
    ),
    GOLD(
        id = "GOLD",
        shortCode = "G",
        arabicName = "الباقة الذهبية",
        badgeIcon = "🏅",
        defaultDays = 180,
        features = TierFeatures(
            maxQuality = "AUTO",
            maxQualityLabel = "4K UHD",
            allowLiveTv = true,
            allowSeries = true,
            allowMovies = true,
            allowSportsVod = true,
            allowKids = true,
            allowCustomChannels = true,
            allowBackupStreams = true,
            allowAutoPlayLastChannel = true,
            maxFavorites = 50,
            featureSummaryArabic = listOf(
                "بث مباشر فائق الجودة حتى 4K UHD",
                "فتح كامل مكتبة الأفلام والمسلسلات والرياضة والأطفال",
                "سيرفرات البث الاحتياطية عند التقطيع",
                "إضافة قنواتك الخاصة + حتى 50 قناة مفضلة",
                "حماية كاملة لجهاز تلفاز واحد فقط"
            )
        )
    ),
    ROYAL(
        id = "ROYAL",
        shortCode = "R",
        arabicName = "الباقة الملكية VIP",
        badgeIcon = "👑",
        defaultDays = 365,
        features = TierFeatures(
            maxQuality = "AUTO",
            maxQualityLabel = "4K UHD+",
            allowLiveTv = true,
            allowSeries = true,
            allowMovies = true,
            allowSportsVod = true,
            allowKids = true,
            allowCustomChannels = true,
            allowBackupStreams = true,
            allowAutoPlayLastChannel = true,
            maxFavorites = Int.MAX_VALUE,
            featureSummaryArabic = listOf(
                "أعلى جودة بث متاحة 4K UHD+ بدون قيود",
                "وصول غير محدود لجميع الأقسام (أفلام، مسلسلات، رياضة، أطفال)",
                "مفضلة غير محدودة + قنوات خاصة + سيرفرات احتياطية",
                "ملف مشترك معزول وخاص بالكامل",
                "حماية صارمة لجهاز تلفاز واحد فقط"
            )
        )
    );

    companion object {
        fun fromIdOrDays(tierId: String?, durationDays: Int, planName: String = ""): SubscriptionTier {
            val normalized = tierId?.trim()?.uppercase().orEmpty()
            values().firstOrNull { it.id == normalized || it.shortCode == normalized }?.let { return it }
            val lowerPlan = planName.lowercase()
            return when {
                lowerPlan.contains("ملكي") || lowerPlan.contains("royal") || durationDays >= 360 -> ROYAL
                lowerPlan.contains("ذهبي") || lowerPlan.contains("gold") || lowerPlan.contains("نخبة") || durationDays >= 150 -> GOLD
                durationDays <= 3 && (lowerPlan.contains("تجرب") || lowerPlan.contains("trial")) -> TRIAL
                else -> BASIC
            }
        }
    }
}

data class SubscriptionCode(
    val code: String,
    val planName: String,
    val durationDays: Int,
    val boundDeviceId: String = "", // Empty = unbound (auto-binds on first login), otherwise locked to 1 Device ID
    val tier: String = "", // "BASIC", "GOLD", "ROYAL"
    val subscriberId: String = "", // Unique internal subscriber ID (e.g. SUB-8F2A19)
    val subscriberName: String = "", // Private admin label (never exposed to other subscribers)
    val maxDevices: Int = 1, // Strictly 1 device per code
    val isActive: Boolean = true, // Admin can suspend/revoke a code
    val activatedAtMs: Long = 0L,
    val expiresAtMs: Long = 0L
) {
    fun resolvedTier(): SubscriptionTier =
        SubscriptionTier.fromIdOrDays(tier, durationDays, planName)
}

data class ChannelCategory(
    val id: String,
    val name: String,
    val icon: String = "📺"
)

data class Channel(
    val id: String,
    val number: Int,
    val name: String,
    val categoryId: String,
    val logoUrl: String,
    val streamUrl: String,
    val quality: String = "FHD",
    val currentProgram: String = "بث مباشر على مدار الساعة",
    val backupStreamUrl: String = ""
)

data class MediaItem(
    val id: String,
    val title: String,
    val section: String, // "series", "movies", "sports", "kids"
    val badge: String,
    val rating: String,
    val year: String,
    val description: String,
    val posterUrl: String,
    val streamUrl: String
)

data class AppUpdateInfo(
    val latestVersionCode: Int = BuildConfig.VERSION_CODE,
    val latestVersionName: String = BuildConfig.VERSION_NAME,
    val apkUrl: String = "",
    val releaseNotes: String = "",
    val minimumSupportedVersionCode: Int = BuildConfig.VERSION_CODE,
    val forceUpdate: Boolean = false
)

data class GistDatabasePayload(
    val developerInfo: DeveloperInfo,
    val subscriptionCodes: List<SubscriptionCode>,
    val categories: List<ChannelCategory>,
    val channels: List<Channel>,
    val mediaItems: List<MediaItem>,
    val appUpdateInfo: AppUpdateInfo = AppUpdateInfo()
)

data class WeatherLocationState(
    val city: String,
    val country: String,
    val tempCelsius: Int,
    val conditionText: String,
    val iconEmoji: String
)
