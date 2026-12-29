package br.unir.sigaa.app.data

import android.content.Context
import android.content.SharedPreferences

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

class SessionPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("sigaa_unir_prefs", Context.MODE_PRIVATE)

    init {
        if (!prefs.getBoolean("dynamic_color_default_off_v461", false)) {
            prefs.edit()
                .putBoolean("dynamic_color", false)
                .putBoolean("dynamic_color_default_off_v461", true)
                .apply()
        }
    }

    var savedUsername: String
        get() = SecureCredentialStore.decrypt(prefs.getString("username", "").orEmpty())
        set(value) = prefs.edit().putString("username", SecureCredentialStore.encrypt(value)).apply()

    var savedPassword: String
        get() = SecureCredentialStore.decrypt(prefs.getString("password", "").orEmpty())
        set(value) = prefs.edit().putString("password", SecureCredentialStore.encrypt(value)).apply()

    var rememberCredentials: Boolean
        get() = prefs.getBoolean("remember", true)
        set(value) = prefs.edit().putBoolean("remember", value).apply()

    var useDynamicColor: Boolean
        get() = prefs.getBoolean("dynamic_color", false)
        set(value) = prefs.edit().putBoolean("dynamic_color", value).apply()

    var sigaaThemeId: Int
        get() = prefs.getInt("sigaa_theme_id", 9)
        set(value) = prefs.edit().putInt("sigaa_theme_id", value.coerceIn(1, 12)).apply()

    var themeMode: ThemeMode
        get() = runCatching {
            ThemeMode.valueOf(prefs.getString("theme_mode", ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name)
        }.getOrDefault(ThemeMode.SYSTEM)
        set(value) = prefs.edit().putString("theme_mode", value.name).apply()

    var notificationsEnabled: Boolean
        get() = prefs.getBoolean("notifications_enabled", true)
        set(value) = prefs.edit().putBoolean("notifications_enabled", value).apply()

    var syncIntervalMinutes: Long
        get() = prefs.getLong("sync_interval_minutes", 60L)
        set(value) = prefs.edit().putLong("sync_interval_minutes", value).apply()

    var notifyTasks: Boolean
        get() = prefs.getBoolean("notify_tasks", true)
        set(value) = prefs.edit().putBoolean("notify_tasks", value).apply()

    var notifyGrades: Boolean
        get() = prefs.getBoolean("notify_grades", true)
        set(value) = prefs.edit().putBoolean("notify_grades", value).apply()

    var notifyNewsAndFiles: Boolean
        get() = prefs.getBoolean("notify_news_files", true)
        set(value) = prefs.edit().putBoolean("notify_news_files", value).apply()

    var notifyNextClass: Boolean
        get() = prefs.getBoolean("notify_next_class", true)
        set(value) = prefs.edit().putBoolean("notify_next_class", value).apply()

    var notifyMessages: Boolean
        get() = prefs.getBoolean("notify_messages", true)
        set(value) = prefs.edit().putBoolean("notify_messages", value).apply()

    var deadlineLeadHours: Int
        get() = prefs.getInt("deadline_lead_hours", 24)
        set(value) = prefs.edit().putInt("deadline_lead_hours", value).apply()

    var quietHoursEnabled: Boolean
        get() = prefs.getBoolean("quiet_hours_enabled", true)
        set(value) = prefs.edit().putBoolean("quiet_hours_enabled", value).apply()

    var quietStartHour: Int
        get() = prefs.getInt("quiet_start_hour", 22).coerceIn(0, 23)
        set(value) = prefs.edit().putInt("quiet_start_hour", value.coerceIn(0, 23)).apply()

    var quietEndHour: Int
        get() = prefs.getInt("quiet_end_hour", 7).coerceIn(0, 23)
        set(value) = prefs.edit().putInt("quiet_end_hour", value.coerceIn(0, 23)).apply()

    var syncOnlyOnWifi: Boolean
        get() = prefs.getBoolean("sync_only_wifi", false)
        set(value) = prefs.edit().putBoolean("sync_only_wifi", value).apply()

    var syncRespectBatterySaver: Boolean
        get() = prefs.getBoolean("sync_respect_battery", true)
        set(value) = prefs.edit().putBoolean("sync_respect_battery", value).apply()

    var cachedRuQrDataUrl: String
        get() = prefs.getString("cached_ru_qr_data_url", "").orEmpty()
        set(value) = prefs.edit().putString("cached_ru_qr_data_url", value).apply()

    var cachedRuCardMeta: String
        get() = prefs.getString("cached_ru_card_meta", "").orEmpty()
        set(value) = prefs.edit().putString("cached_ru_card_meta", value).apply()

    var savedJSessionId: String
        get() = SecureCredentialStore.decrypt(prefs.getString("jsessionid_enc", "").orEmpty())
        set(value) = prefs.edit().putString("jsessionid_enc", SecureCredentialStore.encrypt(value)).apply()

    var lastSessionActivityMillis: Long
        get() = prefs.getLong("last_session_activity_ms", 0L)
        set(value) = prefs.edit().putLong("last_session_activity_ms", value).apply()

    var portalModuleOrder: List<String>
        get() = prefs.getString("portal_module_order", "")
            .orEmpty()
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        set(value) = prefs.edit().putString("portal_module_order", value.joinToString(",")).apply()

    // Personalização da Tela Inicial (Turmas)
    var homeShowIntegralization: Boolean
        get() = prefs.getBoolean("home_show_integralization", true)
        set(value) = prefs.edit().putBoolean("home_show_integralization", value).apply()

    var homeShowClassNow: Boolean
        get() = prefs.getBoolean("home_show_class_now", true)
        set(value) = prefs.edit().putBoolean("home_show_class_now", value).apply()

    var homeShowScheduleCard: Boolean
        get() = prefs.getBoolean("home_show_schedule_card", true)
        set(value) = prefs.edit().putBoolean("home_show_schedule_card", value).apply()

    var homeShowHighlightsCard: Boolean
        get() = prefs.getBoolean("home_show_highlights_card", true)
        set(value) = prefs.edit().putBoolean("home_show_highlights_card", value).apply()

    var adaptiveSyncEnabled: Boolean
        get() = prefs.getBoolean("adaptive_sync_enabled", true)
        set(value) = prefs.edit().putBoolean("adaptive_sync_enabled", value).apply()

    var complementaryGoalHours: Int
        get() = prefs.getInt("complementary_goal_hours", 200).coerceIn(20, 600)
        set(value) = prefs.edit().putInt("complementary_goal_hours", value.coerceIn(20, 600)).apply()

    // Próxima janela de matrícula/rematrícula para alertas automáticos (item 3.4)
    var nextEnrollmentStartMillis: Long
        get() = prefs.getLong("next_enrollment_start_ms", 0L)
        set(value) = prefs.edit().putLong("next_enrollment_start_ms", value).apply()

    var nextEnrollmentWindowLabel: String
        get() = prefs.getString("next_enrollment_window_label", "").orEmpty()
        set(value) = prefs.edit().putString("next_enrollment_window_label", value).apply()

    // Cardápio semanal do RU UNIR em cache offline (item 3.1)
    var cachedRuMenuJson: String
        get() = prefs.getString("cached_ru_menu_json", "").orEmpty()
        set(value) = prefs.edit().putString("cached_ru_menu_json", value).apply()

    var cachedRuMenuSavedAtMillis: Long
        get() = prefs.getLong("cached_ru_menu_saved_at_ms", 0L)
        set(value) = prefs.edit().putLong("cached_ru_menu_saved_at_ms", value).apply()

    // Privacidade e Estatísticas 100% Anônimas de Uso (Firestore sigaa-8ee0a, retenção 30 dias)
    val installId: String
        get() {
            val existing = prefs.getString("telemetry_install_id", "").orEmpty()
            if (existing.matches(Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"))) {
                return existing
            }
            val generated = java.util.UUID.randomUUID().toString()
            prefs.edit()
                .putString("telemetry_install_id", generated)
                .remove("telemetry_share_identity")
                .apply()
            return generated
        }

    fun getExistingInstallIdOrNull(): String? =
        prefs.getString("telemetry_install_id", null)
            ?.takeIf { it.matches(Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")) }

    fun resetTelemetryState() {
        prefs.edit()
            .remove("telemetry_install_id")
            .remove("telemetry_first_seen_iso")
            .remove("telemetry_login_count")
            .remove("telemetry_share_identity")
            .putBoolean("telemetry_enabled", false)
            .apply()
    }

    var telemetryEnabled: Boolean
        get() = prefs.getBoolean("telemetry_enabled", true)
        set(value) = prefs.edit().putBoolean("telemetry_enabled", value).apply()

    var telemetryFirstSeenIso: String
        get() = prefs.getString("telemetry_first_seen_iso", "").orEmpty()
        set(value) = prefs.edit().putString("telemetry_first_seen_iso", value).apply()

    var telemetryLoginCount: Int
        get() = prefs.getInt("telemetry_login_count", 0)
        set(value) = prefs.edit().putInt("telemetry_login_count", value.coerceAtLeast(0)).apply()

    // Histórico de buscas recentes da Busca Global (2.5)
    var recentGlobalSearches: List<String>
        get() = runCatching {
            val raw = prefs.getString("recent_global_searches_json", "[]") ?: "[]"
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx -> arr.optString(idx)?.trim()?.takeIf { it.isNotBlank() } }
        }.getOrDefault(emptyList())
        set(value) {
            val arr = org.json.JSONArray()
            value.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(10).forEach { arr.put(it) }
            prefs.edit().putString("recent_global_searches_json", arr.toString()).apply()
        }

    fun addRecentGlobalSearch(query: String): List<String> {
        val clean = query.trim()
        if (clean.length < 2) return recentGlobalSearches
        val updated = (listOf(clean) + recentGlobalSearches.filterNot { it.equals(clean, ignoreCase = true) }).take(10)
        recentGlobalSearches = updated
        return updated
    }

    fun removeRecentGlobalSearch(query: String): List<String> {
        val updated = recentGlobalSearches.filterNot { it.equals(query, ignoreCase = true) }
        recentGlobalSearches = updated
        return updated
    }

    fun clearRecentGlobalSearches(): List<String> {
        recentGlobalSearches = emptyList()
        return emptyList()
    }

    // Respostas do desafio aleatório do SIGAA (CPF, Data de Nascimento, RG, E-mail, Usuário) cifradas via Keystore
    fun getCachedChallengeHint(challengeType: String): String {
        val key = "challenge_hint_${challengeType.uppercase().trim()}"
        return SecureCredentialStore.decrypt(prefs.getString(key, "").orEmpty())
    }

    fun saveCachedChallengeHint(challengeType: String, value: String) {
        val clean = value.trim()
        if (challengeType.isBlank() || clean.isBlank()) return
        val key = "challenge_hint_${challengeType.uppercase().trim()}"
        prefs.edit().putString(key, SecureCredentialStore.encrypt(clean)).apply()
    }

    fun exportNonSecretPreferencesJson(): String {
        val obj = org.json.JSONObject().apply {
            put("sigaaThemeId", sigaaThemeId)
            put("useDynamicColor", useDynamicColor)
            put("themeMode", themeMode.name)
            put("notificationsEnabled", notificationsEnabled)
            put("syncIntervalMinutes", syncIntervalMinutes)
            put("notifyTasks", notifyTasks)
            put("notifyGrades", notifyGrades)
            put("notifyNewsAndFiles", notifyNewsAndFiles)
            put("notifyNextClass", notifyNextClass)
            put("notifyMessages", notifyMessages)
            put("deadlineLeadHours", deadlineLeadHours)
            put("quietHoursEnabled", quietHoursEnabled)
            put("quietStartHour", quietStartHour)
            put("quietEndHour", quietEndHour)
            put("syncOnlyOnWifi", syncOnlyOnWifi)
            put("syncRespectBatterySaver", syncRespectBatterySaver)
            put("adaptiveSyncEnabled", adaptiveSyncEnabled)
            put("portalModuleOrder", portalModuleOrder.joinToString(","))
            put("homeShowIntegralization", homeShowIntegralization)
            put("homeShowClassNow", homeShowClassNow)
            put("homeShowScheduleCard", homeShowScheduleCard)
            put("homeShowHighlightsCard", homeShowHighlightsCard)
            put("complementaryGoalHours", complementaryGoalHours)
        }
        return obj.toString(2)
    }

    fun importNonSecretPreferencesJson(rawJson: String): Boolean = runCatching {
        val obj = org.json.JSONObject(rawJson)
        if (obj.has("sigaaThemeId")) sigaaThemeId = obj.getInt("sigaaThemeId")
        if (obj.has("useDynamicColor")) useDynamicColor = obj.getBoolean("useDynamicColor")
        if (obj.has("themeMode")) {
            runCatching { ThemeMode.valueOf(obj.getString("themeMode")) }.getOrNull()?.let { themeMode = it }
        }
        if (obj.has("notificationsEnabled")) notificationsEnabled = obj.getBoolean("notificationsEnabled")
        if (obj.has("syncIntervalMinutes")) syncIntervalMinutes = obj.getLong("syncIntervalMinutes")
        if (obj.has("notifyTasks")) notifyTasks = obj.getBoolean("notifyTasks")
        if (obj.has("notifyGrades")) notifyGrades = obj.getBoolean("notifyGrades")
        if (obj.has("notifyNewsAndFiles")) notifyNewsAndFiles = obj.getBoolean("notifyNewsAndFiles")
        if (obj.has("notifyNextClass")) notifyNextClass = obj.getBoolean("notifyNextClass")
        if (obj.has("notifyMessages")) notifyMessages = obj.getBoolean("notifyMessages")
        if (obj.has("deadlineLeadHours")) deadlineLeadHours = obj.getInt("deadlineLeadHours")
        if (obj.has("quietHoursEnabled")) quietHoursEnabled = obj.getBoolean("quietHoursEnabled")
        if (obj.has("quietStartHour")) quietStartHour = obj.getInt("quietStartHour")
        if (obj.has("quietEndHour")) quietEndHour = obj.getInt("quietEndHour")
        if (obj.has("syncOnlyOnWifi")) syncOnlyOnWifi = obj.getBoolean("syncOnlyOnWifi")
        if (obj.has("syncRespectBatterySaver")) syncRespectBatterySaver = obj.getBoolean("syncRespectBatterySaver")
        if (obj.has("adaptiveSyncEnabled")) adaptiveSyncEnabled = obj.getBoolean("adaptiveSyncEnabled")
        if (obj.has("portalModuleOrder")) {
            portalModuleOrder = obj.getString("portalModuleOrder").split(",").map { it.trim() }.filter { it.isNotEmpty() }
        }
        if (obj.has("homeShowIntegralization")) homeShowIntegralization = obj.getBoolean("homeShowIntegralization")
        if (obj.has("homeShowClassNow")) homeShowClassNow = obj.getBoolean("homeShowClassNow")
        if (obj.has("homeShowScheduleCard")) homeShowScheduleCard = obj.getBoolean("homeShowScheduleCard")
        if (obj.has("homeShowHighlightsCard")) homeShowHighlightsCard = obj.getBoolean("homeShowHighlightsCard")
        if (obj.has("complementaryGoalHours")) complementaryGoalHours = obj.getInt("complementaryGoalHours")
        true
    }.getOrDefault(false)

    fun clearSessionToken() {
        prefs.edit()
            .remove("jsessionid_enc")
            .remove("last_session_activity_ms")
            .apply()
    }

    fun clearCredentials() {
        prefs.edit()
            .remove("username")
            .remove("password")
            .remove("jsessionid_enc")
            .remove("last_session_activity_ms")
            .putBoolean("remember", false)
            .putBoolean("biometric_lock", false)
            .apply()
    }
}
