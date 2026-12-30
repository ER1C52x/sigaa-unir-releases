package br.unir.sigaa.app

import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import br.unir.sigaa.app.data.*
import br.unir.sigaa.app.notifications.SigaaAlertCategory
import br.unir.sigaa.app.notifications.SigaaNotificationCenter
import br.unir.sigaa.app.notifications.SigaaNotificationItem
import br.unir.sigaa.app.notifications.SigaaSyncScheduler
import br.unir.sigaa.app.widget.SigaaTodayWidgetProvider
import br.unir.sigaa.sdk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class SigaaAppViewModel(application: Application) : AndroidViewModel(application) {
    val sdk = SigaaClient()
    private val prefs = SessionPreferences(application)
    private val plannerRepo = ActivityPlannerRepository(application)
    private val notificationCenter = SigaaNotificationCenter(application)
    private val offlineCache = SigaaOfflineCache(application)
    private val diskAvatarCache = DiskAvatarCache(application)
    private val offlineDownloadsRepo = OfflineDownloadsRepository(application)
    private val officialDocsCache = OfficialDocumentsCache(application)
    private var pendingColdStartDeepLink: DeepLinkEvent? = null
    @Volatile
    private var lastFeedSyncMillis: Long = 0L
    private val activeUserLoads = java.util.concurrent.atomic.AtomicInteger(0)

    private inline suspend fun <T> withUserPriority(block: suspend () -> T): T {
        activeUserLoads.incrementAndGet()
        return try {
            block()
        } finally {
            activeUserLoads.decrementAndGet()
        }
    }

    private val initialCache = offlineCache.load()
    private val canAutoLoginOnStart: Boolean =
        prefs.rememberCredentials &&
            prefs.savedUsername.isNotBlank() &&
            prefs.savedPassword.isNotBlank()
    private val hasInitialFeedCache: Boolean =
        initialCache.profile != null && initialCache.courses.isNotEmpty()
    private val initialValidRuQr: String =
        prefs.cachedRuQrDataUrl.takeIf { br.unir.sigaa.app.ui.components.isValidCachedQrDataUrl(it) }
            ?: run {
                if (prefs.cachedRuQrDataUrl.isNotBlank()) prefs.cachedRuQrDataUrl = ""
                ""
            }

    private val _uiState = MutableStateFlow(
        MainUiState(
            isLoggedIn = canAutoLoginOnStart && hasInitialFeedCache,
            isAutoLoggingIn = canAutoLoginOnStart && !hasInitialFeedCache,
            isSyncingBackground = canAutoLoginOnStart && hasInitialFeedCache,
            savedUsername = prefs.savedUsername,
            savedPassword = prefs.savedPassword,
            rememberCredentials = prefs.rememberCredentials,
            useDynamicColor = prefs.useDynamicColor,
            sigaaThemeId = initialCache.profile?.sigaaThemeId ?: prefs.sigaaThemeId,
            themeMode = prefs.themeMode,
            homeShowIntegralization = prefs.homeShowIntegralization,
            homeShowClassNow = prefs.homeShowClassNow,
            homeShowScheduleCard = prefs.homeShowScheduleCard,
            homeShowHighlightsCard = prefs.homeShowHighlightsCard,
            complementaryGoalHours = prefs.complementaryGoalHours,
            recentGlobalSearches = prefs.recentGlobalSearches,
            cachedOfficialDocs = officialDocsCache.loadAll(),
            notificationsEnabled = prefs.notificationsEnabled,
            syncIntervalMinutes = prefs.syncIntervalMinutes,
            notifyTasks = prefs.notifyTasks,
            notifyGrades = prefs.notifyGrades,
            notifyNewsAndFiles = prefs.notifyNewsAndFiles,
            notifyNextClass = prefs.notifyNextClass,
            notifyMessages = prefs.notifyMessages,
            deadlineLeadHours = prefs.deadlineLeadHours,
            quietHoursEnabled = prefs.quietHoursEnabled,
            quietStartHour = prefs.quietStartHour,
            quietEndHour = prefs.quietEndHour,
            syncOnlyOnWifi = prefs.syncOnlyOnWifi,
            syncRespectBatterySaver = prefs.syncRespectBatterySaver,
            adaptiveSyncEnabled = prefs.adaptiveSyncEnabled,
            telemetryEnabled = prefs.telemetryEnabled,
            notifications = notificationCenter.loadInbox(),
            customPosts = plannerRepo.loadAll(),
            offlineDownloads = offlineDownloadsRepo.loadAll(),
            cachedRuQrDataUrl = initialValidRuQr,
            cachedRuCardMeta = prefs.cachedRuCardMeta,
            cachedRuMenuJson = prefs.cachedRuMenuJson,
            cachedRuMenuSavedAtMillis = prefs.cachedRuMenuSavedAtMillis,
            profile = initialCache.profile,
            courses = initialCache.courses,
            gradesReport = initialCache.gradesReport,
            lastSyncedMillis = initialCache.lastSyncedMillis,
            portalServices = PortalServicesUiState(
                mailbox = initialCache.mailbox,
                activeCalendar = initialCache.calendarDetail,
                enrollmentOnline = initialCache.enrollmentOnline,
                complementaryActivities = initialCache.complementaryActivities,
                saeReport = initialCache.saeReport,
                researchReport = initialCache.researchReport,
                extensionReport = initialCache.extensionReport,
                monitoringReport = initialCache.monitoringReport,
                associatedActionsReport = initialCache.associatedActionsReport,
                internshipsReport = initialCache.internshipsReport,
                libraryExtraReport = initialCache.libraryExtraReport,
            ),
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val imageCache = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

    init {
        notificationCenter.ensureChannels()
        if (canAutoLoginOnStart) {
            performAutoLogin(silentWithCache = hasInitialFeedCache)
        }
        startSessionWatchdog()
        checkForAppUpdate()
    }

    fun checkForAppUpdate() {
        viewModelScope.launch {
            val update = br.unir.sigaa.app.data.AppUpdateChecker.checkForUpdate()
            if (update != null) {
                _uiState.update { it.copy(availableUpdate = update) }
                if (prefs.notificationsEnabled) {
                    val posted = notificationCenter.postAppUpdateNotification(update)
                    if (posted != null) {
                        _uiState.update { it.copy(notifications = notificationCenter.loadInbox()) }
                    }
                }
            } else {
                _uiState.update { it.copy(availableUpdate = null) }
            }
        }
    }

    fun dismissUpdateBanner() {
        val code = _uiState.value.availableUpdate?.versionCode ?: return
        _uiState.update { it.copy(dismissedUpdateVersionCode = code) }
    }

    fun openUpdatePage(url: String) {
        val target = url.ifBlank { br.unir.sigaa.app.data.AppUpdateChecker.DOWNLOAD_PAGE_URL }
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            getApplication<Application>().startActivity(intent)
        }.onFailure {
            _uiState.update { it.copy(snackbarMessage = "Não foi possível abrir o link de atualização.") }
        }
    }

    /**
     * Monitor de expiração de sessão SIGAA (35 min):
     * Quando faltar <= 5 min, exibe a pílula no cabeçalho e renova silenciosamente em segundo plano
     * para o usuário nunca perder a sessão no meio do uso.
     */
    private fun startSessionWatchdog() {
        viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(30_000L)
                val state = _uiState.value
                if (!state.isLoggedIn || state.isOfflineMode || state.isRenewingSession) continue
                val lastAct = sdk.lastSessionActivityMillis.takeIf { it > 0L } ?: continue
                val elapsedMin = ((System.currentTimeMillis() - lastAct) / 60_000L).toInt()
                val remainingMin = (35 - elapsedMin).coerceAtLeast(0)
                if (remainingMin <= 5) {
                    _uiState.update {
                        it.copy(
                            sessionExpiringMinutes = remainingMin.coerceAtLeast(1),
                            isRenewingSession = true,
                        )
                    }
                    runCatching {
                        sdk.renewSessionSilently()
                        persistActiveSessionToken()
                    }
                    kotlinx.coroutines.delay(1_500L)
                    _uiState.update {
                        it.copy(
                            sessionExpiringMinutes = null,
                            isRenewingSession = false,
                        )
                    }
                } else if (state.sessionExpiringMinutes != null) {
                    _uiState.update { it.copy(sessionExpiringMinutes = null) }
                }
            }
        }
    }

    private fun persistActiveSessionToken() {
        val jsid = sdk.getCurrentJSessionId()
        if (!jsid.isNullOrBlank()) {
            prefs.savedJSessionId = jsid
            prefs.lastSessionActivityMillis = System.currentTimeMillis()
        }
    }

    private var pendingUndoAction: (() -> Unit)? = null

    fun clearSnackbar() {
        pendingUndoAction = null
        _uiState.update { it.copy(snackbarMessage = null, snackbarUndoActionLabel = null) }
    }

    fun performSnackbarUndo() {
        val action = pendingUndoAction
        pendingUndoAction = null
        _uiState.update { it.copy(snackbarMessage = null, snackbarUndoActionLabel = null) }
        action?.invoke()
    }

    fun consumePendingTabNavigation() {
        _uiState.update { it.copy(pendingTabNavigation = null) }
    }

    fun setDynamicColor(enabled: Boolean) {
        prefs.useDynamicColor = enabled
        _uiState.update { it.copy(useDynamicColor = enabled) }
        AppIconManager.applyForTheme(getApplication(), _uiState.value.sigaaThemeId, enabled)
        SigaaTodayWidgetProvider.refreshAll(getApplication())
    }

    fun selectSigaaThemeColor(themeId: Int) {
        val safeId = themeId.coerceIn(1, 12)
        prefs.sigaaThemeId = safeId
        prefs.useDynamicColor = false
        AppIconManager.applyForTheme(getApplication(), safeId, false)
        SigaaTodayWidgetProvider.refreshAll(getApplication())
        _uiState.update {
            it.copy(
                sigaaThemeId = safeId,
                useDynamicColor = false,
                profile = it.profile?.copy(sigaaThemeId = safeId),
            )
        }
        if (!_uiState.value.isOfflineMode && _uiState.value.isLoggedIn) {
            viewModelScope.launch {
                val res = runCatching { sdk.setSigaaThemeColor(safeId) }.getOrNull()
                if (res != null) {
                    _uiState.update { it.copy(snackbarMessage = res.message) }
                }
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.themeMode = mode
        _uiState.update { it.copy(themeMode = mode) }
        SigaaTodayWidgetProvider.refreshAll(getApplication())
    }

    fun clearOfflineCache() {
        offlineCache.clear()
        officialDocsCache.clear()
        imageCache.clear()
        diskAvatarCache.clear()
        _uiState.update {
            it.copy(
                lastSyncedMillis = 0L,
                cachedOfficialDocs = emptyMap(),
                snackbarMessage = "Cache offline, PDFs e fotos locais limpos com sucesso.",
            )
        }
    }

    // --- 2.5: Histórico de Buscas Recentes (Busca Global) ---

    fun recordRecentGlobalSearch(query: String) {
        val updated = prefs.addRecentGlobalSearch(query)
        _uiState.update { it.copy(recentGlobalSearches = updated) }
    }

    fun removeRecentGlobalSearch(query: String) {
        val updated = prefs.removeRecentGlobalSearch(query)
        _uiState.update { it.copy(recentGlobalSearches = updated) }
    }

    fun clearRecentGlobalSearches() {
        val updated = prefs.clearRecentGlobalSearches()
        _uiState.update { it.copy(recentGlobalSearches = updated) }
    }

    // --- Deep Link Handler (ao tocar em uma notificação) ---

    fun consumePendingPortalModule() {
        _uiState.update { it.copy(pendingPortalModule = null) }
    }

    fun consumePendingShortcutAction() {
        _uiState.update { it.copy(pendingShortcutAction = null) }
    }

    fun flushPendingDeepLinkIfLoggedIn() {
        val pending = pendingColdStartDeepLink ?: return
        if (_uiState.value.isLoggedIn) {
            pendingColdStartDeepLink = null
            handleDeepLink(pending)
        }
    }

    fun handleDeepLink(event: DeepLinkEvent) {
        val state = _uiState.value
        if (!state.isLoggedIn) {
            pendingColdStartDeepLink = event
            return
        }
        if (!event.shortcutAction.isNullOrBlank()) {
            _uiState.update { it.copy(activeCourseDetail = null, pendingShortcutAction = event.shortcutAction) }
            return
        }
        if (!event.courseId.isNullOrBlank()) {
            val targetCourse = state.courses.firstOrNull { it.frontEndIdTurma == event.courseId }
            if (targetCourse != null) {
                val targetSection = event.sectionName?.let { name ->
                    CourseSection.entries.firstOrNull { it.name == name }
                } ?: CourseSection.PRINCIPAL
                openCourse(targetCourse, initialSection = targetSection)
                return
            }
        }
        if (!event.portalModuleName.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    activeCourseDetail = null,
                    pendingTabNavigation = "PORTAL",
                    pendingPortalModule = event.portalModuleName,
                )
            }
            return
        }
        if (!event.tabName.isNullOrBlank()) {
            _uiState.update { it.copy(activeCourseDetail = null, pendingTabNavigation = event.tabName) }
        }
    }

    // --- Notificações & WorkManager ---

    fun setNotificationsEnabled(enabled: Boolean) {
        prefs.notificationsEnabled = enabled
        _uiState.update { it.copy(notificationsEnabled = enabled) }
        val ctx = getApplication<Application>()
        if (enabled) {
            SigaaSyncScheduler.schedulePeriodic(ctx, prefs.syncIntervalMinutes)
            _uiState.update { it.copy(snackbarMessage = "Notificações em segundo plano ativadas!") }
        } else {
            SigaaSyncScheduler.cancel(ctx)
            _uiState.update { it.copy(snackbarMessage = "Sincronização em segundo plano pausada.") }
        }
    }

    fun setSyncIntervalMinutes(minutes: Long) {
        prefs.syncIntervalMinutes = minutes
        _uiState.update { it.copy(syncIntervalMinutes = minutes) }
        if (prefs.notificationsEnabled) {
            SigaaSyncScheduler.schedulePeriodic(getApplication(), minutes)
        }
    }

    fun setSyncOnlyOnWifi(enabled: Boolean) {
        prefs.syncOnlyOnWifi = enabled
        _uiState.update { it.copy(syncOnlyOnWifi = enabled) }
        if (prefs.notificationsEnabled) {
            SigaaSyncScheduler.schedulePeriodic(getApplication(), prefs.syncIntervalMinutes)
        }
    }

    fun setSyncRespectBatterySaver(enabled: Boolean) {
        prefs.syncRespectBatterySaver = enabled
        _uiState.update { it.copy(syncRespectBatterySaver = enabled) }
        if (prefs.notificationsEnabled) {
            SigaaSyncScheduler.schedulePeriodic(getApplication(), prefs.syncIntervalMinutes)
        }
    }

    fun setNotifyTasks(enabled: Boolean) {
        prefs.notifyTasks = enabled
        _uiState.update { it.copy(notifyTasks = enabled) }
    }

    fun setNotifyGrades(enabled: Boolean) {
        prefs.notifyGrades = enabled
        _uiState.update { it.copy(notifyGrades = enabled) }
    }

    fun setNotifyMessages(enabled: Boolean) {
        prefs.notifyMessages = enabled
        _uiState.update { it.copy(notifyMessages = enabled) }
    }

    fun setQuietHours(enabled: Boolean, startHour: Int = prefs.quietStartHour, endHour: Int = prefs.quietEndHour) {
        prefs.quietHoursEnabled = enabled
        prefs.quietStartHour = startHour
        prefs.quietEndHour = endHour
        _uiState.update {
            it.copy(
                quietHoursEnabled = enabled,
                quietStartHour = startHour.coerceIn(0, 23),
                quietEndHour = endHour.coerceIn(0, 23),
            )
        }
    }

    fun setNotifyNewsAndFiles(enabled: Boolean) {
        prefs.notifyNewsAndFiles = enabled
        _uiState.update { it.copy(notifyNewsAndFiles = enabled) }
    }

    fun setNotifyNextClass(enabled: Boolean) {
        prefs.notifyNextClass = enabled
        _uiState.update { it.copy(notifyNextClass = enabled) }
    }

    fun setDeadlineLeadHours(hours: Int) {
        prefs.deadlineLeadHours = hours
        _uiState.update { it.copy(deadlineLeadHours = hours) }
    }

    fun triggerInstantSyncCheck() {
        SigaaSyncScheduler.runNow(getApplication())
        _uiState.update {
            it.copy(snackbarMessage = "Verificando novas tarefas, notas e notícias em segundo plano...")
        }
    }

    fun sendTestNotification() {
        val firstCourse = _uiState.value.courses.firstOrNull()
        notificationCenter.postNotification(
            category = SigaaAlertCategory.TAREFA,
            title = "Notificações SIGAA UNIR ativas!",
            body = "Toque para testar o deep link direto para a Turma Virtual.",
            courseName = firstCourse?.name ?: "SIGAA Expressive",
            deepLinkCourseId = firstCourse?.frontEndIdTurma,
            deepLinkSection = CourseSection.ATIVIDADES.name,
            allowRepeat = true,
        )
        _uiState.update {
            it.copy(
                notifications = notificationCenter.loadInbox(),
                snackbarMessage = "Notificação de teste enviada!",
            )
        }
    }

    fun refreshNotificationsInbox() {
        _uiState.update { it.copy(notifications = notificationCenter.loadInbox()) }
    }

    fun markAllNotificationsRead() {
        _uiState.update { it.copy(notifications = notificationCenter.markAllRead()) }
    }

    fun clearNotifications() {
        _uiState.update { it.copy(notifications = notificationCenter.clearInbox()) }
    }

    // --- Autenticação & Modo Offline ---

    fun enterOfflineMode() {
        val snap = offlineCache.load()
        if (snap.profile != null && snap.courses.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    isLoggedIn = true,
                    isOfflineMode = true,
                    profile = snap.profile,
                    courses = snap.courses,
                    gradesReport = snap.gradesReport,
                    lastSyncedMillis = snap.lastSyncedMillis,
                    snackbarMessage = "Modo Offline ativo (exibindo últimos dados sincronizados).",
                )
            }
        }
    }

    fun reconnectOnline() {
        val u = prefs.savedUsername
        val p = prefs.savedPassword
        if (u.isNotBlank() && p.isNotBlank()) {
            _uiState.update { it.copy(snackbarMessage = "Reconectando ao SIGAA UNIR...") }
            login(u, p, true)
        } else {
            _uiState.update {
                it.copy(
                    isLoggedIn = false,
                    isOfflineMode = false,
                    activeCourseDetail = null,
                    snackbarMessage = "Informe suas credenciais para reconectar online.",
                )
            }
        }
    }

    private fun performAutoLogin(silentWithCache: Boolean) {
        val u = prefs.savedUsername
        val p = prefs.savedPassword
        if (u.isBlank() || p.isBlank()) {
            _uiState.update { it.copy(isAutoLoggingIn = false, isSyncingBackground = false) }
            return
        }
        viewModelScope.launch {
            if (silentWithCache) {
                _uiState.update { it.copy(isSyncingBackground = true, isOfflineMode = false) }
            } else {
                _uiState.update { it.copy(isAutoLoggingIn = true, loginError = null) }
            }
            try {
                val savedJsid = prefs.savedJSessionId
                val lastMs = prefs.lastSessionActivityMillis
                val canReuseSession = savedJsid.isNotBlank() &&
                    lastMs > 0L &&
                    (System.currentTimeMillis() - lastMs) < 25L * 60_000L

                val rawProfile = if (canReuseSession) {
                    sdk.tryRestoreSession(u, p, savedJsid) ?: sdk.login(u, p)
                } else {
                    sdk.login(u, p)
                }
                persistActiveSessionToken()
                val cachedPhoto = _uiState.value.profile
                    ?.takeIf { it.registration == rawProfile.registration || it.name.equals(rawProfile.name, ignoreCase = true) }
                    ?.photoUrl
                val profile = if (rawProfile.photoUrl.isNullOrBlank() && !cachedPhoto.isNullOrBlank()) {
                    rawProfile.copy(photoUrl = cachedPhoto)
                } else {
                    rawProfile
                }
                val siteThemeId = profile.sigaaThemeId
                if (siteThemeId != null) {
                    prefs.sigaaThemeId = siteThemeId
                    AppIconManager.applyForTheme(getApplication(), siteThemeId, prefs.useDynamicColor)
                }
                if (prefs.notificationsEnabled) {
                    SigaaSyncScheduler.schedulePeriodic(getApplication(), prefs.syncIntervalMinutes)
                }
                offlineCache.update { it.copy(profile = profile) }
                _uiState.update {
                    it.copy(
                        isLoggedIn = true,
                        isOfflineMode = false,
                        isAutoLoggingIn = false,
                        isSyncingBackground = false,
                        profile = profile,
                        sigaaThemeId = siteThemeId ?: it.sigaaThemeId,
                        photoReloadNonce = it.photoReloadNonce + 1,
                        lastSyncedMillis = System.currentTimeMillis(),
                    )
                }
                loadCourses()
                loadGradesReport()
                recordTelemetrySession()
            } catch (e: SigaaAuthException) {
                prefs.clearCredentials()
                _uiState.update {
                    it.copy(
                        isLoggedIn = false,
                        isAutoLoggingIn = false,
                        isSyncingBackground = false,
                        savedUsername = u,
                        savedPassword = "",
                        loginError = e.message ?: "Suas credenciais expiraram ou foram alteradas. Faça login novamente.",
                    )
                }
            } catch (e: Exception) {
                if (silentWithCache && _uiState.value.hasOfflineSnapshot) {
                    _uiState.update {
                        it.copy(
                            isLoggedIn = true,
                            isOfflineMode = true,
                            isAutoLoggingIn = false,
                            isSyncingBackground = false,
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isLoggedIn = false,
                            isAutoLoggingIn = false,
                            isSyncingBackground = false,
                            loginError = e.message ?: "Sem conexão com o SIGAA UNIR.",
                        )
                    }
                }
            }
        }
    }

    fun login(username: String, password: String, remember: Boolean) {
        if (username.isBlank() || password.isBlank()) {
            _uiState.update { it.copy(loginError = "Informe seu usuário (CPF) e senha do SIGAA.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoggingIn = true, loginError = null) }
            try {
                val rawProfile = sdk.login(username.trim(), password)
                persistActiveSessionToken()
                val cachedPhoto = _uiState.value.profile
                    ?.takeIf { it.registration == rawProfile.registration || it.name.equals(rawProfile.name, ignoreCase = true) }
                    ?.photoUrl
                val profile = if (rawProfile.photoUrl.isNullOrBlank() && !cachedPhoto.isNullOrBlank()) {
                    rawProfile.copy(photoUrl = cachedPhoto)
                } else {
                    rawProfile
                }
                if (remember) {
                    prefs.savedUsername = username.trim()
                    prefs.savedPassword = password
                    prefs.rememberCredentials = true
                    if (prefs.notificationsEnabled) {
                        SigaaSyncScheduler.schedulePeriodic(getApplication(), prefs.syncIntervalMinutes)
                    }
                } else {
                    prefs.clearCredentials()
                }
                val siteThemeId = profile.sigaaThemeId
                if (siteThemeId != null) {
                    prefs.sigaaThemeId = siteThemeId
                    AppIconManager.applyForTheme(getApplication(), siteThemeId, prefs.useDynamicColor)
                }
                offlineCache.update { it.copy(profile = profile) }
                _uiState.update {
                    it.copy(
                        isLoggedIn = true,
                        isOfflineMode = false,
                        isLoggingIn = false,
                        isAutoLoggingIn = false,
                        isSyncingBackground = false,
                        profile = profile,
                        sigaaThemeId = siteThemeId ?: it.sigaaThemeId,
                        photoReloadNonce = it.photoReloadNonce + 1,
                        lastSyncedMillis = System.currentTimeMillis(),
                        savedUsername = if (remember) username.trim() else "",
                        savedPassword = if (remember) password else "",
                        rememberCredentials = remember,
                    )
                }
                loadCourses()
                loadGradesReport()
                recordTelemetrySession()
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoggingIn = false,
                        isAutoLoggingIn = false,
                        loginError = e.message ?: "Não foi possível conectar ao SIGAA UNIR.",
                    )
                }
            }
        }
    }

    private fun recordTelemetrySession() {
        if (!prefs.telemetryEnabled) return
        viewModelScope.launch {
            runCatching {
                br.unir.sigaa.app.data.AppTelemetryClient.recordAnonymousSession(
                    context = getApplication(),
                    prefs = prefs,
                    appVersion = BuildConfig.VERSION_NAME,
                    versionCode = BuildConfig.VERSION_CODE,
                )
            }
        }
    }

    fun setTelemetryEnabled(enabled: Boolean) {
        prefs.telemetryEnabled = enabled
        _uiState.update { it.copy(telemetryEnabled = enabled) }
    }

    fun disableAndDeleteTelemetryData() {
        if (_uiState.value.isDeletingTelemetry) return
        viewModelScope.launch {
            _uiState.update { it.copy(isDeletingTelemetry = true, telemetryEnabled = false) }
            val deleted = runCatching {
                br.unir.sigaa.app.data.AppTelemetryClient.disableAndDeleteMyData(prefs)
            }.getOrDefault(false)
            _uiState.update {
                it.copy(
                    isDeletingTelemetry = false,
                    telemetryEnabled = false,
                    snackbarMessage = if (deleted) {
                        "Estatísticas desativadas e dados desta instalação apagados."
                    } else {
                        "Estatísticas desativadas neste aparelho (sem conexão para confirmar remoção remota agora)."
                    },
                )
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            sdk.logout()
            prefs.clearCredentials()
            imageCache.clear()
            _uiState.update {
                it.copy(
                    isLoggedIn = false,
                    isOfflineMode = false,
                    isAutoLoggingIn = false,
                    isSyncingBackground = false,
                    sessionExpiringMinutes = null,
                    isRenewingSession = false,
                    savedPassword = "",
                    rememberCredentials = true,
                    activeCourseDetail = null,
                    openedPdf = null,
                    openedImage = null,
                    openedWebView = null,
                )
            }
        }
    }

    fun loadCourses() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingCourses = true, coursesError = null) }
            try {
                val courses = withUserPriority { sdk.getAllCourses() }
                persistActiveSessionToken()
                offlineCache.update { it.copy(courses = courses) }
                SigaaTodayWidgetProvider.refreshAll(getApplication())
                _uiState.update {
                    it.copy(
                        courses = courses,
                        isLoadingCourses = false,
                        isSyncingBackground = false,
                        isOfflineMode = false,
                        lastSyncedMillis = System.currentTimeMillis(),
                    )
                }
                if (_uiState.value.profile?.photoUrl.isNullOrBlank() && courses.isNotEmpty()) {
                    resolveUserPhotoFromAnyCourse(courses)
                }
                syncCurrentCoursesFeed(courses, force = false)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingCourses = false,
                        isSyncingBackground = false,
                        coursesError = e.message ?: "Erro ao carregar turmas.",
                    )
                }
            }
        }
    }

    /**
     * Sincroniza silenciosamente tarefas, provas, questionários e notícias mais recentes
     * das disciplinas atuais (`isCurrent`) para alimentar a aba Atividades e a Tela Inicial.
     *
     * Otimização de velocidade:
     * - Cede prioridade imediatamente sempre que o usuário abre uma turma/módulo (`activeUserLoads > 0`);
     * - Grava tarefas, provas e notícias no `offlineCache` da turma para abertura instantânea (0ms);
     * - Aplica cooldown de 10 minutos quando chamado automaticamente (`force = false`).
     */
    fun syncCurrentCoursesFeed(coursesOverride: List<CourseSummary>? = null, force: Boolean = true) {
        val currentCourses = (coursesOverride ?: _uiState.value.courses)
            .filter { br.unir.sigaa.sdk.SigaaScheduleDecoder.isCourseOngoingNow(it) }
            .take(6)
        if (currentCourses.isEmpty() || _uiState.value.isOfflineMode) return
        val now = System.currentTimeMillis()
        if (!force && lastFeedSyncMillis > 0L && (now - lastFeedSyncMillis) < 10L * 60_000L && _uiState.value.sigaaActivitiesFeed.isNotEmpty()) {
            return
        }
        viewModelScope.launch {
            if (!force) {
                // Dá prioridade para o boletim e para a navegação imediata do usuário após o login
                kotlinx.coroutines.delay(900L)
            }
            _uiState.update { it.copy(isSyncingActivitiesFeed = true) }
            val feedItems = mutableListOf<SigaaActivityFeedItem>()
            val recentNews = mutableListOf<RecentCourseNewsItem>()
            val dateRegex = Regex("""(\d{2}/\d{2}/\d{4})""")
            val sdf = java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.forLanguageTag("pt-BR"))
            val todayMs = System.currentTimeMillis()

            suspend fun yieldIfUserIsLoading() {
                var waited = 0
                while (activeUserLoads.get() > 0 && waited < 40) {
                    kotlinx.coroutines.delay(250L)
                    waited++
                }
            }

            fun countdownFor(rawDate: String): Pair<String, Boolean> {
                val matches = dateRegex.findAll(rawDate).map { it.value }.toList()
                val targetStr = matches.lastOrNull() ?: return "" to false
                val targetMs = runCatching { sdf.parse(targetStr)?.time }.getOrNull() ?: return "" to false
                val diffDays = ((targetMs - todayMs) / (24L * 60L * 60L * 1000L)).toInt()
                return when {
                    diffDays < 0 -> "Encerrada" to false
                    diffDays == 0 -> "Hoje!" to true
                    diffDays == 1 -> "Amanhã!" to true
                    diffDays <= 5 -> "Faltam $diffDays dias" to true
                    else -> "Em $diffDays dias" to false
                }
            }

            currentCourses.forEach { course ->
                yieldIfUserIsLoading()
                var fetchedTasks: List<CourseTask>? = null
                var fetchedExams: List<CourseExam>? = null
                var fetchedNews: List<CourseNewsItem>? = null

                runCatching {
                    val tasks = sdk.getCourseTasks(course.frontEndIdTurma)
                    fetchedTasks = tasks
                    tasks.forEach { t ->
                        val (cd, urgent) = countdownFor(t.deliveryPeriod)
                        val submitted = t.isGraded || t.canViewSubmission || t.submissionsCount > 0
                        feedItems.add(
                            SigaaActivityFeedItem(
                                id = "task_${course.frontEndIdTurma}_${t.id}",
                                course = course,
                                title = t.title,
                                kind = "Tarefa",
                                dateLabel = t.deliveryPeriod,
                                countdownLabel = cd,
                                isUrgent = urgent && !submitted,
                                isCompleted = submitted,
                                canSubmitDirectly = t.canSubmit,
                            )
                        )
                    }
                }
                yieldIfUserIsLoading()
                runCatching {
                    val exams = sdk.getCourseExams(course.frontEndIdTurma)
                    fetchedExams = exams
                    exams.forEachIndexed { idx, ex ->
                        val (cd, urgent) = countdownFor(ex.date)
                        feedItems.add(
                            SigaaActivityFeedItem(
                                id = "exam_${course.frontEndIdTurma}_$idx",
                                course = course,
                                title = ex.description,
                                kind = "Prova",
                                dateLabel = listOf(ex.date, ex.time).filter { it.isNotBlank() }.joinToString(" às "),
                                countdownLabel = cd,
                                isUrgent = urgent,
                                isCompleted = cd == "Encerrada",
                            )
                        )
                    }
                }
                yieldIfUserIsLoading()
                runCatching {
                    val news = sdk.getCourseNews(course.frontEndIdTurma)
                    fetchedNews = news
                    news.firstOrNull()?.let { latest ->
                        recentNews.add(RecentCourseNewsItem(course = course, news = latest))
                    }
                }
                if (fetchedTasks != null || fetchedExams != null || fetchedNews != null) {
                    offlineCache.updateCourse(course.frontEndIdTurma) { prev ->
                        prev.copy(
                            tasks = fetchedTasks?.takeIf { it.isNotEmpty() } ?: prev.tasks ?: fetchedTasks,
                            exams = fetchedExams?.takeIf { it.isNotEmpty() } ?: prev.exams ?: fetchedExams,
                            news = fetchedNews?.takeIf { it.isNotEmpty() } ?: prev.news ?: fetchedNews,
                        )
                    }
                }
            }

            val sortedFeed = feedItems.sortedWith(
                compareBy<SigaaActivityFeedItem> { it.isCompleted }
                    .thenByDescending { it.isUrgent }
                    .thenByDescending { it.canSubmitDirectly }
            )
            lastFeedSyncMillis = System.currentTimeMillis()
            _uiState.update {
                it.copy(
                    sigaaActivitiesFeed = sortedFeed,
                    recentCourseNews = recentNews.take(4),
                    isSyncingActivitiesFeed = false,
                )
            }
        }
    }

    /**
     * Fallback definitivo para a foto do discente: no Portal Beta da UNIR a imagem do topo
     * frequentemente vem como avatar padrão mesmo quando o discente possui foto cadastrada
     * e exibida normalmente na aba Participantes das turmas. Aqui extraímos exatamente essa URL.
     */
    private fun resolveUserPhotoFromAnyCourse(courses: List<CourseSummary>) {
        val candidateCourse = courses.firstOrNull { it.isCurrent } ?: courses.firstOrNull() ?: return
        viewModelScope.launch {
            runCatching {
                val participants = sdk.getCourseParticipants(candidateCourse.frontEndIdTurma)
                syncUserPhotoFromParticipants(participants)
            }
        }
    }

    private fun syncUserPhotoFromParticipants(participants: CourseParticipants) {
        val currentProfile = _uiState.value.profile ?: return
        val regDigits = currentProfile.registration.filter { it.isDigit() }
        val normName = currentProfile.name.trim().lowercase()
        val me = participants.students.firstOrNull { st ->
            val stReg = st.registration.filter { it.isDigit() }
            (regDigits.isNotBlank() && stReg == regDigits) ||
                (normName.isNotBlank() && st.name.trim().lowercase() == normName)
        }
        val resolvedUrl = me?.photoUrl?.takeIf { it.isNotBlank() } ?: return
        if (resolvedUrl != currentProfile.photoUrl) {
            val updated = currentProfile.copy(photoUrl = resolvedUrl)
            offlineCache.update { it.copy(profile = updated) }
            _uiState.update {
                it.copy(
                    profile = updated,
                    photoReloadNonce = it.photoReloadNonce + 1,
                )
            }
        }
    }

    fun loadGradesReport() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingGrades = true, gradesError = null) }
            try {
                val report = withUserPriority { sdk.getGradesReport() }
                offlineCache.update { it.copy(gradesReport = report) }
                _uiState.update {
                    it.copy(
                        gradesReport = report,
                        isLoadingGrades = false,
                        lastSyncedMillis = System.currentTimeMillis(),
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingGrades = false,
                        gradesError = e.message ?: "Erro ao consultar boletim de notas.",
                    )
                }
            }
        }
    }

    // --- Foto de Perfil ---

    private suspend fun ensureAndResolveChallengeHint(challengeType: String, preloadFromServer: Boolean = false): String {
        val normType = challengeType.lowercase().trim()
        if (normType.isBlank()) return ""
        val cached = prefs.getCachedChallengeHint(normType)
        if (cached.isNotBlank()) return cached
        if (normType == "login") {
            val u = prefs.savedUsername.trim()
            if (u.isNotBlank()) return u
        }
        if (normType == "cpf") {
            val digits = prefs.savedUsername.filter { it.isDigit() }
            if (digits.length == 11) {
                return "${digits.substring(0, 3)}.${digits.substring(3, 6)}.${digits.substring(6, 9)}-${digits.substring(9, 11)}"
            }
        }
        if (preloadFromServer) {
            val hints = runCatching { sdk.getStudentSecurityHints() }.getOrDefault(emptyMap())
            hints.forEach { (k, v) -> prefs.saveCachedChallengeHint(k, v) }
            hints[normType]?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return prefs.getCachedChallengeHint(normType)
    }

    private suspend fun preloadSecurityHintsIfNeeded() {
        val missingAny = listOf("cpf", "data", "rg", "email", "login").any { prefs.getCachedChallengeHint(it).isBlank() }
        if (missingAny) {
            val hints = runCatching { sdk.getStudentSecurityHints() }.getOrDefault(emptyMap())
            hints.forEach { (k, v) -> prefs.saveCachedChallengeHint(k, v) }
        }
    }

    fun openEditProfile(preselectedPhotoUri: Uri? = null) {
        if (_uiState.value.isOfflineMode) {
            _uiState.update { it.copy(snackbarMessage = "Reconecte-se online para editar o perfil no SIGAA.") }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingProfileForm = true,
                    pendingProfilePhotoUri = preselectedPhotoUri?.toString(),
                )
            }
            try {
                // Carrega dicas de segurança ANTES de abrir perfil.jsf para manter o ViewState de perfil.jsf ativo!
                preloadSecurityHintsIfNeeded()
                val form = sdk.getStudentProfileForm()
                val suggestion = ensureAndResolveChallengeHint(form.challengeType)
                _uiState.update {
                    it.copy(
                        isLoadingProfileForm = false,
                        editProfileForm = form,
                        suggestedChallengeValue = suggestion,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingProfileForm = false,
                        pendingProfilePhotoUri = null,
                        snackbarMessage = "Erro ao abrir edição de perfil: ${e.message}",
                    )
                }
            }
        }
    }

    fun dismissEditProfile() {
        _uiState.update { it.copy(editProfileForm = null, pendingProfilePhotoUri = null, suggestedChallengeValue = "") }
    }

    private suspend fun prepareProfilePhotoUpload(uri: Uri): Triple<String, ByteArray?, String> = withContext(Dispatchers.IO) {
        val (origName, rawBytes, origMime) = readUriFile(uri)
        if (rawBytes == null || rawBytes.isEmpty()) return@withContext Triple("foto_perfil.jpg", null, "image/jpeg")
        val compressed = runCatching {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 1200 || bounds.outHeight / sample > 1200) {
                sample *= 2
            }
            val decodeOpts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = android.graphics.BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
                ?: return@runCatching null
            val maxDim = 900f
            val scale = minOf(1f, maxDim / maxOf(bmp.width, bmp.height).toFloat())
            val finalBmp = if (scale < 1f) {
                android.graphics.Bitmap.createScaledBitmap(
                    bmp,
                    (bmp.width * scale).toInt().coerceAtLeast(1),
                    (bmp.height * scale).toInt().coerceAtLeast(1),
                    true,
                ).also { if (it !== bmp) bmp.recycle() }
            } else {
                bmp
            }
            val baos = java.io.ByteArrayOutputStream()
            finalBmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, baos)
            finalBmp.recycle()
            baos.toByteArray()
        }.getOrNull()

        if (compressed != null && compressed.isNotEmpty()) {
            val baseName = (origName ?: "foto_perfil").substringBeforeLast('.').ifBlank { "foto_perfil" }
            Triple("$baseName.jpg", compressed, "image/jpeg")
        } else {
            Triple(origName ?: "foto_perfil.jpg", rawBytes, origMime)
        }
    }

    fun saveStudentProfile(
        personalDescription: String,
        areasOfInterest: String,
        lattesUrl: String,
        signature: String,
        challengeValue: String,
        confirmPassword: String,
        photoUri: Uri?,
        croppedPhotoBytes: ByteArray? = null,
    ) {
        val activeChallengeType = _uiState.value.editProfileForm?.challengeType.orEmpty()
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingProfile = true, snackbarMessage = "Salvando perfil no SIGAA...") }
            try {
                val (fileName, bytes, mime) = when {
                    croppedPhotoBytes != null && croppedPhotoBytes.isNotEmpty() ->
                        Triple("foto_perfil.jpg", croppedPhotoBytes, "image/jpeg")
                    photoUri != null -> prepareProfilePhotoUpload(photoUri)
                    else -> Triple(null, null, "image/jpeg")
                }
                val res = sdk.updateStudentProfile(
                    personalDescription = personalDescription,
                    areasOfInterest = areasOfInterest,
                    lattesUrl = lattesUrl,
                    signature = signature,
                    challengeValue = challengeValue,
                    confirmPassword = confirmPassword.ifBlank { null },
                    photoFileName = fileName,
                    photoBytes = bytes,
                    photoMimeType = mime,
                )
                val refreshed = if (res.success) runCatching { sdk.refreshStudentProfile() }.getOrNull() else null
                if (res.success) {
                    if (activeChallengeType.isNotBlank() && challengeValue.isNotBlank()) {
                        prefs.saveCachedChallengeHint(activeChallengeType, challengeValue)
                    }
                    imageCache.clear()
                    diskAvatarCache.clear()
                    if (refreshed != null) {
                        offlineCache.update { it.copy(profile = refreshed) }
                    }
                }
                val refreshedFormOnError = if (!res.success) {
                    runCatching { sdk.getStudentProfileForm() }.getOrNull()
                } else null
                val nextSuggestion = refreshedFormOnError?.let { ensureAndResolveChallengeHint(it.challengeType) }.orEmpty()
                _uiState.update {
                    it.copy(
                        isSavingProfile = false,
                        editProfileForm = if (res.success) null else (refreshedFormOnError ?: it.editProfileForm),
                        pendingProfilePhotoUri = if (res.success) null else it.pendingProfilePhotoUri,
                        suggestedChallengeValue = if (res.success) "" else nextSuggestion,
                        profile = refreshed ?: it.profile,
                        photoReloadNonce = if (res.success) it.photoReloadNonce + 1 else it.photoReloadNonce,
                        snackbarMessage = res.message,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSavingProfile = false,
                        snackbarMessage = "Erro ao salvar perfil: ${e.message}",
                    )
                }
            }
        }
    }

    /**
     * Fluxo dedicado pós-recorte de foto: pré-carrega os dados de verificação do usuário,
     * obtém o desafio aleatório do SIGAA e abre o Bottom Sheet M3 já pré-preenchido!
     */
    fun startQuickPhotoUpdate(croppedJpegBytes: ByteArray) {
        if (_uiState.value.isOfflineMode) {
            _uiState.update { it.copy(snackbarMessage = "Reconecte-se online para alterar sua foto no SIGAA.") }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    quickPhotoBytes = croppedJpegBytes,
                    quickPhotoForm = null,
                    suggestedChallengeValue = "",
                    isLoadingQuickPhotoForm = true,
                )
            }
            try {
                // Carrega dicas de segurança ANTES de abrir perfil.jsf para não invalidar o ViewState
                preloadSecurityHintsIfNeeded()
                val form = sdk.getStudentProfileForm()
                val suggestion = ensureAndResolveChallengeHint(form.challengeType)
                _uiState.update {
                    it.copy(
                        quickPhotoForm = form,
                        suggestedChallengeValue = suggestion,
                        isLoadingQuickPhotoForm = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        quickPhotoBytes = null,
                        quickPhotoForm = null,
                        suggestedChallengeValue = "",
                        isLoadingQuickPhotoForm = false,
                        snackbarMessage = "Erro ao preparar envio da foto: ${e.message}",
                    )
                }
            }
        }
    }

    fun dismissQuickPhotoUpdate() {
        _uiState.update {
            it.copy(
                quickPhotoBytes = null,
                quickPhotoForm = null,
                suggestedChallengeValue = "",
                isLoadingQuickPhotoForm = false,
                isSavingQuickPhoto = false,
            )
        }
    }

    fun confirmQuickPhotoUpload(challengeValue: String, confirmPassword: String) {
        val bytes = _uiState.value.quickPhotoBytes ?: return
        val form = _uiState.value.quickPhotoForm ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingQuickPhoto = true, snackbarMessage = "Enviando nova foto ao SIGAA...") }
            try {
                val res = sdk.updateStudentProfile(
                    personalDescription = form.personalDescription,
                    areasOfInterest = form.areasOfInterest,
                    lattesUrl = form.lattesUrl,
                    signature = form.signature,
                    challengeValue = challengeValue,
                    confirmPassword = confirmPassword.ifBlank { null },
                    photoFileName = "foto_perfil.jpg",
                    photoBytes = bytes,
                    photoMimeType = "image/jpeg",
                )
                val refreshed = if (res.success) runCatching { sdk.refreshStudentProfile() }.getOrNull() else null
                if (res.success) {
                    if (form.challengeType.isNotBlank() && challengeValue.isNotBlank()) {
                        prefs.saveCachedChallengeHint(form.challengeType, challengeValue)
                    }
                    imageCache.clear()
                    diskAvatarCache.clear()
                    if (refreshed != null) {
                        offlineCache.update { it.copy(profile = refreshed) }
                    }
                }
                val refreshedFormOnError = if (!res.success) {
                    runCatching { sdk.getStudentProfileForm() }.getOrNull()
                } else null
                val nextSuggestion = refreshedFormOnError?.let { ensureAndResolveChallengeHint(it.challengeType) }.orEmpty()
                _uiState.update {
                    it.copy(
                        isSavingQuickPhoto = false,
                        quickPhotoBytes = if (res.success) null else it.quickPhotoBytes,
                        quickPhotoForm = if (res.success) null else (refreshedFormOnError ?: it.quickPhotoForm),
                        suggestedChallengeValue = if (res.success) "" else nextSuggestion,
                        profile = refreshed ?: it.profile,
                        photoReloadNonce = if (res.success) it.photoReloadNonce + 1 else it.photoReloadNonce,
                        snackbarMessage = if (res.success) "Foto de perfil atualizada no SIGAA!" else res.message,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSavingQuickPhoto = false,
                        snackbarMessage = "Erro ao atualizar foto: ${e.message}",
                    )
                }
            }
        }
    }

    // --- Índices Detalhados & Documentos Oficiais PDF ---

    fun loadDetailedIndices(forceRefresh: Boolean = false) {
        if (_uiState.value.detailedIndices != null && !forceRefresh) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingIndices = true) }
            try {
                val report = sdk.getDetailedIndices()
                _uiState.update { it.copy(detailedIndices = report, isLoadingIndices = false) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoadingIndices = false, snackbarMessage = "Erro ao carregar índices: ${e.message}")
                }
            }
        }
    }

    fun downloadEnrollmentCertificatePdf() =
        downloadOfficialDocument(OfficialDocumentKey.ENROLLMENT_CERT, "Declaração de Vínculo") { sdk.downloadEnrollmentCertificatePdf() }

    fun downloadAcademicTranscriptPdf() =
        downloadOfficialDocument(OfficialDocumentKey.TRANSCRIPT, "Histórico Acadêmico") { sdk.downloadAcademicTranscriptPdf() }

    fun downloadEnrollmentProof() =
        downloadOfficialDocument(OfficialDocumentKey.ENROLLMENT_PROOF, "Atestado de Matrícula") { sdk.downloadEnrollmentProof() }

    fun openCachedOfficialDocument(info: CachedOfficialDocumentInfo) {
        val file = info.file()
        if (!file.exists() || file.length() <= 0L) {
            _uiState.update {
                it.copy(
                    cachedOfficialDocs = officialDocsCache.loadAll(),
                    snackbarMessage = "Cópia offline não encontrada. Toque em atualizar para emitir novamente.",
                )
            }
            return
        }
        val lower = info.fileName.lowercase()
        val isPdf = lower.endsWith(".pdf") || info.mimeType.contains("pdf", ignoreCase = true)
        if (isPdf) {
            _uiState.update {
                it.copy(
                    openedPdf = OpenedPdfState(
                        file = file,
                        title = info.title.ifBlank { info.fileName },
                        mimeType = "application/pdf",
                    ),
                )
            }
        } else {
            if (!openFileExternally(file, info.mimeType)) {
                _uiState.update { it.copy(snackbarMessage = "Nenhum aplicativo encontrado para abrir ${info.fileName}.") }
            }
        }
    }

    private fun downloadOfficialDocument(
        docKey: OfficialDocumentKey,
        label: String,
        fetcher: suspend () -> DownloadedFile,
    ) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(isDownloadingDocument = true, snackbarMessage = "Emitindo $label no SIGAA...")
            }
            try {
                val file = withUserPriority { fetcher() }
                val safeName = file.fileName.ifBlank { docKey.defaultFileName }
                val safeMime = file.mimeType.ifBlank { "application/pdf" }
                withContext(Dispatchers.IO) {
                    officialDocsCache.save(
                        docKey = docKey,
                        fileName = safeName,
                        mimeType = safeMime,
                        bytes = file.bytes,
                    )
                    offlineDownloadsRepo.registerFile(
                        courseCode = "DOCUMENTOS",
                        courseName = "Documentos Oficiais UNIR",
                        fileName = safeName,
                        mimeType = safeMime,
                        bytes = file.bytes,
                    )
                }
                _uiState.update {
                    it.copy(
                        isDownloadingDocument = false,
                        offlineDownloads = offlineDownloadsRepo.loadAll(),
                        cachedOfficialDocs = officialDocsCache.loadAll(),
                    )
                }
                saveAndPresentFile(file, displayTitle = label, downloadOnly = false)
            } catch (e: Exception) {
                val errMsg = e.message ?: "Erro ao emitir $label."
                _uiState.update {
                    it.copy(isDownloadingDocument = false, snackbarMessage = errMsg)
                }
            }
        }
    }

    // --- Portal UNIR (Caixa Postal, Calendário, Biblioteca, Matrícula, Fórum Curso, Oportunidades, Consultas, Vínculos) ---

    fun loadMailbox() {
        loadMailboxPage(_uiState.value.portalServices.mailboxFolder, _uiState.value.portalServices.mailboxPage)
    }

    fun openMailboxMessage(summary: MailboxMessageSummary) {
        val currentFolder = _uiState.value.portalServices.mailboxFolder
        val currentPage = _uiState.value.portalServices.mailboxPage
        viewModelScope.launch {
            updatePortal {
                it.copy(
                    isLoading = true,
                    openedMail = null,
                    openedMailSummary = summary,
                )
            }
            try {
                val detail = withUserPriority {
                    sdk.readMailboxMessageFromFolder(summary, currentFolder, currentPage)
                }
                val resolvedSender = detail.sender.takeIf { it.isNotBlank() && it != summary.sender }
                if (resolvedSender != null && summary.senderLogin.isNotBlank()) {
                    knownUserNames[summary.senderLogin] = resolvedSender
                }
                updatePortal { p ->
                    val updatedList = p.mailbox.map { msg ->
                        if (msg.id == summary.id) {
                            msg.copy(
                                isUnread = false,
                                senderDisplayName = resolvedSender ?: msg.senderDisplayName,
                            )
                        } else {
                            msg
                        }
                    }
                    p.copy(
                        isLoading = false,
                        mailbox = updatedList,
                        openedMail = detail,
                        openedMailSummary = summary.copy(
                            isUnread = false,
                            senderDisplayName = resolvedSender ?: summary.senderDisplayName,
                        ),
                    )
                }
            } catch (e: Exception) {
                updatePortal {
                    it.copy(
                        isLoading = false,
                        openedMailSummary = null,
                        error = e.message ?: "Erro ao abrir mensagem.",
                    )
                }
                _uiState.update { it.copy(snackbarMessage = "Erro ao abrir mensagem: ${e.message}") }
            }
        }
    }

    fun dismissMailboxMessage() {
        updatePortal { it.copy(openedMail = null, openedMailSummary = null) }
    }

    fun sendMailboxMessage(
        recipient: String,
        subject: String,
        body: String,
        attachmentUri: Uri? = null,
    ) {
        viewModelScope.launch {
            updatePortal { it.copy(isActionBusy = true) }
            try {
                val (fileName, bytes, mime) = if (attachmentUri != null) {
                    readUriFile(attachmentUri)
                } else {
                    Triple(null, null, "application/octet-stream")
                }
                val res = withUserPriority {
                    sdk.sendMailboxMessage(
                        recipientLogin = recipient,
                        subject = subject,
                        body = body,
                        attachmentFileName = fileName,
                        attachmentBytes = bytes,
                        attachmentMimeType = mime,
                    )
                }
                updatePortal { it.copy(isActionBusy = false) }
                _uiState.update { it.copy(snackbarMessage = res.message) }
                if (res.success && _uiState.value.portalServices.mailboxFolder == MailboxFolder.SENT) {
                    loadMailboxPage(MailboxFolder.SENT, 0)
                }
            } catch (e: Exception) {
                updatePortal { it.copy(isActionBusy = false) }
                _uiState.update { it.copy(snackbarMessage = "Erro ao enviar mensagem: ${e.message}") }
            }
        }
    }

    fun loadAcademicCalendars() {
        viewModelScope.launch {
            updatePortal { it.copy(isLoading = true, error = null) }
            try {
                val (cals, detail) = sdk.getAcademicCalendars()
                if (detail != null) offlineCache.update { it.copy(calendarDetail = detail) }
                updatePortal { it.copy(isLoading = false, calendars = cals, activeCalendar = detail) }
            } catch (e: Exception) {
                updatePortal { it.copy(isLoading = false, error = e.message ?: "Erro ao carregar calendário.") }
            }
        }
    }

    fun selectAcademicCalendar(calendar: CalendarSummary) {
        viewModelScope.launch {
            updatePortal { it.copy(isLoading = true, error = null) }
            try {
                val detail = sdk.getAcademicCalendarDetail(calendar)
                offlineCache.update { it.copy(calendarDetail = detail) }
                updatePortal { it.copy(isLoading = false, activeCalendar = detail) }
            } catch (e: Exception) {
                updatePortal { it.copy(isLoading = false, error = e.message) }
            }
        }
    }

    fun loadLibraryLoans() {
        viewModelScope.launch {
            updatePortal { it.copy(isLoading = true, error = null) }
            try {
                val loans = withUserPriority { sdk.getLibraryLoans() }
                val branches = runCatching { withUserPriority { sdk.getLibraryBranches() } }.getOrDefault(emptyList())
                updatePortal {
                    it.copy(
                        isLoading = false,
                        libraryLoans = loans,
                        libraryBranches = branches.ifEmpty { it.libraryBranches },
                    )
                }
            } catch (e: Exception) {
                updatePortal { it.copy(isLoading = false, error = e.message ?: "Erro ao consultar empréstimos.") }
            }
        }
    }

    fun renewLibraryLoans() {
        viewModelScope.launch {
            updatePortal { it.copy(isActionBusy = true) }
            _uiState.update { it.copy(snackbarMessage = "Renovando empréstimos na Biblioteca...") }
            try {
                val res = withUserPriority { sdk.renewLibraryLoans() }
                updatePortal { it.copy(isActionBusy = false) }
                _uiState.update { it.copy(snackbarMessage = res.message) }
                loadLibraryLoans()
            } catch (e: Exception) {
                updatePortal { it.copy(isActionBusy = false) }
                _uiState.update { it.copy(snackbarMessage = "Erro ao renovar: ${e.message}") }
            }
        }
    }

    fun searchLibraryCatalog(query: String, libraryId: String = "") {
        val clean = query.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            updatePortal { it.copy(isSearchingLibrary = true, hasSearchedLibrary = true, error = null) }
            try {
                val results = withUserPriority { sdk.searchLibraryCatalog(clean, libraryId) }
                val branches = runCatching { sdk.getLibraryBranches() }.getOrDefault(emptyList())
                updatePortal {
                    it.copy(
                        isSearchingLibrary = false,
                        librarySearchResults = results,
                        libraryBranches = branches.ifEmpty { it.libraryBranches },
                    )
                }
            } catch (e: Exception) {
                updatePortal { it.copy(isSearchingLibrary = false) }
                _uiState.update { it.copy(snackbarMessage = "Erro na pesquisa do acervo: ${e.message}") }
            }
        }
    }

    fun openLibraryBookCopies(book: LibrarySearchResult) {
        viewModelScope.launch {
            updatePortal {
                it.copy(
                    openedLibraryBook = book,
                    openedLibraryBookCopies = emptyList(),
                    isLoadingLibraryBookCopies = true,
                )
            }
            try {
                val copies = withUserPriority {
                    sdk.getLibraryBookCopies(idTitulo = book.idTitulo, fallbackQuery = book.title)
                }
                updatePortal {
                    it.copy(
                        openedLibraryBookCopies = copies,
                        isLoadingLibraryBookCopies = false,
                    )
                }
            } catch (e: Exception) {
                updatePortal { it.copy(isLoadingLibraryBookCopies = false) }
                _uiState.update { it.copy(snackbarMessage = "Erro ao consultar exemplares: ${e.message}") }
            }
        }
    }

    fun dismissLibraryBookCopies() {
        updatePortal {
            it.copy(
                openedLibraryBook = null,
                openedLibraryBookCopies = emptyList(),
                isLoadingLibraryBookCopies = false,
            )
        }
    }

    fun loadEnrollmentAndSearch() {
        viewModelScope.launch {
            updatePortal { it.copy(isLoading = true, error = null) }
            try {
                val receipt = sdk.getEnrollmentReceipt()
                updatePortal { it.copy(isLoading = false, enrollmentReceipt = receipt) }
            } catch (e: Exception) {
                updatePortal { it.copy(isLoading = false, error = e.message ?: "Comprovante indisponível.") }
            }
        }
    }

    fun searchCurricularComponents(query: String) {
        if (query.isBlank()) return
        viewModelScope.launch {
            updatePortal { it.copy(isLoading = true, error = null) }
            try {
                val results = sdk.searchCurricularComponents(query)
                updatePortal { it.copy(isLoading = false, componentResults = results) }
            } catch (e: Exception) {
                updatePortal { it.copy(isLoading = false, error = e.message ?: "Erro na busca de componentes.") }
            }
        }
    }

    fun loadPortalForum() {
        viewModelScope.launch {
            updatePortal { it.copy(isLoading = true, error = null) }
            try {
                val topics = sdk.getCoursePortalForumTopics()
                updatePortal { it.copy(isLoading = false, portalForumTopics = topics) }
            } catch (e: Exception) {
                updatePortal { it.copy(isLoading = false, error = e.message ?: "Erro ao carregar Fórum do Curso.") }
            }
        }
    }

    fun postPortalForumTopic(title: String, body: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(snackbarMessage = "Publicando tópico no Fórum do Curso...") }
            try {
                val res = sdk.postCoursePortalForumTopic(title, body)
                _uiState.update { it.copy(snackbarMessage = res.message) }
                if (res.success) loadPortalForum()
            } catch (e: Exception) {
                _uiState.update { it.copy(snackbarMessage = "Erro ao publicar tópico: ${e.message}") }
            }
        }
    }

    fun loadOpportunitiesAndExtras() {
        viewModelScope.launch {
            updatePortal { it.copy(isLoading = true, error = null) }
            try {
                val opps = sdk.getPortalOpportunities()
                val evalStatus = runCatching { sdk.getInstitutionalEvaluationStatus() }.getOrDefault("")
                val ruStatus = runCatching { sdk.getRuSipacStatus() }.getOrDefault("")
                updatePortal {
                    it.copy(
                        isLoading = false,
                        opportunities = opps,
                        institutionalEvalStatus = evalStatus,
                        ruSipacStatus = ruStatus,
                    )
                }
            } catch (e: Exception) {
                updatePortal { it.copy(isLoading = false, error = e.message) }
            }
        }
    }

    fun loadAvailableBonds() {
        viewModelScope.launch {
            updatePortal { it.copy(isLoading = true, error = null) }
            try {
                val bonds = sdk.getAvailableBonds()
                updatePortal { it.copy(isLoading = false, bonds = bonds) }
            } catch (e: Exception) {
                updatePortal { it.copy(isLoading = false, error = e.message) }
            }
        }
    }

    fun switchBond(bond: StudentBond) {
        viewModelScope.launch {
            _uiState.update { it.copy(snackbarMessage = "Alternando para ${bond.type} (${bond.identifier})...") }
            try {
                val newProfile = sdk.switchBond(bond)
                offlineCache.update { it.copy(profile = newProfile) }
                _uiState.update {
                    it.copy(
                        profile = newProfile,
                        activeCourseDetail = null,
                        snackbarMessage = "Vínculo alterado para ${newProfile.course}!",
                    )
                }
                loadCourses()
                loadGradesReport()
            } catch (e: Exception) {
                _uiState.update { it.copy(snackbarMessage = "Erro ao trocar vínculo: ${e.message}") }
            }
        }
    }

    // --- Turma Virtual ---

    private var courseEntryJob: kotlinx.coroutines.Job? = null
    private var courseSectionJob: kotlinx.coroutines.Job? = null

    private fun updateDetailForCourse(courseId: String, transform: (CourseDetailUiState) -> CourseDetailUiState) {
        _uiState.update { state ->
            val current = state.activeCourseDetail
            if (current != null && current.course.frontEndIdTurma == courseId) {
                state.copy(activeCourseDetail = transform(current))
            } else {
                state
            }
        }
    }

    fun openCourse(course: CourseSummary, initialSection: CourseSection = CourseSection.PRINCIPAL) {
        courseEntryJob?.cancel()
        courseSectionJob?.cancel()
        val rawCached = offlineCache.load().courseDetails[course.frontEndIdTurma]
        val cachedTitle = rawCached?.home?.courseTitle.orEmpty()
        val isCachePolluted = rawCached != null &&
            course.code.isNotBlank() &&
            cachedTitle.isNotBlank() &&
            !cachedTitle.contains(course.code, ignoreCase = true)
        val cached = if (isCachePolluted) {
            offlineCache.updateCourse(course.frontEndIdTurma) {
                br.unir.sigaa.app.data.OfflineCourseSnapshot()
            }
            null
        } else {
            rawCached
        }
        val courseId = course.frontEndIdTurma
        _uiState.update {
            it.copy(
                activeCourseDetail = CourseDetailUiState(
                    course = course,
                    selectedSection = initialSection,
                    isLoading = cached?.home == null,
                    home = cached?.home,
                    grades = cached?.grades,
                    attendance = cached?.attendance,
                    news = cached?.news,
                    files = cached?.files,
                    references = cached?.references,
                    tasks = cached?.tasks,
                    exams = cached?.exams,
                    syllabus = cached?.syllabus,
                    participants = cached?.participants,
                )
            )
        }
        if (_uiState.value.isOfflineMode) return

        courseEntryJob = viewModelScope.launch {
            try {
                val home = withUserPriority { sdk.enterCourse(courseId) }
                offlineCache.updateCourse(courseId) { it.copy(home = home) }
                updateDetailForCourse(courseId) {
                    it.copy(
                        isLoading = false,
                        home = home,
                        error = null,
                        liveFetchedSections = it.liveFetchedSections + CourseSection.PRINCIPAL,
                    )
                }
                if (initialSection != CourseSection.PRINCIPAL &&
                    _uiState.value.activeCourseDetail?.course?.frontEndIdTurma == courseId
                ) {
                    selectCourseSection(initialSection, forceRefresh = true)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                updateDetailForCourse(courseId) {
                    it.copy(
                        isLoading = false,
                        error = if (it.home == null) (e.message ?: "Erro ao abrir Turma Virtual.") else null,
                    )
                }
            }
        }
    }

    fun closeCourse() {
        courseEntryJob?.cancel()
        courseSectionJob?.cancel()
        _uiState.update { it.copy(activeCourseDetail = null) }
    }

    fun selectCourseSection(section: CourseSection, forceRefresh: Boolean = false) {
        val current = _uiState.value.activeCourseDetail ?: return
        val courseId = current.course.frontEndIdTurma
        _uiState.update {
            it.copy(
                activeCourseDetail = current.copy(
                    selectedSection = section,
                    error = null,
                    openedNews = null,
                    openedTaskSubmission = null,
                    openedContent = null,
                    openedPoll = null,
                    openedReferenceDetail = null,
                )
            )
        }
        val alreadyLoadedLive = section in current.liveFetchedSections && when (section) {
            CourseSection.PRINCIPAL -> current.home != null
            CourseSection.NOTICIAS -> current.news != null
            CourseSection.NOTAS -> current.grades != null
            CourseSection.FREQUENCIA -> current.attendance != null
            CourseSection.MATERIAIS -> current.files != null && current.references != null
            CourseSection.ATIVIDADES -> current.tasks != null && current.exams != null
            CourseSection.FORUNS -> current.forums != null
            CourseSection.PLANO_CURSO -> current.syllabus != null
            CourseSection.PROGRAMA -> current.program != null
            CourseSection.GRUPO -> current.group != null
            CourseSection.PARTICIPANTES -> current.participants != null
            CourseSection.ESTATISTICAS -> current.statistics != null && current.timeline != null
        }
        if ((alreadyLoadedLive && !forceRefresh) || _uiState.value.isOfflineMode) return

        courseSectionJob?.cancel()
        courseSectionJob = viewModelScope.launch {
            updateDetailForCourse(courseId) { it.copy(isLoading = true, error = null) }
            withUserPriority {
            try {
                when (section) {
                    CourseSection.PRINCIPAL -> {
                        val home = sdk.getCourseHome(courseId)
                        offlineCache.updateCourse(courseId) { it.copy(home = home) }
                        updateDetailForCourse(courseId) { it.copy(isLoading = false, home = home, liveFetchedSections = it.liveFetchedSections + section) }
                    }
                    CourseSection.NOTICIAS -> {
                        val news = sdk.getCourseNews(courseId)
                        offlineCache.updateCourse(courseId) { it.copy(news = news) }
                        updateDetailForCourse(courseId) { it.copy(isLoading = false, news = news, liveFetchedSections = it.liveFetchedSections + section) }
                    }
                    CourseSection.NOTAS -> {
                        val grades = sdk.getCourseGrades(courseId)
                        offlineCache.updateCourse(courseId) { it.copy(grades = grades) }
                        updateDetailForCourse(courseId) { it.copy(isLoading = false, grades = grades, liveFetchedSections = it.liveFetchedSections + section) }
                    }
                    CourseSection.FREQUENCIA -> {
                        val attendance = sdk.getCourseAttendance(courseId)
                        offlineCache.updateCourse(courseId) { it.copy(attendance = attendance) }
                        updateDetailForCourse(courseId) { it.copy(isLoading = false, attendance = attendance, liveFetchedSections = it.liveFetchedSections + section) }
                    }
                    CourseSection.MATERIAIS -> {
                        val files = runCatching { sdk.getCourseFiles(courseId) }.getOrNull()
                        val refs = runCatching { sdk.getCourseReferences(courseId) }.getOrDefault(emptyList())
                        val contents = runCatching { sdk.getCourseContents(courseId) }.getOrDefault(emptyList())
                        val videos = runCatching { sdk.getCourseVideos(courseId) }.getOrDefault(emptyList())
                        offlineCache.updateCourse(courseId) {
                            it.copy(
                                files = files ?: it.files,
                                references = refs.ifEmpty { it.references ?: emptyList() },
                            )
                        }
                        updateDetailForCourse(courseId) {
                            it.copy(
                                isLoading = false,
                                files = files ?: it.files ?: CourseFilesResult(emptyList()),
                                references = refs,
                                contents = contents,
                                videos = videos,
                                liveFetchedSections = it.liveFetchedSections + section,
                            )
                        }
                    }
                    CourseSection.ATIVIDADES -> {
                        // Cada sub-seção roda protegida por runCatching para que a ausência de
                        // Enquetes ou Questionários na turma NUNCA impeça a exibição das Tarefas!
                        val tasks = runCatching { sdk.getCourseTasks(courseId) }.getOrElse { emptyList() }
                        val exams = runCatching { sdk.getCourseExams(courseId) }.getOrDefault(emptyList())
                        val polls = runCatching { sdk.getCoursePolls(courseId) }.getOrDefault(emptyList())
                        val quizzes = runCatching { sdk.getCourseQuizzes(courseId) }.getOrDefault(emptyList())
                        offlineCache.updateCourse(courseId) { it.copy(tasks = tasks, exams = exams) }
                        updateDetailForCourse(courseId) {
                            it.copy(
                                isLoading = false,
                                tasks = tasks,
                                exams = exams,
                                polls = polls,
                                quizzes = quizzes,
                                liveFetchedSections = it.liveFetchedSections + section,
                            )
                        }
                    }
                    CourseSection.FORUNS -> {
                        val forums = sdk.getCourseForums(courseId)
                        updateDetailForCourse(courseId) { it.copy(isLoading = false, forums = forums, liveFetchedSections = it.liveFetchedSections + section) }
                    }
                    CourseSection.PLANO_CURSO -> {
                        val syllabus = sdk.getCourseSyllabus(courseId)
                        offlineCache.updateCourse(courseId) { it.copy(syllabus = syllabus) }
                        updateDetailForCourse(courseId) { it.copy(isLoading = false, syllabus = syllabus, liveFetchedSections = it.liveFetchedSections + section) }
                    }
                    CourseSection.PROGRAMA -> {
                        val program = sdk.getCourseProgram(courseId)
                        updateDetailForCourse(courseId) { it.copy(isLoading = false, program = program, liveFetchedSections = it.liveFetchedSections + section) }
                    }
                    CourseSection.GRUPO -> {
                        val group = sdk.getCourseGroup(courseId)
                        updateDetailForCourse(courseId) { it.copy(isLoading = false, group = group, liveFetchedSections = it.liveFetchedSections + section) }
                    }
                    CourseSection.PARTICIPANTES -> {
                        val participants = sdk.getCourseParticipants(courseId)
                        offlineCache.updateCourse(courseId) { it.copy(participants = participants) }
                        syncUserPhotoFromParticipants(participants)
                        updateDetailForCourse(courseId) { it.copy(isLoading = false, participants = participants, liveFetchedSections = it.liveFetchedSections + section) }
                    }
                    CourseSection.ESTATISTICAS -> {
                        val stats = runCatching { sdk.getCourseStatistics(courseId) }.getOrNull()
                        val start = _uiState.value.activeCourseDetail?.timelineStartDate.orEmpty()
                        val end = _uiState.value.activeCourseDetail?.timelineEndDate.orEmpty()
                        val timeline = runCatching { sdk.getCourseTimeline(courseId, start, end) }.getOrDefault(emptyList())
                        updateDetailForCourse(courseId) {
                            it.copy(
                                isLoading = false,
                                statistics = stats ?: it.statistics,
                                timeline = timeline,
                                liveFetchedSections = it.liveFetchedSections + section,
                            )
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                updateDetailForCourse(courseId) { it.copy(isLoading = false, error = e.message ?: "Erro ao carregar seção.") }
            }
            }
        }
    }

    fun openCourseReferenceDetail(ref: CourseReference) {
        val courseId = _uiState.value.activeCourseDetail?.course?.frontEndIdTurma ?: return
        viewModelScope.launch {
            updateDetail { it.copy(isLoadingReferenceDetail = true, openedReferenceDetail = null) }
            try {
                var detail = if (ref.id.isNotBlank()) {
                    runCatching { withUserPriority { sdk.getCourseReferenceDetail(courseId, ref.id) } }.getOrNull()
                } else null

                if (detail == null) {
                    detail = CourseReferenceDetail(
                        id = ref.id,
                        description = ref.name,
                        type = ref.type,
                        url = ref.url,
                    )
                }

                // Fallback inteligente: se for livro sem exemplares vinculados diretamente no AVA,
                // pesquisa automaticamente no acervo oficial da UNIR (buscaInternaAcervo.jsf)!
                val isBook = "livro" in ref.type.lowercase() || "obra" in ref.type.lowercase() || "livro" in detail.type.lowercase()
                if (detail.copies.isEmpty() && isBook && ref.name.isNotBlank()) {
                    val searchQuery = detail.bookTitle.ifBlank { ref.name }
                        .replace(Regex("""\([^)]*\)"""), " ")
                        .replace(Regex("""\s+"""), " ")
                        .trim()
                        .take(65)
                    val hits = runCatching { withUserPriority { sdk.searchLibraryCatalog(searchQuery) } }.getOrDefault(emptyList())
                    val firstHit = hits.firstOrNull { it.idTitulo.isNotBlank() }
                    if (firstHit != null) {
                        val fallbackCopies = runCatching {
                            withUserPriority { sdk.getLibraryBookCopies(firstHit.idTitulo, searchQuery) }
                        }.getOrDefault(emptyList())
                        detail = detail.copy(
                            bookTitle = detail.bookTitle.ifBlank { firstHit.title },
                            bookAuthor = detail.bookAuthor.ifBlank { firstHit.author },
                            bookEdition = detail.bookEdition.ifBlank { firstHit.edition },
                            bookYear = detail.bookYear.ifBlank { firstHit.year },
                            copies = fallbackCopies,
                        )
                    }
                }
                updateDetail { it.copy(isLoadingReferenceDetail = false, openedReferenceDetail = detail) }
            } catch (e: Exception) {
                updateDetail { it.copy(isLoadingReferenceDetail = false) }
                _uiState.update { it.copy(snackbarMessage = "Erro ao consultar referência: ${e.message}") }
            }
        }
    }

    fun dismissCourseReferenceDetail() = updateDetail { it.copy(openedReferenceDetail = null) }

    /**
     * Pré-visualiza um arquivo local selecionado pelo usuário (PDF ou imagem) antes de enviar
     * ao SIGAA (em Atividades Complementares ou Envio de Tarefa).
     */
    fun previewLocalUri(uri: Uri, fallbackTitle: String = "Arquivo selecionado") {
        viewModelScope.launch {
            runCatching {
                val (name, bytes, mime) = withContext(Dispatchers.IO) { readUriFile(uri) }
                if (bytes == null || bytes.isEmpty()) error("Não foi possível ler o arquivo selecionado.")
                val displayName = name?.takeIf { it.isNotBlank() } ?: fallbackTitle
                val lower = displayName.lowercase()
                val isPdf = lower.endsWith(".pdf") || mime.contains("pdf", ignoreCase = true) ||
                    (bytes.size >= 4 && bytes[0] == '%'.code.toByte() && bytes[1] == 'P'.code.toByte() && bytes[2] == 'D'.code.toByte() && bytes[3] == 'F'.code.toByte())
                val isImage = mime.startsWith("image/", ignoreCase = true) ||
                    lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp")
                when {
                    isPdf -> {
                        val tempFile = withContext(Dispatchers.IO) {
                            val dir = File(getApplication<Application>().cacheDir, "local_previews").apply { mkdirs() }
                            File(dir, "preview_${System.currentTimeMillis()}.pdf").apply { writeBytes(bytes) }
                        }
                        _uiState.update {
                            it.copy(
                                openedPdf = OpenedPdfState(
                                    file = tempFile,
                                    title = displayName,
                                    mimeType = "application/pdf",
                                ),
                            )
                        }
                    }
                    isImage -> {
                        _uiState.update {
                            it.copy(
                                openedImage = OpenedImageState(
                                    title = displayName,
                                    fileName = displayName,
                                    bytes = bytes,
                                    mimeType = mime.ifBlank { "image/jpeg" },
                                ),
                            )
                        }
                    }
                    else -> {
                        val tempFile = withContext(Dispatchers.IO) {
                            val dir = File(getApplication<Application>().cacheDir, "local_previews").apply { mkdirs() }
                            File(dir, displayName.replace(Regex("""[^\w.\-]"""), "_")).apply { writeBytes(bytes) }
                        }
                        if (!openFileExternally(tempFile, mime)) {
                            _uiState.update { it.copy(snackbarMessage = "Nenhum app instalado para abrir $displayName.") }
                        }
                    }
                }
            }.onFailure { err ->
                _uiState.update { it.copy(snackbarMessage = "Erro ao visualizar arquivo: ${err.message}") }
            }
        }
    }

    fun openContentDetail(contentId: String) {
        val courseId = _uiState.value.activeCourseDetail?.course?.frontEndIdTurma ?: return
        viewModelScope.launch {
            updateDetail { it.copy(isLoading = true) }
            try {
                val detail = sdk.getCourseContentDetail(courseId, contentId)
                updateDetail { it.copy(isLoading = false, openedContent = detail) }
            } catch (e: Exception) {
                updateDetail { it.copy(isLoading = false, error = e.message) }
            }
        }
    }

    fun dismissContentDetail() = updateDetail { it.copy(openedContent = null) }

    fun openPollDetail(pollId: String) {
        val courseId = _uiState.value.activeCourseDetail?.course?.frontEndIdTurma ?: return
        viewModelScope.launch {
            updateDetail { it.copy(isLoading = true) }
            try {
                val detail = sdk.getPollDetail(courseId, pollId)
                updateDetail { it.copy(isLoading = false, openedPoll = detail) }
            } catch (e: Exception) {
                updateDetail { it.copy(isLoading = false, error = e.message) }
            }
        }
    }

    fun dismissPollDetail() = updateDetail { it.copy(openedPoll = null) }

    fun votePoll(pollId: String, optionValue: String) {
        val courseId = _uiState.value.activeCourseDetail?.course?.frontEndIdTurma ?: return
        viewModelScope.launch {
            updateDetail { it.copy(isSubmittingTask = true) }
            val res = runCatching { sdk.votePoll(courseId, pollId, optionValue) }
                .getOrElse { ActionResult(false, it.message ?: "Erro ao votar.") }
            _uiState.update { it.copy(snackbarMessage = res.message) }
            updateDetail { it.copy(isSubmittingTask = false, openedPoll = null) }
            selectCourseSection(CourseSection.ATIVIDADES, forceRefresh = true)
        }
    }

    fun filterTimeline(startDate: String, endDate: String) {
        val courseId = _uiState.value.activeCourseDetail?.course?.frontEndIdTurma ?: return
        viewModelScope.launch {
            updateDetail {
                it.copy(isLoading = true, timelineStartDate = startDate, timelineEndDate = endDate, error = null)
            }
            try {
                val events = sdk.getCourseTimeline(courseId, startDate, endDate)
                updateDetail { it.copy(isLoading = false, timeline = events) }
            } catch (e: Exception) {
                updateDetail { it.copy(isLoading = false, error = e.message ?: "Erro ao filtrar linha do tempo.") }
            }
        }
    }

    fun openNewsDetail(newsId: String) {
        val courseId = _uiState.value.activeCourseDetail?.course?.frontEndIdTurma ?: return
        viewModelScope.launch {
            updateDetail { it.copy(isLoading = true) }
            try {
                val detail = sdk.getNewsDetail(courseId, newsId)
                updateDetail { it.copy(isLoading = false, openedNews = detail) }
            } catch (e: Exception) {
                updateDetail { it.copy(isLoading = false, error = e.message) }
            }
        }
    }

    fun dismissNewsDetail() = updateDetail { it.copy(openedNews = null) }

    fun openTaskSubmissionDetail(taskId: String) {
        val courseId = _uiState.value.activeCourseDetail?.course?.frontEndIdTurma ?: return
        viewModelScope.launch {
            withBusyFileKey("submission:$taskId") {
                try {
                    val detail = sdk.getTaskSubmissionDetail(courseId, taskId)
                    updateDetail { it.copy(openedTaskSubmission = detail) }
                } catch (e: Exception) {
                    _uiState.update { it.copy(snackbarMessage = "Erro ao carregar envio: ${e.message}") }
                }
            }
        }
    }

    fun dismissTaskSubmissionDetail() = updateDetail { it.copy(openedTaskSubmission = null) }

    fun submitSigaaTask(task: CourseTask, comment: String, fileUri: Uri?) {
        val course = _uiState.value.activeCourseDetail?.course ?: return
        viewModelScope.launch {
            updateDetail { it.copy(isSubmittingTask = true, actionStatusMessage = null) }
            try {
                val (fileName, fileBytes, mimeType) = readUriFile(fileUri)
                val result = sdk.submitTask(
                    frontEndIdTurma = course.frontEndIdTurma,
                    taskId = task.id,
                    commentText = comment,
                    fileName = fileName,
                    fileBytes = fileBytes,
                    mimeType = mimeType,
                )
                updateDetail { it.copy(isSubmittingTask = false, actionStatusMessage = result.message) }
                _uiState.update { it.copy(snackbarMessage = result.message) }
                if (result.success) {
                    val updated = plannerRepo.upsert(
                        AcademicPost(
                            type = AcademicPostType.TRABALHO,
                            title = task.title,
                            courseCode = course.code,
                            courseName = course.name,
                            dueDate = task.deliveryPeriod,
                            description = comment.ifBlank { task.description },
                            attachmentName = fileName,
                            completed = true,
                            submittedToSigaa = true,
                        )
                    )
                    _uiState.update { it.copy(customPosts = updated) }
                    SigaaTodayWidgetProvider.refreshAll(getApplication())
                    selectCourseSection(CourseSection.ATIVIDADES, forceRefresh = true)
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Erro ao enviar atividade para o SIGAA."
                updateDetail { it.copy(isSubmittingTask = false, actionStatusMessage = msg) }
                _uiState.update { it.copy(snackbarMessage = msg) }
            }
        }
    }

    private suspend inline fun withBusyFileKey(key: String, block: () -> Unit) {
        _uiState.update { it.copy(busyFileKeys = it.busyFileKeys + key) }
        try {
            block()
        } finally {
            _uiState.update { it.copy(busyFileKeys = it.busyFileKeys - key) }
        }
    }

    fun downloadCourseFile(fileId: String, fromPrincipal: Boolean = false, previewOnly: Boolean = false) {
        val activeCourse = _uiState.value.activeCourseDetail?.course ?: return
        val courseId = activeCourse.frontEndIdTurma
        val busyKey = "${if (previewOnly) "preview" else "download"}:$fileId"
        viewModelScope.launch {
            withBusyFileKey(busyKey) {
                _uiState.update {
                    it.copy(snackbarMessage = if (previewOnly) "Carregando visualização..." else "Baixando arquivo para Downloads...")
                }
                try {
                    val downloaded = sdk.downloadCourseFile(courseId, fileId, fromPrincipal)
                    withContext(Dispatchers.IO) {
                        offlineDownloadsRepo.registerFile(
                            courseCode = activeCourse.code,
                            courseName = activeCourse.name,
                            fileName = downloaded.fileName,
                            mimeType = downloaded.mimeType,
                            bytes = downloaded.bytes,
                        )
                    }
                    _uiState.update { it.copy(offlineDownloads = offlineDownloadsRepo.loadAll()) }
                    saveAndPresentFile(downloaded, displayTitle = downloaded.fileName, downloadOnly = !previewOnly)
                } catch (e: Exception) {
                    _uiState.update { it.copy(snackbarMessage = "Erro no download: ${e.message}") }
                }
            }
        }
    }

    fun downloadAllCourseFilesZip() {
        val courseId = _uiState.value.activeCourseDetail?.course?.frontEndIdTurma ?: return
        viewModelScope.launch {
            withBusyFileKey("zip_all") {
                _uiState.update { it.copy(snackbarMessage = "Gerando ZIP de todos os arquivos...") }
                try {
                    val downloaded = sdk.downloadAllCourseFilesZip(courseId)
                    saveAndPresentFile(downloaded, displayTitle = downloaded.fileName, downloadOnly = true)
                } catch (e: Exception) {
                    _uiState.update { it.copy(snackbarMessage = "Erro ao baixar ZIP: ${e.message}") }
                }
            }
        }
    }

    fun downloadAuthenticatedUrl(url: String, fallbackName: String, previewOnly: Boolean = false) {
        val busyKey = "${if (previewOnly) "preview" else "download"}:$url"
        viewModelScope.launch {
            withBusyFileKey(busyKey) {
                _uiState.update {
                    it.copy(snackbarMessage = if (previewOnly) "Abrindo $fallbackName..." else "Baixando $fallbackName para Downloads...")
                }
                try {
                    val bytes = sdk.downloadAuthenticatedBytes(url)
                    val mime = when {
                        fallbackName.endsWith(".pdf", ignoreCase = true) -> "application/pdf"
                        fallbackName.endsWith(".png", ignoreCase = true) -> "image/png"
                        fallbackName.endsWith(".jpg", ignoreCase = true) || fallbackName.endsWith(".jpeg", ignoreCase = true) -> "image/jpeg"
                        else -> "application/octet-stream"
                    }
                    saveAndPresentFile(DownloadedFile(fallbackName, mime, bytes), displayTitle = fallbackName, downloadOnly = !previewOnly)
                } catch (e: Exception) {
                    _uiState.update { it.copy(snackbarMessage = "Erro ao baixar: ${e.message}") }
                }
            }
        }
    }

    fun openImageViewer(title: String, bytes: ByteArray, fileName: String = "imagem_sigaa.png") {
        _uiState.update {
            it.copy(openedImage = OpenedImageState(title = title, fileName = fileName, bytes = bytes))
        }
    }

    fun dismissImageViewer() {
        _uiState.update { it.copy(openedImage = null) }
    }

    fun saveOpenedImageToDownloads() {
        val opened = _uiState.value.openedImage ?: return
        viewModelScope.launch {
            withBusyFileKey("img_save") {
                val ctx = getApplication<Application>()
                val safeName = opened.fileName.replace(Regex("""[^\w.\- ()]"""), "_")
                val dir = File(ctx.cacheDir, "downloads").apply { mkdirs() }
                val outFile = File(dir, safeName).apply { writeBytes(opened.bytes) }
                val (saved, location) = saveToPublicDownloads(outFile, opened.mimeType)
                val msg = if (saved) "Imagem salva em $location" else "Não foi possível salvar em Downloads ($location)"
                _uiState.update {
                    it.copy(
                        lastDownloadedFile = OpenedPdfState(outFile, opened.title, opened.mimeType),
                        snackbarMessage = msg,
                    )
                }
            }
        }
    }

    fun openWebView(title: String, url: String) {
        val fullUrl = if (url.startsWith("http")) url else "https://sigaa.unir.br$url"
        _uiState.update {
            it.copy(
                openedWebView = OpenedWebViewState(
                    title = title,
                    url = fullUrl,
                    cookieHeader = sdk.getSessionCookieHeader(),
                )
            )
        }
    }

    fun dismissWebView() {
        _uiState.update { it.copy(openedWebView = null) }
    }

    fun dismissInternalPdfViewer() {
        _uiState.update { it.copy(openedPdf = null) }
    }

    fun saveOpenedPdfToPublicDownloads() {
        val opened = _uiState.value.openedPdf ?: return
        viewModelScope.launch {
            withBusyFileKey("pdf_save") {
                val (saved, location) = saveToPublicDownloads(opened.file, opened.mimeType)
                val msg = if (saved) "PDF salvo em $location" else "Não foi possível salvar em Downloads ($location)"
                _uiState.update {
                    it.copy(
                        lastDownloadedFile = opened,
                        snackbarMessage = msg,
                    )
                }
            }
        }
    }

    fun openOpenedPdfExternally() {
        val opened = _uiState.value.openedPdf ?: return
        openFileExternally(opened.file, opened.mimeType)
    }

    fun openLastDownloadedExternally() {
        val last = _uiState.value.lastDownloadedFile ?: return
        openFileExternally(last.file, last.mimeType)
    }

    // --- v3.0: Dados Pessoais (/sigaa/graduacao/discente/dados_discente.jsf) ---

    fun openPersonalData() {
        if (_uiState.value.isOfflineMode) {
            _uiState.update { it.copy(snackbarMessage = "Reconecte-se online para consultar/editar seus dados pessoais.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingPersonalData = true) }
            try {
                val form = sdk.getPersonalDataForm()
                _uiState.update { it.copy(isLoadingPersonalData = false, personalDataForm = form) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoadingPersonalData = false, snackbarMessage = "Erro ao carregar dados pessoais: ${e.message}")
                }
            }
        }
    }

    fun dismissPersonalData() {
        _uiState.update { it.copy(personalDataForm = null) }
    }

    fun savePersonalData(formData: PersonalDataForm) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingPersonalData = true) }
            try {
                val res = sdk.updatePersonalData(formData)
                _uiState.update {
                    it.copy(
                        isSavingPersonalData = false,
                        personalDataForm = if (res.success) null else it.personalDataForm,
                        snackbarMessage = res.message,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isSavingPersonalData = false, snackbarMessage = "Erro ao salvar dados pessoais: ${e.message}")
                }
            }
        }
    }

    // --- v3.1: Caixa Postal em formato de Chat + Resolução de Nomes Reais + openCourseByCode ---

    private val knownUserNames = mutableMapOf<String, String>()

    fun getSessionCookieHeader(): String = sdk.getSessionCookieHeader()

    fun openCourseByCode(code: String) {
        val clean = code.trim().uppercase()
        if (clean.isBlank()) return
        val courses = _uiState.value.courses
        val found = courses.firstOrNull { it.isCurrent && it.code.trim().equals(clean, ignoreCase = true) }
            ?: courses.firstOrNull { it.code.trim().equals(clean, ignoreCase = true) }
            ?: courses.firstOrNull { it.code.trim().contains(clean, ignoreCase = true) }
        if (found != null) {
            openCourse(found)
        } else {
            _uiState.update {
                it.copy(snackbarMessage = "Você ainda não possui turma vinculada ao código $clean.")
            }
        }
    }

    private fun seedKnownNamesFromCache() {
        val snapshot = offlineCache.load()
        snapshot.courseDetails.values.forEach { detail ->
            detail.participants?.teachers?.forEach { t ->
                if (!t.login.isNullOrBlank() && t.name.isNotBlank()) {
                    knownUserNames[t.login!!.trim()] = formatDisplayName(t.name)
                }
            }
            detail.participants?.students?.forEach { s ->
                if (!s.username.isNullOrBlank() && s.name.isNotBlank()) {
                    knownUserNames[s.username!!.trim()] = formatDisplayName(s.name)
                }
            }
        }
    }

    private fun formatDisplayName(raw: String): String {
        val cleaned = raw.trim().replace(Regex("""^\d{2,10}\s*-\s*"""), "").trim()
        if (cleaned.isBlank()) return raw.trim()
        val letters = cleaned.filter { it.isLetter() }
        if (letters.isEmpty() || letters.count { it.isUpperCase() } <= letters.length * 0.7) return cleaned
        val lowerSet = setOf("de", "da", "do", "dos", "das", "e")
        return cleaned.split(Regex("""\s+""")).mapIndexed { idx, w ->
            val low = w.lowercase()
            if (idx > 0 && low in lowerSet) low
            else low.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }.joinToString(" ")
    }

    fun loadMailboxPage(folder: MailboxFolder = _uiState.value.portalServices.mailboxFolder, page: Int = 0) {
        viewModelScope.launch {
            updatePortal { it.copy(isLoading = true, error = null, mailboxFolder = folder) }
            try {
                seedKnownNamesFromCache()
                val res = withUserPriority { sdk.getMailboxPage(folder, page) }
                val enriched = res.messages.map { msg ->
                    val login = msg.senderLogin.ifBlank { msg.sender.substringBefore("/").substringBefore("(").trim() }
                    val resolved = knownUserNames[login]
                    if (!resolved.isNullOrBlank() && msg.senderDisplayName.isBlank()) {
                        msg.copy(senderLogin = login, senderDisplayName = resolved)
                    } else {
                        msg.copy(senderLogin = login)
                    }
                }
                if (folder == MailboxFolder.INBOX && page == 0) {
                    offlineCache.update { it.copy(mailbox = enriched) }
                }
                updatePortal {
                    it.copy(
                        isLoading = false,
                        mailbox = enriched,
                        mailboxFolder = res.folder,
                        mailboxPage = res.currentPage,
                        mailboxTotalPages = res.totalPages,
                    )
                }
            } catch (e: Exception) {
                updatePortal { it.copy(isLoading = false, error = e.message ?: "Erro ao carregar Caixa Postal.") }
            }
        }
    }

    fun openMailboxChatThread(
        threadKey: String,
        peerLogin: String,
        peerDisplayName: String,
        threadSummaries: List<MailboxMessageSummary>,
    ) {
        val uniqueSummaries = threadSummaries.distinctBy { it.id }
        val ordered = uniqueSummaries.reversed() // mais antiga no topo, mais recente embaixo (estilo Chat)
        val capturedFolder = _uiState.value.portalServices.mailboxFolder
        val capturedPage = _uiState.value.portalServices.mailboxPage
        val initialBubbles = ordered.map { msg ->
            MailboxChatBubble(
                summary = msg,
                subject = msg.subject,
                body = null,
                senderDisplayName = if (msg.isSentByMe) "Você" else peerDisplayName,
                date = msg.date,
                isFromMe = msg.isSentByMe,
                isLoadingBody = true,
            )
        }
        updatePortal {
            it.copy(
                openedChatThread = MailboxChatThread(
                    threadKey = threadKey,
                    peerLogin = peerLogin,
                    peerDisplayName = peerDisplayName,
                    messages = initialBubbles,
                    isLoading = true,
                )
            )
        }
        viewModelScope.launch {
            val loadedBubbles = initialBubbles.toMutableList()
            var resolvedPeerName = peerDisplayName
            // Carrega o corpo real das últimas 8 mensagens da conversa (mais recentes primeiro para resposta rápida)
            val indicesToLoad = loadedBubbles.indices.reversed().take(8)
            for (idx in indicesToLoad) {
                val bubble = loadedBubbles[idx]
                val folder = if (bubble.isFromMe) MailboxFolder.SENT else capturedFolder
                val detail = runCatching {
                    sdk.readMailboxMessageFromFolder(bubble.summary, folder, capturedPage)
                }.getOrNull()
                if (detail != null) {
                    val cleanName = if (!bubble.isFromMe && detail.sender.isNotBlank()) {
                        formatDisplayName(detail.sender).also { name ->
                            if (peerLogin.isNotBlank()) knownUserNames[peerLogin] = name
                            if (resolvedPeerName.isBlank() || resolvedPeerName.all { it.isDigit() } || resolvedPeerName.contains("/")) {
                                resolvedPeerName = name
                            }
                        }
                    } else if (bubble.isFromMe && detail.recipient.isNotBlank()) {
                        formatDisplayName(detail.recipient).also { name ->
                            if (peerLogin.isNotBlank()) knownUserNames[peerLogin] = name
                            if (resolvedPeerName.isBlank() || resolvedPeerName.all { it.isDigit() } || resolvedPeerName.contains("/")) {
                                resolvedPeerName = name
                            }
                        }
                    } else {
                        bubble.senderDisplayName
                    }
                    loadedBubbles[idx] = bubble.copy(
                        subject = detail.subject.ifBlank { bubble.subject },
                        body = detail.body,
                        senderDisplayName = if (bubble.isFromMe) "Você" else cleanName,
                        date = detail.date.ifBlank { bubble.date },
                        attachmentName = detail.attachmentName,
                        isLoadingBody = false,
                    )
                } else {
                    loadedBubbles[idx] = bubble.copy(
                        body = bubble.subject,
                        isLoadingBody = false,
                    )
                }
                updatePortal { p ->
                    val current = p.openedChatThread ?: return@updatePortal p
                    if (current.threadKey != threadKey) return@updatePortal p
                    p.copy(
                        openedChatThread = current.copy(
                            peerDisplayName = resolvedPeerName,
                            messages = loadedBubbles.toList(),
                        ),
                        mailbox = if (peerLogin.isNotBlank() && resolvedPeerName.isNotBlank()) {
                            p.mailbox.map { m ->
                                val login = m.senderLogin.ifBlank { m.sender.substringBefore("/").substringBefore("(").trim() }
                                if (login.equals(peerLogin, ignoreCase = true)) {
                                    m.copy(senderDisplayName = resolvedPeerName)
                                } else m
                            }
                        } else {
                            p.mailbox
                        },
                    )
                }
            }
            updatePortal { p ->
                val current = p.openedChatThread ?: return@updatePortal p
                if (current.threadKey != threadKey) return@updatePortal p
                p.copy(openedChatThread = current.copy(isLoading = false))
            }
        }
    }

    fun dismissMailboxChatThread() {
        updatePortal { it.copy(openedChatThread = null) }
    }

    fun sendChatMessage(peerLogin: String, subject: String, body: String, attachmentUri: Uri? = null) {
        if (peerLogin.isBlank() || (body.isBlank() && attachmentUri == null)) return
        val effectiveSubject = subject.trim().ifBlank { "Mensagem via SIGAA UNIR" }
        val effectiveBody = body.trim().ifBlank { "Segue arquivo em anexo." }
        viewModelScope.launch {
            updatePortal { p ->
                p.copy(
                    isActionBusy = true,
                    openedChatThread = p.openedChatThread?.copy(isSending = true),
                )
            }
            try {
                val (attName, attBytes, attMime) = if (attachmentUri != null) {
                    readUriFile(attachmentUri)
                } else {
                    Triple(null, null, "application/octet-stream")
                }
                val res = sdk.sendMailboxMessage(
                    recipientLogin = peerLogin,
                    subject = effectiveSubject,
                    body = effectiveBody,
                    attachmentFileName = attName,
                    attachmentBytes = attBytes,
                    attachmentMimeType = attMime,
                )
                val nowStr = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.forLanguageTag("pt-BR"))
                    .format(java.util.Date())
                val syntheticSummary = MailboxMessageSummary(
                    id = "local_${System.currentTimeMillis()}",
                    subject = effectiveSubject,
                    sender = peerLogin,
                    date = nowStr,
                    isUnread = false,
                    senderLogin = peerLogin,
                    isSentByMe = true,
                )
                updatePortal { p ->
                    val cur = p.openedChatThread
                    val updatedThread = if (cur != null && res.success) {
                        cur.copy(
                            isSending = false,
                            messages = cur.messages + MailboxChatBubble(
                                summary = syntheticSummary,
                                subject = effectiveSubject,
                                body = effectiveBody,
                                senderDisplayName = "Você",
                                date = nowStr,
                                isFromMe = true,
                                attachmentName = attName,
                                isLoadingBody = false,
                            ),
                        )
                    } else {
                        cur?.copy(isSending = false)
                    }
                    p.copy(
                        isActionBusy = false,
                        openedChatThread = updatedThread,
                        mailboxSent = if (res.success) listOf(syntheticSummary) + p.mailboxSent else p.mailboxSent,
                    )
                }
                if (!res.success) {
                    _uiState.update { it.copy(snackbarMessage = res.message) }
                }
            } catch (e: Exception) {
                updatePortal { p ->
                    p.copy(
                        isActionBusy = false,
                        openedChatThread = p.openedChatThread?.copy(isSending = false),
                    )
                }
                _uiState.update { it.copy(snackbarMessage = "Erro ao enviar: ${e.message}") }
            }
        }
    }

    fun markAllMailboxRead() {
        viewModelScope.launch {
            updatePortal { it.copy(isActionBusy = true) }
            try {
                val res = sdk.markAllMailboxRead()
                updatePortal { it.copy(isActionBusy = false) }
                _uiState.update { it.copy(snackbarMessage = res.message) }
                if (res.success) loadMailboxPage(_uiState.value.portalServices.mailboxFolder, _uiState.value.portalServices.mailboxPage)
            } catch (e: Exception) {
                updatePortal { it.copy(isActionBusy = false) }
                _uiState.update { it.copy(snackbarMessage = "Erro: ${e.message}") }
            }
        }
    }

    fun deleteMailboxMessage(summary: MailboxMessageSummary) {
        val currentFolder = _uiState.value.portalServices.mailboxFolder
        val currentPage = _uiState.value.portalServices.mailboxPage
        viewModelScope.launch {
            updatePortal { it.copy(isActionBusy = true) }
            try {
                val res = sdk.deleteMailboxMessage(summary, currentFolder, currentPage)
                updatePortal { p ->
                    val updatedThread = p.openedChatThread?.let { t ->
                        val remaining = t.messages.filterNot { it.summary.id == summary.id }
                        if (remaining.isEmpty()) null else t.copy(messages = remaining)
                    }
                    p.copy(isActionBusy = false, openedMail = null, openedMailSummary = null, openedChatThread = updatedThread)
                }
                _uiState.update { it.copy(snackbarMessage = res.message) }
                if (res.success) loadMailboxPage(currentFolder, currentPage)
            } catch (e: Exception) {
                updatePortal { it.copy(isActionBusy = false) }
                _uiState.update { it.copy(snackbarMessage = "Erro ao excluir: ${e.message}") }
            }
        }
    }

    fun deleteMailboxConversation(thread: MailboxChatThread) {
        val currentFolder = _uiState.value.portalServices.mailboxFolder
        val currentPage = _uiState.value.portalServices.mailboxPage
        viewModelScope.launch {
            updatePortal { it.copy(isActionBusy = true) }
            _uiState.update { it.copy(snackbarMessage = "Excluindo conversa...") }
            try {
                val res = sdk.deleteMailboxConversation(
                    summaries = thread.messages.map { it.summary },
                    fallbackFolder = currentFolder,
                    page = currentPage,
                )
                updatePortal { it.copy(isActionBusy = false, openedChatThread = null) }
                _uiState.update { it.copy(snackbarMessage = res.message) }
                if (res.success) loadMailboxPage(currentFolder, currentPage)
            } catch (e: Exception) {
                updatePortal { it.copy(isActionBusy = false) }
                _uiState.update { it.copy(snackbarMessage = "Erro ao excluir conversa: ${e.message}") }
            }
        }
    }

    fun emptyMailboxTrash() {
        viewModelScope.launch {
            updatePortal { it.copy(isActionBusy = true) }
            _uiState.update { it.copy(snackbarMessage = "Esvaziando Lixeira no SIGAA...") }
            try {
                val res = sdk.emptyMailboxTrash()
                updatePortal { it.copy(isActionBusy = false, openedChatThread = null) }
                _uiState.update { it.copy(snackbarMessage = res.message) }
                if (res.success) loadMailboxPage(MailboxFolder.TRASH, 0)
            } catch (e: Exception) {
                updatePortal { it.copy(isActionBusy = false) }
                _uiState.update { it.copy(snackbarMessage = "Erro ao esvaziar lixeira: ${e.message}") }
            }
        }
    }

    fun deleteMailboxMessages(summaries: List<MailboxMessageSummary>) {
        if (summaries.isEmpty()) return
        val currentFolder = _uiState.value.portalServices.mailboxFolder
        val currentPage = _uiState.value.portalServices.mailboxPage
        viewModelScope.launch {
            updatePortal { it.copy(isActionBusy = true) }
            try {
                val res = withUserPriority {
                    sdk.deleteMailboxConversation(
                        summaries = summaries,
                        fallbackFolder = currentFolder,
                        page = currentPage,
                    )
                }
                updatePortal { it.copy(isActionBusy = false, openedMail = null, openedMailSummary = null) }
                _uiState.update { it.copy(snackbarMessage = res.message) }
                if (res.success) loadMailboxPage(currentFolder, currentPage)
            } catch (e: Exception) {
                updatePortal { it.copy(isActionBusy = false) }
                _uiState.update { it.copy(snackbarMessage = "Erro ao excluir seleção: ${e.message}") }
            }
        }
    }

    fun downloadMailboxAttachment(summary: MailboxMessageSummary, previewOnly: Boolean = false) {
        val currentFolder = _uiState.value.portalServices.mailboxFolder
        val currentPage = _uiState.value.portalServices.mailboxPage
        viewModelScope.launch {
            withBusyFileKey("mail_attach:${summary.id}:$previewOnly") {
                try {
                    val file = withUserPriority { sdk.downloadMailboxAttachment(summary, currentFolder, currentPage) }
                    if (file != null && file.bytes.isNotEmpty()) {
                        saveAndPresentFile(file, displayTitle = file.fileName, downloadOnly = !previewOnly)
                    } else {
                        _uiState.update { it.copy(snackbarMessage = "Anexo não disponível para download direto.") }
                    }
                } catch (e: Exception) {
                    _uiState.update { it.copy(snackbarMessage = "Erro ao baixar anexo: ${e.message}") }
                }
            }
        }
    }

    // --- v3.2: Pesquisas / Avaliação Institucional & RU SIPAC Nativo ---

    fun preloadInstitutionalEvaluationsSilently() {
        loadInstitutionalEvaluations(silent = true)
    }

    fun loadInstitutionalEvaluations(silent: Boolean = false) {
        if (_uiState.value.isOfflineMode) return
        viewModelScope.launch {
            if (!silent) {
                updatePortal { it.copy(isLoading = true, error = null) }
            }
            try {
                val hub = sdk.getInstitutionalEvaluations()
                updatePortal {
                    it.copy(
                        isLoading = if (silent) it.isLoading else false,
                        evaluationHub = hub,
                        institutionalEvalStatus = hub.resultSummary,
                    )
                }
            } catch (e: Exception) {
                if (!silent) {
                    updatePortal { it.copy(isLoading = false, error = e.message) }
                }
            }
        }
    }

    fun openInstitutionalEvaluation(item: InstitutionalEvaluationItem) {
        if (_uiState.value.isOfflineMode) {
            _uiState.update { it.copy(snackbarMessage = "Reconecte-se online para consultar ou responder à Avaliação Institucional.") }
            return
        }
        viewModelScope.launch {
            updatePortal { it.copy(isOpeningEvaluation = true) }
            try {
                val formDetail = sdk.loadInstitutionalEvaluationForm(item)
                if (formDetail.alreadyCompleted) {
                    val msg = "Esta avaliação institucional já foi respondida no SIGAA."
                    updatePortal { portal ->
                        val currentHub = portal.evaluationHub
                        val updatedHub = currentHub?.let { h ->
                            val remainingPending = h.pending.filterNot {
                                it.id == item.id ||
                                    (it.period.equals(item.period, true) && it.title.equals(item.title, true))
                            }
                            val alreadyInPrev = h.previous.any {
                                it.id == item.id ||
                                    (it.period.equals(item.period, true) && it.title.equals(item.title, true))
                            }
                            val updatedPrev = if (alreadyInPrev) {
                                h.previous
                            } else {
                                listOf(item.copy(isCompleted = true, canReview = false)) + h.previous
                            }
                            h.copy(pending = remainingPending, previous = updatedPrev)
                        }
                        portal.copy(
                            isOpeningEvaluation = false,
                            openedEvaluationForm = null,
                            evaluationHub = updatedHub,
                        )
                    }
                    _uiState.update { it.copy(snackbarMessage = msg) }
                } else {
                    updatePortal {
                        it.copy(
                            isOpeningEvaluation = false,
                            openedEvaluationForm = formDetail,
                        )
                    }
                }
            } catch (e: Exception) {
                val msg = "Erro ao abrir avaliação: ${e.message}"
                updatePortal { it.copy(isOpeningEvaluation = false) }
                _uiState.update { it.copy(snackbarMessage = msg) }
            }
        }
    }

    fun dismissInstitutionalEvaluationForm() {
        updatePortal { it.copy(openedEvaluationForm = null) }
    }

    fun submitInstitutionalEvaluation(
        item: InstitutionalEvaluationItem,
        selectAnswers: Map<String, String>,
        multiAnswers: Map<String, Set<String>>,
        commentAnswers: Map<String, String>,
        finalize: Boolean,
    ) {
        viewModelScope.launch {
            updatePortal { it.copy(isSubmittingEvaluation = true) }
            try {
                val res = sdk.submitInstitutionalEvaluationForm(
                    item = item,
                    selectAnswers = selectAnswers,
                    multiAnswers = multiAnswers,
                    commentAnswers = commentAnswers,
                    finalize = finalize,
                )
                updatePortal {
                    it.copy(
                        isSubmittingEvaluation = false,
                        openedEvaluationForm = if (res.success && finalize) null else it.openedEvaluationForm,
                    )
                }
                _uiState.update { it.copy(snackbarMessage = res.message) }
                if (res.success && finalize) {
                    loadInstitutionalEvaluations()
                }
            } catch (e: Exception) {
                val msg = "Erro ao enviar avaliação: ${e.message}"
                updatePortal { it.copy(isSubmittingEvaluation = false) }
                _uiState.update { it.copy(snackbarMessage = msg) }
            }
        }
    }

    fun loadRuSipacSummary() {
        if (_uiState.value.isOfflineMode) return
        viewModelScope.launch {
            updatePortal { it.copy(isLoadingRuSipac = true) }
            try {
                val report = sdk.getRuSipacSummary()
                updatePortal {
                    it.copy(
                        isLoadingRuSipac = false,
                        ruCardBalance = report,
                        ruSipacStatus = report.statusMessage,
                    )
                }
            } catch (e: Exception) {
                updatePortal {
                    it.copy(
                        isLoadingRuSipac = false,
                        ruSipacStatus = e.message ?: "Não foi possível consultar o saldo no SIPAC.",
                    )
                }
            }
        }
    }

    // --- v3.0: Matrícula / Rematrícula Online & Estrutura Curricular ---

    fun loadEnrollmentOnlineAndMatrix() {
        viewModelScope.launch {
            updatePortal { it.copy(isLoadingEnrollment = true, error = null) }
            try {
                var online = withUserPriority { runCatching { sdk.getEnrollmentOnlineState() }.getOrNull() }
                    ?: EnrollmentOnlineState(
                        isOpen = false,
                        statusMessage = "Não está no período oficial de matrículas on-line no momento.",
                    )

                // Quando fora do período de matrícula, extrai IMEDIATAMENTE a próxima data oficial de
                // Matrícula Online / Rematrícula do Calendário Acadêmico mais recente (ex.: 2027/1)
                // antes das requisições secundárias (comprovante/matriz), garantindo resposta rápida!
                var activeCal = _uiState.value.portalServices.activeCalendar
                if (!online.isOpen) {
                    val todayStartMs = java.util.Calendar.getInstance().apply {
                        set(java.util.Calendar.HOUR_OF_DAY, 0)
                        set(java.util.Calendar.MINUTE, 0)
                        set(java.util.Calendar.SECOND, 0)
                        set(java.util.Calendar.MILLISECOND, 0)
                    }.timeInMillis

                    fun normEnrollmentText(s: String): String =
                        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
                            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
                            .replace(Regex("[-_/]+"), " ")
                            .replace(Regex("\\s+"), " ")
                            .trim()
                            .lowercase(java.util.Locale.ROOT)

                    fun stripTrancamentoLines(text: String): String =
                        text.lines()
                            .filterNot { normEnrollmentText(it).contains("trancamento") }
                            .joinToString("\n")
                            .trim()

                    fun isExcludedEnrollmentLabel(labelNorm: String): Boolean {
                        val hardExcluded = listOf(
                            "trancamento",
                            "ferias",
                            "suplementar",
                            "diploma",
                            "colacao",
                            "cancelamento",
                            "pos graduacao",
                            "posgraduacao",
                            "estagio",
                            "aluno especial",
                            "processamento",
                            "resultado",
                            "deferimento",
                            "indeferimento",
                        ).any { it in labelNorm }
                        if (hardExcluded) return true
                        val isOnlyFreshmen = ("ingressante" in labelNorm || "calouro" in labelNorm || "sisu" in labelNorm) &&
                            !("veterano" in labelNorm || "regular" in labelNorm || "rematricula" in labelNorm || "on line" in labelNorm || "online" in labelNorm)
                        return isOnlyFreshmen
                    }

                    fun isRematriculaEvent(category: String, label: String): Boolean {
                        val labelNorm = normEnrollmentText(label)
                        if (isExcludedEnrollmentLabel(labelNorm)) return false
                        val low = normEnrollmentText("$category $label")
                        return ("matr" in low && ("online" in low || "on line" in low)) ||
                            ("rematricula" in low) ||
                            ("renova" in low && "matr" in low) ||
                            ("redimension" in low && "matr" in low) ||
                            ("ajuste" in low && "matr" in low) ||
                            ("solicitacao" in low && "matr" in low) ||
                            ("periodo de matricula" in low) ||
                            labelNorm == "matricula" ||
                            labelNorm == "matriculas"
                    }

                    fun priorityOf(title: String): Int {
                        val low = normEnrollmentText(title)
                        return when {
                            "matr" in low && ("online" in low || "on line" in low) -> 0
                            "rematricula" in low || ("renova" in low && "matr" in low) -> 1
                            "redimension" in low -> 2
                            "ajuste" in low -> 3
                            "extraordinaria" in low -> 4
                            else -> 3
                        }
                    }

                    fun calendarPeriodSortKey(label: String): Int {
                        val m = Regex("""(20\d{2})\s*[./-]\s*([12])""").find(label)
                        if (m != null) {
                            val yr = m.groupValues[1].toIntOrNull() ?: 0
                            val sem = m.groupValues[2].toIntOrNull() ?: 0
                            return yr * 10 + sem
                        }
                        val yrOnly = Regex("""(20\d{2})""").find(label)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                        return yrOnly * 10
                    }

                    fun deduplicateWindows(list: List<EnrollmentPeriodWindow>): List<EnrollmentPeriodWindow> {
                        val sorted = list.sortedWith(
                            compareBy<EnrollmentPeriodWindow> { priorityOf(it.title) }
                                .thenBy { parseFirstFutureOrCurrentDateMillis(it.dateRange) ?: Long.MAX_VALUE }
                        )
                        val seenDates = mutableSetOf<String>()
                        val result = mutableListOf<EnrollmentPeriodWindow>()
                        for (win in sorted) {
                            val dateKey = normEnrollmentText(win.dateRange)
                            val isAjuste = "ajuste" in normEnrollmentText(win.title)
                            // Oculta "Ajustes das Matrículas/Turmas" quando repete exatamente a mesma data da janela principal
                            if (isAjuste && dateKey in seenDates) continue
                            seenDates.add(dateKey)
                            result.add(win)
                        }
                        return result.take(3)
                    }

                    fun extractRematriculaWindows(cal: AcademicCalendarDetail): List<EnrollmentPeriodWindow> {
                        val strict = cal.events.filter { ev ->
                            isRematriculaEvent(ev.category, ev.label)
                        }
                        val fallbackMatr = if (strict.isEmpty()) {
                            cal.events.filter { ev ->
                                val ln = normEnrollmentText(ev.label)
                                "matr" in ln && !isExcludedEnrollmentLabel(ln)
                            }
                        } else emptyList()

                        val all = (strict.ifEmpty { fallbackMatr }).map { ev ->
                            EnrollmentPeriodWindow(
                                title = ev.label,
                                dateRange = ev.dateRange,
                                source = "Calendário ${cal.periodLabel}".trim(),
                            )
                        }
                        val upcoming = all.filter { win ->
                            val endMs = parseLastDateMillis(win.dateRange) ?: parseFirstFutureOrCurrentDateMillis(win.dateRange)
                            endMs != null && endMs >= todayStartMs
                        }
                        return deduplicateWindows(upcoming.ifEmpty { all })
                    }

                    fun hasUpcomingWindow(list: List<EnrollmentPeriodWindow>): Boolean =
                        list.any { win ->
                            val endMs = parseLastDateMillis(win.dateRange) ?: parseFirstFutureOrCurrentDateMillis(win.dateRange)
                            endMs != null && endMs >= todayStartMs
                        }

                    // Limpa qualquer menção a trancamento no statusMessage / orientações / processamento
                    val cleanStatus = stripTrancamentoLines(online.statusMessage).ifBlank {
                        "Não está no período oficial de matrículas on-line no momento."
                    }
                    online = online.copy(
                        statusMessage = cleanStatus,
                        orientationsSummary = stripTrancamentoLines(online.orientationsSummary),
                        processingResultSummary = stripTrancamentoLines(online.processingResultSummary),
                    )

                    val existingFuture = deduplicateWindows(
                        online.scheduleWindows.filter { win ->
                            val endMs = parseLastDateMillis(win.dateRange) ?: parseFirstFutureOrCurrentDateMillis(win.dateRange)
                            endMs != null && endMs >= todayStartMs && isRematriculaEvent("", win.title)
                        }
                    )

                    if (existingFuture.isEmpty()) {
                        var calWindows = activeCal?.let { extractRematriculaWindows(it) }.orEmpty()
                        if (!hasUpcomingWindow(calWindows)) {
                            val calPair = runCatching { sdk.getAcademicCalendars() }.getOrNull()
                            if (calPair != null) {
                                val (calList, firstDetail) = calPair
                                val firstId = calList.firstOrNull()?.id
                                if (firstDetail != null) {
                                    val firstWins = extractRematriculaWindows(firstDetail)
                                    if (hasUpcomingWindow(firstWins)) {
                                        activeCal = firstDetail
                                        calWindows = firstWins
                                    } else if (calWindows.isEmpty()) {
                                        activeCal = firstDetail
                                        calWindows = firstWins
                                    }
                                }
                                if (!hasUpcomingWindow(calWindows) && calList.isNotEmpty()) {
                                    val ordered = calList
                                        .filter { it.id != firstId }
                                        .sortedByDescending { calendarPeriodSortKey(it.label) }
                                        .take(6)
                                    for (candidate in ordered) {
                                        val detail = runCatching { sdk.getAcademicCalendarDetail(candidate) }.getOrNull() ?: continue
                                        val candidateWindows = extractRematriculaWindows(detail)
                                        if (hasUpcomingWindow(candidateWindows)) {
                                            activeCal = detail
                                            calWindows = candidateWindows
                                            break
                                        }
                                    }
                                }
                            }
                        }
                        if (calWindows.isNotEmpty()) {
                            val upcomingPeriod = activeCal?.periodLabel?.takeIf { it.isNotBlank() && hasUpcomingWindow(calWindows) }
                            online = online.copy(
                                scheduleWindows = calWindows,
                                periodLabel = upcomingPeriod ?: online.periodLabel.ifBlank { activeCal?.periodLabel.orEmpty() },
                            )
                        }
                    } else {
                        online = online.copy(scheduleWindows = existingFuture)
                    }
                }

                // Persiste a próxima janela de rematrícula para alertas em segundo plano e cache offline instantâneo
                online.scheduleWindows.firstOrNull()?.let { firstWin ->
                    val nextDate = parseFirstFutureOrCurrentDateMillis(firstWin.dateRange)
                    if (nextDate != null) {
                        val winLabel = "${firstWin.title}: ${firstWin.dateRange}"
                        prefs.nextEnrollmentStartMillis = nextDate
                        prefs.nextEnrollmentWindowLabel = winLabel
                        br.unir.sigaa.app.notifications.SigaaSyncScheduler.scheduleEnrollmentOpeningAlerts(
                            getApplication(),
                            nextDate,
                            winLabel,
                        )
                    }
                }
                offlineCache.update {
                    it.copy(
                        enrollmentOnline = online,
                        calendarDetail = activeCal ?: it.calendarDetail,
                    )
                }

                // Emite IMEDIATAMENTE a janela da Matrícula Online para a UI sem esperar matriz/comprovante!
                updatePortal {
                    it.copy(
                        isLoadingEnrollment = false,
                        enrollmentOnline = online,
                        activeCalendar = activeCal ?: it.activeCalendar,
                    )
                }

                // Carrega dados complementares das sub-abas (Comprovante, Matriz e Pesquisas) sem travar a aba principal
                val receipt = runCatching { sdk.getEnrollmentReceipt() }.getOrNull()
                val matrix = runCatching {
                    sdk.getCurriculumStructure(_uiState.value.profile?.course.orEmpty())
                }.getOrNull()
                val evalHub = _uiState.value.portalServices.evaluationHub
                    ?: runCatching { sdk.getInstitutionalEvaluations() }.getOrNull()

                updatePortal {
                    it.copy(
                        enrollmentReceipt = receipt ?: it.enrollmentReceipt,
                        curriculumStructure = matrix ?: it.curriculumStructure,
                        evaluationHub = evalHub ?: it.evaluationHub,
                    )
                }
            } catch (e: Exception) {
                updatePortal { it.copy(isLoadingEnrollment = false, error = e.message) }
            }
        }
    }

    fun submitEnrollmentOnline(selectedCheckboxes: Map<String, String>) {
        viewModelScope.launch {
            updatePortal { it.copy(isActionBusy = true) }
            try {
                val res = sdk.submitEnrollmentSelection(selectedCheckboxes)
                updatePortal { it.copy(isActionBusy = false) }
                _uiState.update { it.copy(snackbarMessage = res.message) }
                if (res.success) loadEnrollmentOnlineAndMatrix()
            } catch (e: Exception) {
                updatePortal { it.copy(isActionBusy = false) }
                _uiState.update { it.copy(snackbarMessage = "Erro na matrícula: ${e.message}") }
            }
        }
    }

    // --- Atividades Curriculares Complementares (ACC) ---

    fun setComplementaryGoalHours(hours: Int) {
        val safe = hours.coerceIn(20, 600)
        prefs.complementaryGoalHours = safe
        _uiState.update { it.copy(complementaryGoalHours = safe) }
    }

    fun loadComplementaryActivities() {
        viewModelScope.launch {
            updatePortal { it.copy(isLoading = true, error = null) }
            try {
                val summary = withUserPriority { sdk.getComplementaryActivities() }
                offlineCache.update { it.copy(complementaryActivities = summary) }
                updatePortal { it.copy(isLoading = false, complementaryActivities = summary) }
            } catch (e: Exception) {
                updatePortal { it.copy(isLoading = false, error = e.message) }
            }
        }
    }

    fun loadComplementaryActivityFormSpec() {
        viewModelScope.launch {
            updatePortal { it.copy(isLoadingComplementaryForm = true) }
            try {
                val spec = withUserPriority { sdk.getComplementaryActivityFormSpec() }
                updatePortal {
                    it.copy(
                        isLoadingComplementaryForm = false,
                        complementaryFormSpec = spec,
                    )
                }
            } catch (e: Exception) {
                updatePortal { it.copy(isLoadingComplementaryForm = false) }
                _uiState.update { it.copy(snackbarMessage = "Erro ao carregar formulário de ACC: ${e.message}") }
            }
        }
    }

    fun openComplementaryActivityDetail(entry: ComplementaryActivityEntry) {
        if (entry.id.isBlank()) {
            _uiState.update { it.copy(snackbarMessage = "Este registro não possui ID de detalhamento no SIGAA.") }
            return
        }
        viewModelScope.launch {
            updatePortal { it.copy(isLoadingComplementaryDetail = true) }
            try {
                val detail = withUserPriority { sdk.getComplementaryActivityDetail(entry.id) }
                updatePortal {
                    it.copy(
                        isLoadingComplementaryDetail = false,
                        openedComplementaryDetail = detail,
                    )
                }
            } catch (e: Exception) {
                updatePortal { it.copy(isLoadingComplementaryDetail = false) }
                _uiState.update { it.copy(snackbarMessage = "Erro ao detalhar registro: ${e.message}") }
            }
        }
    }

    fun dismissComplementaryActivityDetail() {
        updatePortal { it.copy(openedComplementaryDetail = null) }
    }

    fun downloadComplementaryActivityCertificate(entryId: String, previewOnly: Boolean) {
        viewModelScope.launch {
            updatePortal { it.copy(isActionBusy = true) }
            try {
                val file = withUserPriority { sdk.downloadComplementaryActivityCertificate(entryId) }
                updatePortal { it.copy(isActionBusy = false) }
                saveAndPresentFile(
                    file = file,
                    displayTitle = file.fileName.ifBlank { "Comprovante ACC" },
                    downloadOnly = !previewOnly,
                )
            } catch (e: Exception) {
                updatePortal { it.copy(isActionBusy = false) }
                _uiState.update { it.copy(snackbarMessage = "Erro ao baixar comprovante: ${e.message}") }
            }
        }
    }

    fun registerComplementaryActivity(typeId: String, description: String, certUri: Uri?) {
        viewModelScope.launch {
            updatePortal { it.copy(isActionBusy = true) }
            try {
                val (fileName, bytes, mime) = if (certUri != null) readUriFile(certUri) else Triple(null, null, "application/pdf")
                val res = withUserPriority {
                    sdk.registerComplementaryActivity(
                        typeId = typeId,
                        description = description,
                        certFileName = fileName,
                        certBytes = bytes,
                        certMime = mime,
                    )
                }
                updatePortal {
                    it.copy(
                        isActionBusy = false,
                        complementarySubmitSuccessNonce = if (res.success) {
                            it.complementarySubmitSuccessNonce + 1
                        } else {
                            it.complementarySubmitSuccessNonce
                        },
                    )
                }
                _uiState.update { it.copy(snackbarMessage = res.message) }
                if (res.success) loadComplementaryActivities()
            } catch (e: Exception) {
                updatePortal { it.copy(isActionBusy = false) }
                _uiState.update { it.copy(snackbarMessage = "Erro ao registrar atividade: ${e.message}") }
            }
        }
    }

    /**
     * Carregamento em 3 camadas: RAM -> Disco (`DiskAvatarCache`, 0ms mesmo offline) -> Rede.
     */
    suspend fun loadAuthenticatedImageBytes(url: String): ByteArray? {
        imageCache[url]?.let { return it }
        val fromDisk = withContext(Dispatchers.IO) { diskAvatarCache.get(url) }
        if (fromDisk != null) {
            imageCache[url] = fromDisk
            return fromDisk
        }
        if (_uiState.value.isOfflineMode) return null
        return runCatching {
            val bytes = sdk.downloadAuthenticatedBytes(url)
            val looksHtml = bytes.size >= 5 && String(bytes, 0, minOf(bytes.size, 32)).trimStart().startsWith("<")
            if (bytes.size > 64 && !looksHtml) {
                imageCache[url] = bytes
                withContext(Dispatchers.IO) { diskAvatarCache.put(url, bytes) }
                bytes
            } else {
                null
            }
        }.getOrNull()
    }

    // --- Gestão e Postagem de Atividades / Trabalhos / Avaliações ---

    fun addOrUpdatePost(
        type: AcademicPostType,
        title: String,
        course: CourseSummary?,
        dueDate: String,
        dueTime: String,
        weightOrScore: String,
        description: String,
        attachmentUri: Uri?,
    ) {
        val (fileName, _, _) = readUriMetadata(attachmentUri)
        val post = AcademicPost(
            type = type,
            title = title.trim(),
            courseCode = course?.code ?: "GERAL",
            courseName = course?.name ?: "Disciplina Geral",
            dueDate = dueDate.trim().ifBlank { "Sem data" },
            dueTime = dueTime.trim(),
            weightOrScore = weightOrScore.trim(),
            description = description.trim(),
            attachmentName = fileName,
            attachmentUri = attachmentUri?.toString(),
        )
        val updated = plannerRepo.upsert(post)
        SigaaTodayWidgetProvider.refreshAll(getApplication())
        _uiState.update {
            it.copy(customPosts = updated, snackbarMessage = "${type.label} \"${post.title}\" publicada!")
        }
    }

    fun togglePostCompleted(postId: String) {
        val before = _uiState.value.customPosts.firstOrNull { it.id == postId }
        val updated = plannerRepo.toggleCompleted(postId)
        SigaaTodayWidgetProvider.refreshAll(getApplication())
        pendingUndoAction = {
            val reverted = plannerRepo.toggleCompleted(postId)
            SigaaTodayWidgetProvider.refreshAll(getApplication())
            _uiState.update { it.copy(customPosts = reverted) }
        }
        val label = if (before?.completed == true) "Marcado como pendente." else "Marcado como concluído."
        _uiState.update {
            it.copy(
                customPosts = updated,
                snackbarMessage = label,
                snackbarUndoActionLabel = "Desfazer",
            )
        }
    }

    fun deletePost(postId: String) {
        val removed = _uiState.value.customPosts.firstOrNull { it.id == postId }
        val updated = plannerRepo.delete(postId)
        SigaaTodayWidgetProvider.refreshAll(getApplication())
        pendingUndoAction = removed?.let { post ->
            {
                val restored = plannerRepo.upsert(post)
                SigaaTodayWidgetProvider.refreshAll(getApplication())
                _uiState.update { it.copy(customPosts = restored) }
            }
        }
        _uiState.update {
            it.copy(
                customPosts = updated,
                snackbarMessage = "Item removido.",
                snackbarUndoActionLabel = if (removed != null) "Desfazer" else null,
            )
        }
    }

    fun importExamToPlanner(exam: CourseExam, course: CourseSummary) {
        val post = AcademicPost(
            type = AcademicPostType.AVALIACAO,
            title = exam.description,
            courseCode = course.code,
            courseName = course.name,
            dueDate = exam.date,
            dueTime = exam.time,
            description = "Avaliação importada da Turma Virtual (${course.period})",
        )
        val updated = plannerRepo.upsert(post)
        SigaaTodayWidgetProvider.refreshAll(getApplication())
        _uiState.update {
            it.copy(customPosts = updated, snackbarMessage = "Avaliação salva na sua agenda de Atividades!")
        }
    }

    /**
     * Exporta uma data do Calendário Acadêmico diretamente para o app de Agenda do celular
     * (sem poluir a aba de Atividades acadêmicas com avisos institucionais da UNIR).
     */
    fun importCalendarEventToPlanner(ev: AcademicCalendarEvent, period: String) {
        val ctx = getApplication<Application>()
        val sdf = java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.forLanguageTag("pt-BR"))
        val dates = Regex("""\d{2}/\d{2}/\d{4}""").findAll(ev.dateRange).map { it.value }.toList()
        val startMillis = dates.getOrNull(0)?.let { runCatching { sdf.parse(it)?.time }.getOrNull() }
        val endMillis = dates.getOrNull(1)?.let { runCatching { sdf.parse(it)?.time }.getOrNull() }

        val calIntent = Intent(Intent.ACTION_INSERT).apply {
            data = android.provider.CalendarContract.Events.CONTENT_URI
            putExtra(android.provider.CalendarContract.Events.TITLE, "${ev.label} (UNIR $period)")
            putExtra(android.provider.CalendarContract.Events.DESCRIPTION, "${ev.category}: ${ev.dateRange}")
            putExtra(android.provider.CalendarContract.EXTRA_EVENT_ALL_DAY, true)
            if (startMillis != null) {
                putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMillis)
                putExtra(
                    android.provider.CalendarContract.EXTRA_EVENT_END_TIME,
                    endMillis ?: (startMillis + 24L * 60L * 60L * 1000L),
                )
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching {
            ctx.startActivity(calIntent)
            true
        }.getOrDefault(false)
        _uiState.update {
            it.copy(
                snackbarMessage = if (opened) {
                    "Abrindo Agenda do celular para salvar \"${ev.label}\"..."
                } else {
                    "Nenhum aplicativo de calendário encontrado no dispositivo."
                }
            )
        }
    }

    private fun updateDetail(transform: (CourseDetailUiState) -> CourseDetailUiState) {
        _uiState.update { state -> state.copy(activeCourseDetail = state.activeCourseDetail?.let(transform)) }
    }

    private fun updatePortal(transform: (PortalServicesUiState) -> PortalServicesUiState) {
        _uiState.update { state -> state.copy(portalServices = transform(state.portalServices)) }
    }

    private fun resolveSafeMimeType(fileName: String, rawMime: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val fromExt = if (ext.isNotBlank()) {
            android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        } else null
        val cleanedRaw = rawMime.substringBefore(";").trim().lowercase()
        return when {
            !fromExt.isNullOrBlank() -> fromExt
            cleanedRaw.isNotBlank() &&
                cleanedRaw != "application/force-download" &&
                cleanedRaw != "binary/octet-stream" &&
                cleanedRaw != "*/*" -> cleanedRaw
            else -> "application/octet-stream"
        }
    }

    /**
     * Converte o Atestado de Matrícula em HTML (quando o aluno está matriculado no período atual)
     * para um PDF multi-página real usando `android.graphics.pdf.PdfDocument`, permitindo
     * visualização interna e download em `.pdf`.
     */
    private fun renderHtmlDocumentToPdf(title: String, htmlBytes: ByteArray): ByteArray? = runCatching {
        val plainText = SigaaClient.extractPlainTextFromHtml(htmlBytes)
        if (plainText.isEmpty()) return null

        val pdf = android.graphics.pdf.PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val marginX = 40f
        val titlePaint = android.graphics.Paint().apply {
            color = android.graphics.Color.BLACK
            textSize = 14f
            isFakeBoldText = true
            isAntiAlias = true
        }
        val bodyPaint = android.graphics.Paint().apply {
            color = android.graphics.Color.DKGRAY
            textSize = 10f
            isAntiAlias = true
        }
        val wrappedLines = mutableListOf<String>()
        val maxChars = 78
        for (line in plainText) {
            if (line.length <= maxChars) {
                wrappedLines.add(line)
            } else {
                var rem = line
                while (rem.length > maxChars) {
                    val splitAt = rem.lastIndexOf(' ', maxChars).takeIf { it > 20 } ?: maxChars
                    wrappedLines.add(rem.substring(0, splitAt).trim())
                    rem = rem.substring(splitAt).trim()
                }
                if (rem.isNotBlank()) wrappedLines.add(rem)
            }
        }

        var pageNum = 1
        var lineIdx = 0
        while (lineIdx < wrappedLines.size) {
            val pageInfo = android.graphics.pdf.PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create()
            val page = pdf.startPage(pageInfo)
            val canvas = page.canvas
            canvas.drawColor(android.graphics.Color.WHITE)
            var y = 48f
            if (pageNum == 1) {
                canvas.drawText(title, marginX, y, titlePaint)
                y += 24f
            }
            while (lineIdx < wrappedLines.size && y < pageHeight - 40f) {
                canvas.drawText(wrappedLines[lineIdx], marginX, y, bodyPaint)
                y += 15f
                lineIdx++
            }
            pdf.finishPage(page)
            pageNum++
        }
        val out = java.io.ByteArrayOutputStream()
        pdf.writeTo(out)
        pdf.close()
        out.toByteArray()
    }.getOrNull()

    private suspend fun saveAndPresentFile(
        file: DownloadedFile,
        displayTitle: String,
        downloadOnly: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        val ctx = getApplication<Application>()
        val cleanMimeRaw = file.mimeType.substringBefore(";").trim()
        var effectiveBytes = file.bytes
        var effectiveName = file.fileName.replace(Regex("""[^\w.\- ()]"""), "_").trim().ifBlank { "arquivo_sigaa" }
        var cleanMime = resolveSafeMimeType(effectiveName, cleanMimeRaw)

        // Se for Atestado de Matrícula retornado em HTML pelo SIGAA, converte para PDF real!
        if (cleanMimeRaw.startsWith("text/html", ignoreCase = true) &&
            displayTitle.contains("Atestado", ignoreCase = true)
        ) {
            val convertedPdf = renderHtmlDocumentToPdf("Atestado de Matrícula — UNIR", file.bytes)
            if (convertedPdf != null && convertedPdf.size > 200) {
                effectiveBytes = convertedPdf
                effectiveName = effectiveName.substringBeforeLast('.') + ".pdf"
                cleanMime = "application/pdf"
            }
        }

        val isPdf = cleanMime.equals("application/pdf", ignoreCase = true) ||
            effectiveName.endsWith(".pdf", ignoreCase = true) ||
            (effectiveBytes.size >= 4 && String(effectiveBytes, 0, 4) == "%PDF")
        val isImage = cleanMime.startsWith("image/", ignoreCase = true) ||
            effectiveName.endsWith(".png", ignoreCase = true) ||
            effectiveName.endsWith(".jpg", ignoreCase = true) ||
            effectiveName.endsWith(".jpeg", ignoreCase = true) ||
            effectiveName.endsWith(".webp", ignoreCase = true) ||
            effectiveName.endsWith(".gif", ignoreCase = true)

        if (isPdf && !effectiveName.endsWith(".pdf", ignoreCase = true)) {
            effectiveName = "$effectiveName.pdf"
            cleanMime = "application/pdf"
        }

        val dir = File(ctx.cacheDir, "downloads").apply { mkdirs() }
        val outFile = File(dir, effectiveName)
        outFile.writeBytes(effectiveBytes)

        if (downloadOnly) {
            val (saved, location) = saveToPublicDownloads(outFile, cleanMime)
            val msg = if (saved) {
                "Baixado em $location"
            } else {
                "Falha ao salvar em Downloads ($location)"
            }
            _uiState.update {
                it.copy(
                    lastDownloadedFile = OpenedPdfState(outFile, displayTitle, cleanMime.ifBlank { "*/*" }),
                    snackbarMessage = msg,
                )
            }
            return@withContext
        }

        when {
            isPdf -> {
                _uiState.update {
                    it.copy(
                        openedPdf = OpenedPdfState(file = outFile, title = displayTitle, mimeType = "application/pdf"),
                        snackbarMessage = null,
                    )
                }
            }
            isImage -> {
                _uiState.update {
                    it.copy(
                        openedImage = OpenedImageState(
                            title = displayTitle,
                            fileName = effectiveName,
                            bytes = effectiveBytes,
                            mimeType = cleanMime.ifBlank { "image/png" },
                        ),
                        snackbarMessage = null,
                    )
                }
            }
            else -> {
                // Word, Excel, PowerPoint, ZIP etc.: salva diretamente em Downloads/SIGAA_UNIR sem forçar abrir/compartilhar.
                val (saved, location) = saveToPublicDownloads(outFile, cleanMime)
                val msg = if (saved) {
                    "Baixado em $location"
                } else {
                    "Falha ao salvar em Downloads ($location)"
                }
                _uiState.update {
                    it.copy(
                        lastDownloadedFile = OpenedPdfState(outFile, displayTitle, cleanMime.ifBlank { "*/*" }),
                        snackbarMessage = msg,
                    )
                }
            }
        }
    }

    private suspend fun saveToPublicDownloads(file: File, mimeType: String): Pair<Boolean, String> =
        withContext(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            if (!file.exists() || file.length() <= 0L) {
                return@withContext false to "arquivo vazio"
            }
            val safeMime = resolveSafeMimeType(file.name, mimeType)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val pathsToTry = listOf(
                    "${Environment.DIRECTORY_DOWNLOADS}/SIGAA_UNIR/" to "Downloads/SIGAA_UNIR/${file.name}",
                    "${Environment.DIRECTORY_DOWNLOADS}/" to "Downloads/${file.name}",
                )
                var lastErr = "MediaStore indisponível"
                for ((relPath, displayPath) in pathsToTry) {
                    val result = runCatching {
                        val resolver = ctx.contentResolver
                        val values = ContentValues().apply {
                            put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                            put(MediaStore.Downloads.MIME_TYPE, safeMime)
                            put(MediaStore.Downloads.RELATIVE_PATH, relPath)
                            put(MediaStore.Downloads.SIZE, file.length())
                            put(MediaStore.Downloads.IS_PENDING, 1)
                        }
                        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                            ?: error("insert retornou null para $relPath")
                        try {
                            resolver.openOutputStream(uri, "w")?.use { out ->
                                file.inputStream().use { inp -> inp.copyTo(out) }
                                out.flush()
                            } ?: error("openOutputStream retornou null")
                            val doneValues = ContentValues().apply {
                                put(MediaStore.Downloads.IS_PENDING, 0)
                            }
                            resolver.update(uri, doneValues, null, null)
                            true to displayPath
                        } catch (writeErr: Throwable) {
                            runCatching { resolver.delete(uri, null, null) }
                            throw writeErr
                        }
                    }
                    result.onSuccess { return@withContext it }
                    result.onFailure { lastErr = it.message ?: it.javaClass.simpleName }
                }
                return@withContext false to lastErr
            } else {
                val publicResult = runCatching {
                    @Suppress("DEPRECATION")
                    val rootDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    val targetDir = File(rootDir, "SIGAA_UNIR").apply { mkdirs() }
                    val targetFile = File(targetDir, file.name)
                    file.copyTo(targetFile, overwrite = true)
                    android.media.MediaScannerConnection.scanFile(
                        ctx,
                        arrayOf(targetFile.absolutePath),
                        arrayOf(safeMime),
                        null,
                    )
                    true to "Downloads/SIGAA_UNIR/${file.name}"
                }
                publicResult.onSuccess { return@withContext it }
                return@withContext runCatching {
                    val fallbackDir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                        ?: error("Diretório indisponível")
                    val target = File(fallbackDir, file.name)
                    file.copyTo(target, overwrite = true)
                    true to "Armazenamento do App/Downloads/${file.name}"
                }.getOrElse { false to (it.message ?: "permissão negada") }
            }
        }

    private fun openFileExternally(file: File, mimeType: String): Boolean {
        val ctx = getApplication<Application>()
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val openIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            ctx.startActivity(openIntent)
            true
        }.getOrDefault(false)
    }

    private fun readUriMetadata(uri: Uri?): Triple<String?, ByteArray?, String> {
        if (uri == null) return Triple(null, null, "application/octet-stream")
        val ctx = getApplication<Application>()
        var displayName: String? = null
        ctx.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
                displayName = cursor.getString(idx)
            }
        }
        val mime = ctx.contentResolver.getType(uri) ?: "application/octet-stream"
        return Triple(displayName ?: uri.lastPathSegment ?: "anexo", null, mime)
    }

    private suspend fun readUriFile(uri: Uri?): Triple<String?, ByteArray?, String> =
        withContext(Dispatchers.IO) {
            if (uri == null) return@withContext Triple(null, null, "application/octet-stream")
            val (name, _, mime) = readUriMetadata(uri)
            val bytes = getApplication<Application>().contentResolver.openInputStream(uri)?.use {
                it.readBytes()
            }
            Triple(name, bytes, mime)
        }

    // ==================== NOVOS RECURSOS v4.0 ====================

    fun exportScheduleToCalendarIcs() {
        viewModelScope.launch {
            runCatching {
                val state = _uiState.value
                withContext(Dispatchers.IO) {
                    SigaaExportUtils.exportAndShareIcs(
                        context = getApplication(),
                        courses = state.courses,
                        activities = state.sigaaActivitiesFeed,
                        plannerPosts = state.customPosts,
                    )
                }
            }.onSuccess {
                _uiState.update { it.copy(snackbarMessage = "Calendário .ics pronto para importar na sua Agenda!") }
            }.onFailure { err ->
                _uiState.update { it.copy(snackbarMessage = "Não foi possível exportar .ics: ${err.message}") }
            }
        }
    }

    fun shareScheduleAsPng() {
        viewModelScope.launch {
            runCatching {
                val state = _uiState.value
                val accentColor = br.unir.sigaa.app.ui.theme.SigaaColorTheme.fromSigaaId(state.sigaaThemeId).primaryHex
                val accentInt = android.graphics.Color.argb(
                    255,
                    (accentColor.red * 255).toInt(),
                    (accentColor.green * 255).toInt(),
                    (accentColor.blue * 255).toInt(),
                )
                val png = withContext(Dispatchers.IO) {
                    SigaaExportUtils.renderScheduleToPngFile(
                        context = getApplication(),
                        courses = state.courses,
                        studentName = state.profile?.name.orEmpty(),
                        accentColorInt = accentInt,
                    )
                }
                SigaaExportUtils.shareFile(
                    context = getApplication(),
                    file = png,
                    mimeType = "image/png",
                    chooserTitle = "Compartilhar Grade de Horários (PNG)",
                )
            }.onSuccess {
                _uiState.update { it.copy(snackbarMessage = "Imagem da grade gerada!") }
            }.onFailure { err ->
                _uiState.update { it.copy(snackbarMessage = "Erro ao gerar imagem da grade: ${err.message}") }
            }
        }
    }

    private fun parseFirstFutureOrCurrentDateMillis(dateRange: String): Long? {
        val match = Regex("""(\d{2})/(\d{2})/(\d{4})""").find(dateRange) ?: return null
        val fmt = java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.ROOT).apply { isLenient = false }
        return runCatching { fmt.parse(match.value)?.time }.getOrNull()
    }

    private fun parseLastDateMillis(dateRange: String): Long? {
        val match = Regex("""(\d{2})/(\d{2})/(\d{4})""").findAll(dateRange).lastOrNull() ?: return null
        val fmt = java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.ROOT).apply { isLenient = false }
        return runCatching { fmt.parse(match.value)?.time }.getOrNull()
    }

    fun saveRuCardCache(qrDataUrl: String, metaText: String) {
        if (qrDataUrl.isNotBlank() && br.unir.sigaa.app.ui.components.isValidCachedQrDataUrl(qrDataUrl)) {
            prefs.cachedRuQrDataUrl = qrDataUrl
        }
        if (metaText.isNotBlank()) {
            prefs.cachedRuCardMeta = metaText
        }
        val safeQr = prefs.cachedRuQrDataUrl.takeIf { br.unir.sigaa.app.ui.components.isValidCachedQrDataUrl(it) }.orEmpty()
        _uiState.update {
            it.copy(
                cachedRuQrDataUrl = safeQr,
                cachedRuCardMeta = prefs.cachedRuCardMeta,
            )
        }
    }

    fun saveRuMenuCache(menuJson: String) {
        if (menuJson.isBlank()) return
        val now = System.currentTimeMillis()
        prefs.cachedRuMenuJson = menuJson
        prefs.cachedRuMenuSavedAtMillis = now
        _uiState.update {
            it.copy(
                cachedRuMenuJson = menuJson,
                cachedRuMenuSavedAtMillis = now,
            )
        }
    }

    fun showMessage(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun searchGlobal(query: String): List<GlobalSearchResult> {
        return GlobalSearchEngine.search(
            query = query,
            state = _uiState.value,
            offlineSnapshot = offlineCache.load(),
            offlineDownloads = _uiState.value.offlineDownloads,
        )
    }

    // --- Questionários nativos (#2) ---

    fun openCourseQuiz(quiz: CourseQuiz) {
        val detail = _uiState.value.activeCourseDetail ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(activeCourseDetail = it.activeCourseDetail?.copy(isLoadingQuiz = true, error = null))
            }
            runCatching {
                sdk.getCourseQuizDetail(detail.course.frontEndIdTurma, quiz)
            }.onSuccess { quizDetail ->
                _uiState.update {
                    it.copy(
                        activeCourseDetail = it.activeCourseDetail?.copy(
                            isLoadingQuiz = false,
                            openedQuiz = quizDetail,
                        )
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        activeCourseDetail = it.activeCourseDetail?.copy(isLoadingQuiz = false),
                        snackbarMessage = "Erro ao abrir questionário: ${err.message}",
                    )
                }
            }
        }
    }

    fun closeCourseQuiz() {
        _uiState.update {
            it.copy(activeCourseDetail = it.activeCourseDetail?.copy(openedQuiz = null))
        }
    }

    fun submitCourseQuiz(
        singleAnswers: Map<String, String>,
        multiAnswers: Map<String, Set<String>>,
        textAnswers: Map<String, String>,
    ) {
        val detail = _uiState.value.activeCourseDetail ?: return
        val quizDetail = detail.openedQuiz ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(activeCourseDetail = it.activeCourseDetail?.copy(isSubmittingQuiz = true))
            }
            runCatching {
                sdk.submitCourseQuiz(quizDetail, singleAnswers, multiAnswers, textAnswers)
            }.onSuccess { res ->
                _uiState.update {
                    it.copy(
                        activeCourseDetail = it.activeCourseDetail?.copy(
                            isSubmittingQuiz = false,
                            openedQuiz = if (res.success) null else quizDetail,
                        ),
                        snackbarMessage = res.message,
                    )
                }
                if (res.success) {
                    selectCourseSection(CourseSection.ATIVIDADES, forceRefresh = true)
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        activeCourseDetail = it.activeCourseDetail?.copy(isSubmittingQuiz = false),
                        snackbarMessage = "Erro ao enviar questionário: ${err.message}",
                    )
                }
            }
        }
    }

    // --- SAE / Bolsas / Auxílios / Estágios (#7) ---

    fun loadSaeAssistanceReport() {
        viewModelScope.launch {
            _uiState.update { it.copy(portalServices = it.portalServices.copy(isLoading = true, error = null)) }
            runCatching {
                sdk.getSaeAssistanceReport()
            }.onSuccess { report ->
                offlineCache.update { it.copy(saeReport = report) }
                _uiState.update {
                    it.copy(
                        portalServices = it.portalServices.copy(
                            isLoading = false,
                            saeReport = report,
                        )
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        portalServices = it.portalServices.copy(
                            isLoading = false,
                            error = "Erro ao carregar Bolsas e SAE: ${err.message}",
                        )
                    )
                }
            }
        }
    }

    fun loadResearchReport() {
        viewModelScope.launch {
            _uiState.update { it.copy(portalServices = it.portalServices.copy(isLoading = true, error = null)) }
            runCatching { sdk.getResearchPortalReport() }
                .onSuccess { rep ->
                    offlineCache.update { it.copy(researchReport = rep) }
                    _uiState.update { it.copy(portalServices = it.portalServices.copy(isLoading = false, researchReport = rep)) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(portalServices = it.portalServices.copy(isLoading = false, error = "Erro ao carregar Pesquisa: ${err.message}")) }
                }
        }
    }

    fun loadExtensionReport() {
        viewModelScope.launch {
            _uiState.update { it.copy(portalServices = it.portalServices.copy(isLoading = true, error = null)) }
            runCatching { sdk.getExtensionPortalReport() }
                .onSuccess { rep ->
                    offlineCache.update { it.copy(extensionReport = rep) }
                    _uiState.update { it.copy(portalServices = it.portalServices.copy(isLoading = false, extensionReport = rep)) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(portalServices = it.portalServices.copy(isLoading = false, error = "Erro ao carregar Extensão: ${err.message}")) }
                }
        }
    }

    fun loadMonitoringReport() {
        viewModelScope.launch {
            _uiState.update { it.copy(portalServices = it.portalServices.copy(isLoading = true, error = null)) }
            runCatching { sdk.getMonitoringPortalReport() }
                .onSuccess { rep ->
                    offlineCache.update { it.copy(monitoringReport = rep) }
                    _uiState.update { it.copy(portalServices = it.portalServices.copy(isLoading = false, monitoringReport = rep)) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(portalServices = it.portalServices.copy(isLoading = false, error = "Erro ao carregar Monitoria: ${err.message}")) }
                }
        }
    }

    fun loadInternshipsReport() {
        viewModelScope.launch {
            _uiState.update { it.copy(portalServices = it.portalServices.copy(isLoading = true, error = null)) }
            runCatching { sdk.getInternshipsPortalReport() }
                .onSuccess { rep ->
                    offlineCache.update { it.copy(internshipsReport = rep) }
                    _uiState.update { it.copy(portalServices = it.portalServices.copy(isLoading = false, internshipsReport = rep)) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(portalServices = it.portalServices.copy(isLoading = false, error = "Erro ao carregar Estágios: ${err.message}")) }
                }
        }
    }

    fun loadAssociatedActionsReport() {
        viewModelScope.launch {
            _uiState.update { it.copy(portalServices = it.portalServices.copy(isLoading = true, error = null)) }
            runCatching { sdk.getAssociatedActionsPortalReport() }
                .onSuccess { rep ->
                    offlineCache.update { it.copy(associatedActionsReport = rep) }
                    _uiState.update { it.copy(portalServices = it.portalServices.copy(isLoading = false, associatedActionsReport = rep)) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(portalServices = it.portalServices.copy(isLoading = false, error = "Erro ao carregar Ações Associadas: ${err.message}")) }
                }
        }
    }

    fun loadLibraryExtraReport() {
        viewModelScope.launch {
            runCatching { sdk.getLibraryExtraReport() }
                .onSuccess { rep ->
                    offlineCache.update { it.copy(libraryExtraReport = rep) }
                    _uiState.update { it.copy(portalServices = it.portalServices.copy(libraryExtraReport = rep)) }
                }
        }
    }

    fun downloadLibraryClearancePdf() =
        downloadOfficialDocument(
            OfficialDocumentKey.LIBRARY_CLEARANCE,
            "Quitação da Biblioteca UNIR",
        ) { sdk.downloadLibraryClearancePdf() }

    fun downloadPriorityStudentCertificatePdf() =
        downloadOfficialDocument(
            OfficialDocumentKey.PRIORITY_CERT,
            "Declaração de Discente Prioritário",
        ) { sdk.downloadPriorityStudentCertificatePdf() }

    // --- Modo Estudo Offline / Gerenciador de Downloads (#6) ---

    fun downloadAllCurrentCourseMaterials() {
        val detail = _uiState.value.activeCourseDetail ?: return
        val files = detail.files?.files.orEmpty()
        if (files.isEmpty()) {
            _uiState.update { it.copy(snackbarMessage = "Nenhum material disponível nesta disciplina.") }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(activeCourseDetail = it.activeCourseDetail?.copy(isDownloadingAllMaterials = true))
            }
            var savedCount = 0
            for (f in files) {
                runCatching {
                    val downloaded = sdk.downloadCourseFile(detail.course.frontEndIdTurma, f.id, fromPrincipal = false)
                    withContext(Dispatchers.IO) {
                        offlineDownloadsRepo.registerFile(
                            courseCode = detail.course.code,
                            courseName = detail.course.name,
                            fileName = downloaded.fileName,
                            mimeType = downloaded.mimeType,
                            bytes = downloaded.bytes,
                        )
                    }
                    savedCount++
                }
            }
            val updatedList = withContext(Dispatchers.IO) { offlineDownloadsRepo.loadAll() }
            _uiState.update {
                it.copy(
                    offlineDownloads = updatedList,
                    activeCourseDetail = it.activeCourseDetail?.copy(isDownloadingAllMaterials = false),
                    snackbarMessage = if (savedCount > 0) {
                        "$savedCount de ${files.size} material(is) salvos no Modo Estudo Offline!"
                    } else {
                        "Não foi possível baixar os materiais desta disciplina."
                    },
                )
            }
        }
    }

    fun openOfflineDownload(entry: OfflineDownloadedEntry) {
        val file = File(entry.localPath)
        if (!file.exists()) {
            _uiState.update { it.copy(snackbarMessage = "Arquivo não encontrado no armazenamento.") }
            return
        }
        val lower = entry.fileName.lowercase()
        when {
            lower.endsWith(".pdf") || entry.mimeType.contains("pdf", ignoreCase = true) -> {
                _uiState.update { it.copy(openedPdf = OpenedPdfState(file, entry.fileName, "application/pdf")) }
            }
            entry.mimeType.startsWith("image/", ignoreCase = true) ||
                lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp") -> {
                viewModelScope.launch {
                    val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                    _uiState.update {
                        it.copy(openedImage = OpenedImageState(entry.fileName, entry.fileName, bytes, entry.mimeType))
                    }
                }
            }
            else -> {
                if (!openFileExternally(file, entry.mimeType)) {
                    _uiState.update { it.copy(snackbarMessage = "Nenhum aplicativo encontrado para abrir ${entry.fileName}.") }
                }
            }
        }
    }

    fun shareOfflineDownload(entry: OfflineDownloadedEntry) {
        val file = File(entry.localPath)
        if (!file.exists()) return
        SigaaExportUtils.shareFile(
            context = getApplication(),
            file = file,
            mimeType = entry.mimeType.ifBlank { "*/*" },
            chooserTitle = "Compartilhar ${entry.fileName}",
        )
    }

    fun deleteOfflineDownload(id: String) {
        viewModelScope.launch {
            val next = withContext(Dispatchers.IO) { offlineDownloadsRepo.deleteEntry(id) }
            _uiState.update { it.copy(offlineDownloads = next, snackbarMessage = "Arquivo removido do modo offline.") }
        }
    }

    fun clearAllOfflineDownloads() {
        viewModelScope.launch {
            val next = withContext(Dispatchers.IO) { offlineDownloadsRepo.clearAll() }
            _uiState.update { it.copy(offlineDownloads = next, snackbarMessage = "Todos os materiais offline foram limpos.") }
        }
    }

    // --- Envio de tarefa com múltiplas fotos convertidas em PDF (#12) ---

    fun submitTaskWithImagesPdf(
        taskId: String,
        comment: String,
        imageUris: List<Uri>,
        pdfFileName: String = "entrega_fotos_sigaa.pdf",
    ) {
        val detail = _uiState.value.activeCourseDetail ?: return
        if (imageUris.isEmpty()) {
            _uiState.update { it.copy(snackbarMessage = "Adicione ao menos uma foto para gerar o PDF.") }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(activeCourseDetail = it.activeCourseDetail?.copy(isSubmittingTask = true, error = null))
            }
            runCatching {
                val pdfBytes = withContext(Dispatchers.IO) {
                    SigaaExportUtils.combineImagesToPdfBytes(getApplication(), imageUris)
                }
                val safeName = if (pdfFileName.endsWith(".pdf", ignoreCase = true)) pdfFileName else "$pdfFileName.pdf"
                sdk.submitTask(
                    frontEndIdTurma = detail.course.frontEndIdTurma,
                    taskId = taskId,
                    commentText = comment,
                    fileName = safeName,
                    fileBytes = pdfBytes,
                    mimeType = "application/pdf",
                )
            }.onSuccess { result ->
                _uiState.update {
                    it.copy(
                        activeCourseDetail = it.activeCourseDetail?.copy(
                            isSubmittingTask = false,
                            actionStatusMessage = result.message,
                        ),
                        snackbarMessage = result.message,
                    )
                }
                if (result.success) {
                    selectCourseSection(CourseSection.ATIVIDADES, forceRefresh = true)
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        activeCourseDetail = it.activeCourseDetail?.copy(isSubmittingTask = false),
                        snackbarMessage = "Erro ao gerar/enviar PDF de fotos: ${err.message}",
                    )
                }
            }
        }
    }

    // --- v4.4.0: Personalização da Tela Inicial, Armazenamento, Monitor SIGAA/RU, Backup & Share ---

    fun setHomeShowIntegralization(show: Boolean) {
        prefs.homeShowIntegralization = show
        _uiState.update { it.copy(homeShowIntegralization = show) }
    }

    fun setHomeShowClassNow(show: Boolean) {
        prefs.homeShowClassNow = show
        _uiState.update { it.copy(homeShowClassNow = show) }
    }

    fun setHomeShowScheduleCard(show: Boolean) {
        prefs.homeShowScheduleCard = show
        _uiState.update { it.copy(homeShowScheduleCard = show) }
    }

    fun setHomeShowHighlightsCard(show: Boolean) {
        prefs.homeShowHighlightsCard = show
        _uiState.update { it.copy(homeShowHighlightsCard = show) }
    }

    fun setAdaptiveSyncEnabled(enabled: Boolean) {
        prefs.adaptiveSyncEnabled = enabled
        _uiState.update { it.copy(adaptiveSyncEnabled = enabled) }
        if (_uiState.value.notificationsEnabled) {
            SigaaSyncScheduler.schedulePeriodic(getApplication(), prefs.syncIntervalMinutes)
        }
    }

    fun refreshStorageUsage() {
        viewModelScope.launch {
            val summary = withContext(Dispatchers.IO) {
                StorageUsageSummary(
                    offlinePdfsBytes = offlineDownloadsRepo.totalSizeBytes() + officialDocsCache.totalSizeBytes(),
                    avatarsBytes = diskAvatarCache.totalSizeBytes(),
                    cacheJsonBytes = offlineCache.sizeBytes(),
                )
            }
            _uiState.update { it.copy(storageUsage = summary) }
        }
    }

    fun clearOfflinePdfsOnly() {
        viewModelScope.launch {
            val next = withContext(Dispatchers.IO) {
                officialDocsCache.clear()
                offlineDownloadsRepo.clearAll()
            }
            _uiState.update {
                it.copy(
                    offlineDownloads = next,
                    cachedOfficialDocs = emptyMap(),
                    snackbarMessage = "PDFs oficiais e materiais offline limpos.",
                )
            }
            refreshStorageUsage()
        }
    }

    fun clearAvatarCacheOnly() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { diskAvatarCache.clear() }
            imageCache.clear()
            _uiState.update { it.copy(photoReloadNonce = it.photoReloadNonce + 1, snackbarMessage = "Cache de fotos/avatares limpo.") }
            refreshStorageUsage()
        }
    }

    fun clearJsonCacheOnly() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { offlineCache.clear() }
            _uiState.update { it.copy(snackbarMessage = "Cache de dados (JSON) limpo. Seus PDFs salvos foram preservados.") }
            refreshStorageUsage()
        }
    }

    private fun hasActiveInternet(): Boolean {
        val cm = getApplication<Application>().getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
            as? android.net.ConnectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun checkServicesHealth() {
        viewModelScope.launch {
            val connected = hasActiveInternet()
            _uiState.update {
                it.copy(
                    serviceHealth = it.serviceHealth.copy(
                        isChecking = true,
                        hasDeviceInternet = connected,
                    )
                )
            }
            if (!connected) {
                _uiState.update {
                    it.copy(
                        serviceHealth = ServiceHealthStatus(
                            isChecking = false,
                            hasDeviceInternet = false,
                            sigaaOnline = false,
                            ruOnline = false,
                            checkedAtMillis = System.currentTimeMillis(),
                        ),
                    )
                }
                return@launch
            }
            val (sigaaOk, sigaaMs) = sdk.pingServiceStatus("https://sigaa.unir.br/sigaa/verTelaLogin.do")
            val (ruOk, ruMs) = sdk.pingServiceStatus("https://ru.unir.br/")
            _uiState.update {
                it.copy(
                    isServerSlowOrDown = !sigaaOk || sigaaMs > 6000L,
                    serviceHealth = ServiceHealthStatus(
                        isChecking = false,
                        hasDeviceInternet = true,
                        sigaaOnline = sigaaOk,
                        sigaaLatencyMs = sigaaMs,
                        ruOnline = ruOk,
                        ruLatencyMs = ruMs,
                        checkedAtMillis = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    fun exportPreferencesBackup(targetUri: Uri) {
        viewModelScope.launch {
            runCatching {
                val jsonText = prefs.exportNonSecretPreferencesJson()
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(targetUri)?.use { os ->
                        os.write(jsonText.toByteArray(Charsets.UTF_8))
                    } ?: error("Não foi possível gravar no destino selecionado.")
                }
            }.onSuccess {
                _uiState.update { it.copy(snackbarMessage = "Backup das preferências exportado com sucesso!") }
            }.onFailure { err ->
                _uiState.update { it.copy(snackbarMessage = "Erro ao exportar preferências: ${err.message}") }
            }
        }
    }

    fun importPreferencesBackup(sourceUri: Uri) {
        viewModelScope.launch {
            runCatching {
                val text = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(sourceUri)?.bufferedReader()?.use { it.readText() }
                        ?: error("Arquivo vazio.")
                }
                val ok = prefs.importNonSecretPreferencesJson(text)
                if (!ok) error("Formato de backup inválido.")
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        useDynamicColor = prefs.useDynamicColor,
                        sigaaThemeId = prefs.sigaaThemeId,
                        themeMode = prefs.themeMode,
                        notificationsEnabled = prefs.notificationsEnabled,
                        syncIntervalMinutes = prefs.syncIntervalMinutes,
                        notifyTasks = prefs.notifyTasks,
                        notifyGrades = prefs.notifyGrades,
                        notifyNewsAndFiles = prefs.notifyNewsAndFiles,
                        notifyNextClass = prefs.notifyNextClass,
                        notifyMessages = prefs.notifyMessages,
                        deadlineLeadHours = prefs.deadlineLeadHours,
                        quietHoursEnabled = prefs.quietHoursEnabled,
                        quietStartHour = prefs.quietStartHour,
                        quietEndHour = prefs.quietEndHour,
                        syncOnlyOnWifi = prefs.syncOnlyOnWifi,
                        syncRespectBatterySaver = prefs.syncRespectBatterySaver,
                        adaptiveSyncEnabled = prefs.adaptiveSyncEnabled,
                        homeShowIntegralization = prefs.homeShowIntegralization,
                        homeShowClassNow = prefs.homeShowClassNow,
                        homeShowScheduleCard = prefs.homeShowScheduleCard,
                        homeShowHighlightsCard = prefs.homeShowHighlightsCard,
                        complementaryGoalHours = prefs.complementaryGoalHours,
                        snackbarMessage = "Preferências restauradas com sucesso!",
                    )
                }
                AppIconManager.applyForTheme(getApplication(), prefs.sigaaThemeId, prefs.useDynamicColor)
                SigaaTodayWidgetProvider.refreshAll(getApplication())
            }.onFailure { err ->
                _uiState.update { it.copy(snackbarMessage = "Erro ao importar backup: ${err.message}") }
            }
        }
    }

    fun handleIncomingSharedUri(uri: Uri, mimeType: String?) {
        viewModelScope.launch {
            val (name, _, resolvedMime) = withContext(Dispatchers.IO) { readUriFile(uri) }
            _uiState.update {
                it.copy(
                    incomingSharedFile = IncomingSharedFile(
                        uriString = uri.toString(),
                        displayName = name ?: "arquivo_compartilhado",
                        mimeType = mimeType?.takeIf { m -> m.isNotBlank() } ?: resolvedMime,
                    )
                )
            }
        }
    }

    fun dismissIncomingSharedFile() {
        _uiState.update { it.copy(incomingSharedFile = null) }
    }

    fun submitSharedFileAsComplementary(typeId: String, description: String) {
        val shared = _uiState.value.incomingSharedFile ?: return
        val uri = Uri.parse(shared.uriString)
        _uiState.update { it.copy(incomingSharedFile = null) }
        registerComplementaryActivity(typeId, description, uri)
    }

    fun submitSharedFileToCourseTask(course: CourseSummary, taskId: String, comment: String) {
        val shared = _uiState.value.incomingSharedFile ?: return
        val uri = Uri.parse(shared.uriString)
        _uiState.update { it.copy(incomingSharedFile = null) }
        viewModelScope.launch {
            _uiState.update { it.copy(snackbarMessage = "Enviando ${shared.displayName} para ${course.code}...") }
            runCatching {
                val (fileName, bytes, mime) = readUriFile(uri)
                if (bytes == null || bytes.isEmpty()) error("Não foi possível ler o arquivo compartilhado.")
                sdk.submitTask(
                    frontEndIdTurma = course.frontEndIdTurma,
                    taskId = taskId,
                    commentText = comment,
                    fileName = fileName ?: shared.displayName,
                    fileBytes = bytes,
                    mimeType = mime,
                )
            }.onSuccess { result ->
                _uiState.update { it.copy(snackbarMessage = result.message) }
            }.onFailure { err ->
                _uiState.update { it.copy(snackbarMessage = "Erro ao enviar tarefa: ${err.message}") }
            }
        }
    }

    suspend fun loadTasksForSharedPicker(course: CourseSummary): List<CourseTask> {
        return runCatching { sdk.getCourseTasks(course.frontEndIdTurma) }.getOrDefault(emptyList())
    }
}

