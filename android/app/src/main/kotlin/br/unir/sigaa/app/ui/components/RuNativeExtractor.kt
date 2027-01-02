package br.unir.sigaa.app.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.json.JSONObject
import java.util.Locale

@Serializable
data class RuMealCategory(
    val name: String,
    val dishes: List<String>,
)

@Serializable
data class RuMealBlock(
    val mealName: String,
    val categories: List<RuMealCategory>,
)

@Serializable
data class RuMenuDay(
    val dayLabel: String,
    val dateRef: String = "",
    val meals: List<RuMealBlock> = emptyList(),
)

@Serializable
data class RuWeeklyMenu(
    val title: String = "",
    val dateRange: String = "",
    val notes: String = "",
    val days: List<RuMenuDay> = emptyList(),
) {
    val hasContent: Boolean
        get() = days.any { d -> d.meals.any { m -> m.categories.isNotEmpty() } }
}

private val ruMenuCacheJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

fun encodeRuWeeklyMenuJson(menu: RuWeeklyMenu): String =
    runCatching { ruMenuCacheJson.encodeToString(menu) }.getOrDefault("")

fun decodeRuWeeklyMenuJson(raw: String): RuWeeklyMenu? {
    if (raw.isBlank()) return null
    return runCatching { ruMenuCacheJson.decodeFromString<RuWeeklyMenu>(raw) }.getOrNull()?.takeIf { it.hasContent }
}

data class RuMenuSection(
    val title: String,
    val items: List<String>,
)

data class RuExtractedData(
    val studentName: String = "",
    val studentMeta: String = "",
    val qrImageBytes: ByteArray? = null,
    val qrSourceUrl: String = "",
    val qrFallbackText: String = "",
    val weeklyMenu: RuWeeklyMenu? = null,
    val menuSections: List<RuMenuSection> = emptyList(),
    val menuImages: List<ByteArray> = emptyList(),
    val menuPdfUrl: String = "",
    val extraNotices: List<String> = emptyList(),
    val isLoggedIn: Boolean = false,
    val isExtracting: Boolean = true,
    val isExtractingMenu: Boolean = true,
    val statusText: String = "Conectando em ru.unir.br/#/gera...",
    val menuStatusText: String = "Carregando cardápio de ru.unir.br/#/cardapio...",
    val errorMessage: String? = null,
    val menuErrorMessage: String? = null,
) {
    val hasUsefulData: Boolean
        get() = qrImageBytes != null || hasMenuContent || studentName.isNotBlank()

    val hasMenuContent: Boolean
        get() = (weeklyMenu?.hasContent == true) ||
            menuSections.isNotEmpty() ||
            menuImages.isNotEmpty() ||
            menuPdfUrl.isNotBlank()
}

/**
 * Extrator nativo invisível em viewport completo para o portal do RU UNIR:
 * - WebView 1 (`https://ru.unir.br/#/gera`): faz auto-login SIGAA e extrai a Carteirinha QR Code.
 * - WebView 2 (`https://ru.unir.br/#/cardapio`): intercepta a API JSON oficial do cardápio
 *   (parseada nativamente em Kotlin via [parseRuWeeklyMenuJson] com todos os dias, refeições,
 *   categorias e pratos), expande os acordeões do DOM como fallback e captura imagens/PDFs.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun RuNativeDataExtractor(
    sigaaUsername: String,
    sigaaPassword: String,
    sessionCookieHeader: String,
    reloadNonce: Int,
    menuReloadNonce: Int = 0,
    modifier: Modifier = Modifier.fillMaxSize(),
    onDataUpdated: (RuExtractedData) -> Unit,
) {
    val qrHandler = remember { Handler(Looper.getMainLooper()) }
    val menuHandler = remember { Handler(Looper.getMainLooper()) }
    var currentData by remember { mutableStateOf(RuExtractedData()) }

    var qrLoginAttempts by remember(reloadNonce) { mutableIntStateOf(0) }
    var navigatedToGeraAfterLogin by remember(reloadNonce) { mutableStateOf(false) }
    var qrWebViewRef by remember { mutableStateOf<WebView?>(null) }

    var menuLoginAttempts by remember(menuReloadNonce, reloadNonce) { mutableIntStateOf(0) }
    var navigatedToMenuAfterLogin by remember(menuReloadNonce, reloadNonce) { mutableStateOf(false) }
    var menuWebViewRef by remember { mutableStateOf<WebView?>(null) }

    val latestCallback by rememberUpdatedState(onDataUpdated)

    fun publish(transform: (RuExtractedData) -> RuExtractedData) {
        qrHandler.post {
            val updated = transform(currentData)
            currentData = updated
            latestCallback(updated)
        }
    }

    LaunchedEffect(reloadNonce) {
        if (reloadNonce > 0) {
            qrHandler.removeCallbacksAndMessages(null)
            publish { prev ->
                prev.copy(
                    qrImageBytes = null,
                    isExtracting = true,
                    statusText = "Reconectando em ru.unir.br/#/gera...",
                    errorMessage = null,
                )
            }
            qrWebViewRef?.loadUrl(RU_QR_URL)
        }
    }

    LaunchedEffect(menuReloadNonce) {
        if (menuReloadNonce > 0) {
            menuHandler.removeCallbacksAndMessages(null)
            publish { prev ->
                prev.copy(
                    weeklyMenu = null,
                    menuSections = emptyList(),
                    menuImages = emptyList(),
                    menuPdfUrl = "",
                    isExtractingMenu = true,
                    menuStatusText = "Atualizando cardápio de ru.unir.br/#/cardapio...",
                    menuErrorMessage = null,
                )
            }
            menuWebViewRef?.loadUrl(RU_MENU_URL)
        }
    }

    Box(modifier = modifier.clipToBounds()) {
        // 1) WebView dedicado à Carteirinha QR Code (https://ru.unir.br/#/gera)
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                seedRuCookies(sessionCookieHeader)
                createConfiguredRuWebView(ctx).apply {
                    val bridge = object {
                        @JavascriptInterface
                        fun onExtracted(jsonPayload: String) {
                            runCatching {
                                val obj = JSONObject(jsonPayload)
                                val isLoginPage = obj.optBoolean("isLoginPage", false)
                                val currentHash = obj.optString("currentHash", "").trim()
                                val name = obj.optString("studentName", "").trim()
                                val meta = obj.optString("studentMeta", "").trim()
                                val qrDataUrl = obj.optString("qrDataUrl", "").trim()
                                val qrUrl = obj.optString("qrSourceUrl", "").trim()
                                val qrCodeText = obj.optString("qrFallbackText", "").trim()
                                val pageError = obj.optString("pageError", "").trim()

                                val decodedQr = decodeDataUrlToBytes(qrDataUrl)?.takeIf { isLikelyRealQrCodeBitmap(it) }

                                if (isLoginPage && qrLoginAttempts < 2 && sigaaUsername.isNotBlank() && sigaaPassword.isNotBlank()) {
                                    qrLoginAttempts++
                                    qrHandler.post {
                                        this@apply.evaluateJavascript(
                                            buildSpaAutoLoginJs(sigaaUsername, sigaaPassword),
                                            null,
                                        )
                                    }
                                }

                                val effectiveQr = decodedQr ?: currentData.qrImageBytes
                                if (!isLoginPage &&
                                    effectiveQr == null &&
                                    !currentHash.contains("gera", ignoreCase = true) &&
                                    !navigatedToGeraAfterLogin
                                ) {
                                    navigatedToGeraAfterLogin = true
                                    qrHandler.post {
                                        this@apply.evaluateJavascript("window.location.hash = '#/gera';", null)
                                    }
                                }

                                publish { prev ->
                                    val mergedQr = decodedQr ?: prev.qrImageBytes
                                    val mergedName = name.ifBlank { prev.studentName }
                                    val mergedMeta = meta.ifBlank { prev.studentMeta }
                                    val loggedIn = !isLoginPage || mergedQr != null || prev.hasMenuContent
                                    val stillWaitingQr = loggedIn && mergedQr == null && pageError.isBlank()
                                    prev.copy(
                                        studentName = mergedName,
                                        studentMeta = mergedMeta,
                                        qrImageBytes = mergedQr,
                                        qrSourceUrl = qrUrl.ifBlank { prev.qrSourceUrl },
                                        qrFallbackText = qrCodeText.ifBlank { prev.qrFallbackText },
                                        isLoggedIn = loggedIn,
                                        isExtracting = isLoginPage || stillWaitingQr,
                                        statusText = when {
                                            pageError.isNotBlank() -> pageError
                                            isLoginPage -> "Autenticando no RU UNIR com seu login SIGAA..."
                                            mergedQr != null -> "Carteirinha QR sincronizada!"
                                            currentHash.contains("gera", ignoreCase = true) -> "Gerando QR Code em ru.unir.br/#/gera..."
                                            else -> "Navegando para ru.unir.br/#/gera..."
                                        },
                                        errorMessage = pageError.takeIf { it.isNotBlank() },
                                    )
                                }
                            }
                        }
                    }

                    addJavascriptInterface(bridge, "SigaaRuBridge")

                    fun scheduleQrPolling(wv: WebView) {
                        qrHandler.removeCallbacksAndMessages(null)
                        val delays = listOf(700L, 1600L, 3000L, 5000L, 7500L, 10500L, 14000L, 18000L)
                        delays.forEachIndexed { idx, delayMs ->
                            qrHandler.postDelayed({
                                if (currentData.qrImageBytes != null) return@postDelayed
                                runCatching {
                                    wv.evaluateJavascript(EXTRACT_RU_QR_JS, null)
                                    if (idx == delays.lastIndex && currentData.qrImageBytes == null) {
                                        publish { prev ->
                                            if (prev.qrImageBytes == null) {
                                                prev.copy(
                                                    isExtracting = false,
                                                    statusText = "Não foi possível obter o QR Code automaticamente.",
                                                )
                                            } else prev
                                        }
                                    }
                                }
                            }, delayMs)
                        }
                    }

                    var mainFrameHadError = false
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val u = request?.url ?: return true
                            val host = u.host?.lowercase().orEmpty()
                            val allowed = u.scheme.equals("https", ignoreCase = true) &&
                                (host == "ru.unir.br" || host == "sigaa.unir.br")
                            return !allowed
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            if (url != null && url.startsWith("https://ru.unir.br", ignoreCase = true)) {
                                mainFrameHadError = false
                                view?.evaluateJavascript(HOOK_NETWORK_JS, null)
                            }
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?,
                        ) {
                            if (request?.isForMainFrame == true) {
                                mainFrameHadError = true
                                qrHandler.removeCallbacksAndMessages(null)
                                publish {
                                    it.copy(
                                        isExtracting = false,
                                        errorMessage = "Sem conexão com ru.unir.br (${error?.description ?: "offline"}). Exibindo cache offline se disponível.",
                                    )
                                }
                            }
                        }

                        override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                            val wv = view ?: return
                            if (mainFrameHadError || loadedUrl.isNullOrBlank() || !loadedUrl.startsWith("https://ru.unir.br", ignoreCase = true)) {
                                qrHandler.removeCallbacksAndMessages(null)
                                return
                            }
                            wv.evaluateJavascript(HOOK_NETWORK_JS, null)
                            scheduleQrPolling(wv)
                        }
                    }

                    qrWebViewRef = this
                    loadUrl(RU_QR_URL)
                }
            },
            onRelease = { wv ->
                qrHandler.removeCallbacksAndMessages(null)
                wv.stopLoading()
                wv.destroy()
            },
        )

        // 2) WebView dedicado exclusivamente ao Cardápio (https://ru.unir.br/#/cardapio)
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                seedRuCookies(sessionCookieHeader)
                createConfiguredRuWebView(ctx).apply {
                    val menuBridge = object {
                        @JavascriptInterface
                        fun onRawMenuApiJson(url: String, rawBody: String) {
                            val parsed = parseRuWeeklyMenuJson(rawBody) ?: return
                            if (!parsed.hasContent) return
                            publish { prev ->
                                prev.copy(
                                    weeklyMenu = parsed,
                                    isExtractingMenu = false,
                                    menuStatusText = "Cardápio sincronizado de ru.unir.br/#/cardapio!",
                                    menuErrorMessage = null,
                                )
                            }
                        }

                        @JavascriptInterface
                        fun onMenuExtracted(jsonPayload: String) {
                            runCatching {
                                val obj = JSONObject(jsonPayload)
                                val isLoginPage = obj.optBoolean("isLoginPage", false)
                                val currentHash = obj.optString("currentHash", "").trim()
                                val pdfUrl = obj.optString("menuPdfUrl", "").trim()
                                val pageError = obj.optString("pageError", "").trim()

                                // 1) Tenta parsear qualquer payload bruto da API interceptado
                                var parsedWeekly: RuWeeklyMenu? = null
                                val apiBodies = obj.optJSONArray("rawApiBodies")
                                if (apiBodies != null) {
                                    for (i in 0 until apiBodies.length()) {
                                        val body = apiBodies.optString(i, "")
                                        val candidate = parseRuWeeklyMenuJson(body)
                                        if (candidate != null && candidate.hasContent) {
                                            parsedWeekly = candidate
                                            break
                                        }
                                    }
                                }

                                // 2) Tenta parsear estrutura de dias extraída diretamente do DOM (acordeões expandidos)
                                if (parsedWeekly == null) {
                                    val domWeeklyObj = obj.optJSONObject("domWeeklyMenu")
                                    if (domWeeklyObj != null) {
                                        val candidate = parseDomWeeklyMenu(domWeeklyObj)
                                        if (candidate != null && candidate.hasContent) {
                                            parsedWeekly = candidate
                                        }
                                    }
                                }

                                // 3) Fallback de seções genéricas
                                val sections = mutableListOf<RuMenuSection>()
                                val menuArr = obj.optJSONArray("menuSections")
                                if (menuArr != null) {
                                    for (i in 0 until menuArr.length()) {
                                        val secObj = menuArr.optJSONObject(i) ?: continue
                                        val secTitle = secObj.optString("title", "").trim()
                                        val itemsArr = secObj.optJSONArray("items")
                                        val items = mutableListOf<String>()
                                        if (itemsArr != null) {
                                            for (j in 0 until itemsArr.length()) {
                                                val line = itemsArr.optString(j, "").trim()
                                                if (line.isNotBlank()) items.add(line)
                                            }
                                        }
                                        if (secTitle.isNotBlank() && items.isNotEmpty()) {
                                            sections.add(RuMenuSection(secTitle, items.distinct()))
                                        }
                                    }
                                }

                                val images = mutableListOf<ByteArray>()
                                val imgsArr = obj.optJSONArray("menuImageDataUrls")
                                if (imgsArr != null) {
                                    for (i in 0 until imgsArr.length()) {
                                        val dataUrl = imgsArr.optString(i, "").trim()
                                        decodeDataUrlToBytes(dataUrl)?.let { images.add(it) }
                                    }
                                }

                                if (isLoginPage && menuLoginAttempts < 2 && sigaaUsername.isNotBlank() && sigaaPassword.isNotBlank()) {
                                    menuLoginAttempts++
                                    menuHandler.post {
                                        this@apply.evaluateJavascript(
                                            buildSpaAutoLoginJs(sigaaUsername, sigaaPassword),
                                            null,
                                        )
                                    }
                                }

                                if (!isLoginPage &&
                                    !currentHash.contains("cardapio", ignoreCase = true) &&
                                    !navigatedToMenuAfterLogin
                                ) {
                                    navigatedToMenuAfterLogin = true
                                    menuHandler.post {
                                        this@apply.evaluateJavascript("window.location.hash = '#/cardapio';", null)
                                    }
                                }

                                publish { prev ->
                                    val mergedWeekly = parsedWeekly ?: prev.weeklyMenu
                                    val mergedSections = if (sections.isNotEmpty()) sections else prev.menuSections
                                    val mergedImages = if (images.isNotEmpty()) images else prev.menuImages
                                    val mergedPdf = pdfUrl.ifBlank { prev.menuPdfUrl }
                                    val hasStructured = mergedWeekly?.hasContent == true
                                    val hasAny = hasStructured || mergedSections.isNotEmpty() || mergedImages.isNotEmpty() || mergedPdf.isNotBlank()
                                    prev.copy(
                                        weeklyMenu = mergedWeekly,
                                        menuSections = mergedSections,
                                        menuImages = mergedImages,
                                        menuPdfUrl = mergedPdf,
                                        isExtractingMenu = !hasAny && pageError.isBlank(),
                                        menuStatusText = when {
                                            pageError.isNotBlank() -> pageError
                                            isLoginPage -> "Autenticando para abrir o cardápio do RU..."
                                            hasAny -> "Cardápio sincronizado de ru.unir.br/#/cardapio!"
                                            else -> "Carregando cardápio de ru.unir.br/#/cardapio..."
                                        },
                                        menuErrorMessage = pageError.takeIf { it.isNotBlank() && !hasAny },
                                    )
                                }
                            }
                        }
                    }

                    addJavascriptInterface(menuBridge, "SigaaRuMenuBridge")

                    fun scheduleMenuPolling(wv: WebView) {
                        menuHandler.removeCallbacksAndMessages(null)
                        val delays = listOf(800L, 1800L, 3200L, 5000L, 7500L, 10500L, 14000L, 18000L)
                        delays.forEachIndexed { idx, delayMs ->
                            menuHandler.postDelayed({
                                if (currentData.weeklyMenu?.hasContent == true) return@postDelayed
                                runCatching {
                                    wv.evaluateJavascript(EXTRACT_RU_MENU_JS, null)
                                    if (idx == delays.lastIndex && !currentData.hasMenuContent) {
                                        publish { prev ->
                                            if (!prev.hasMenuContent) {
                                                prev.copy(
                                                    isExtractingMenu = false,
                                                    menuStatusText = "Nenhum cardápio publicado em ru.unir.br/#/cardapio no momento.",
                                                )
                                            } else prev
                                        }
                                    }
                                }
                            }, delayMs)
                        }
                    }

                    var menuMainFrameHadError = false
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val u = request?.url ?: return true
                            val host = u.host?.lowercase().orEmpty()
                            val allowed = u.scheme.equals("https", ignoreCase = true) &&
                                (host == "ru.unir.br" || host == "sigaa.unir.br")
                            return !allowed
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            if (url != null && url.startsWith("https://ru.unir.br", ignoreCase = true)) {
                                menuMainFrameHadError = false
                                view?.evaluateJavascript(HOOK_NETWORK_JS, null)
                            }
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?,
                        ) {
                            if (request?.isForMainFrame == true) {
                                menuMainFrameHadError = true
                                menuHandler.removeCallbacksAndMessages(null)
                                publish {
                                    it.copy(
                                        isExtractingMenu = false,
                                        menuErrorMessage = "Não foi possível carregar ru.unir.br/#/cardapio (${error?.description ?: "sem resposta"}).",
                                    )
                                }
                            }
                        }

                        override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                            val wv = view ?: return
                            if (menuMainFrameHadError || loadedUrl.isNullOrBlank() || !loadedUrl.startsWith("https://ru.unir.br", ignoreCase = true)) {
                                menuHandler.removeCallbacksAndMessages(null)
                                return
                            }
                            wv.evaluateJavascript(HOOK_NETWORK_JS, null)
                            scheduleMenuPolling(wv)
                        }
                    }

                    menuWebViewRef = this
                    loadUrl(RU_MENU_URL)
                }
            },
            onRelease = { wv ->
                menuHandler.removeCallbacksAndMessages(null)
                wv.stopLoading()
                wv.destroy()
            },
        )
    }
}

private const val RU_QR_URL = "https://ru.unir.br/#/gera"
private const val RU_MENU_URL = "https://ru.unir.br/#/cardapio"

private fun seedRuCookies(sessionCookieHeader: String) {
    val cm = CookieManager.getInstance()
    cm.setAcceptCookie(true)
    if (sessionCookieHeader.isNotBlank()) {
        sessionCookieHeader.split(";").forEach { part ->
            val trimmed = part.trim()
            if (trimmed.isNotBlank()) {
                cm.setCookie("https://ru.unir.br", "$trimmed; Path=/; Secure")
                cm.setCookie("https://sigaa.unir.br", "$trimmed; Path=/; Secure")
            }
        }
        cm.flush()
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createConfiguredRuWebView(ctx: android.content.Context): WebView {
    return WebView(ctx).apply {
        setBackgroundColor(AndroidColor.TRANSPARENT)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.loadsImagesAutomatically = true
        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.userAgentString =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
    }
}

fun decodeDataUrlToBytes(dataUrl: String): ByteArray? {
    if (dataUrl.isBlank() || !dataUrl.startsWith("data:image", ignoreCase = true)) return null
    val base64Part = dataUrl.substringAfter("base64,", "")
    if (base64Part.length < 40) return null
    return runCatching { Base64.decode(base64Part, Base64.DEFAULT) }.getOrNull()?.takeIf { it.size > 64 }
}

/**
 * Valida se um conjunto de bytes corresponde a um QR Code real (quadrado, >= 96px,
 * predominância acromática preto/branco com módulos escuros e claros), bloqueando
 * ícones coloridos como o robô verde de erro offline do Android WebView.
 */
fun isLikelyRealQrCodeBitmap(bytes: ByteArray?): Boolean {
    if (bytes == null || bytes.size < 256) return false
    return runCatching {
        val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching false
        try {
            val w = bmp.width
            val h = bmp.height
            if (w < 96 || h < 96) return@runCatching false
            val ratio = w.toFloat() / h.toFloat()
            if (ratio !in 0.75f..1.33f) return@runCatching false

            val steps = 24
            var total = 0
            var achromatic = 0
            var dark = 0
            var light = 0
            for (yi in 1 until steps) {
                val y = (h * yi) / steps
                for (xi in 1 until steps) {
                    val x = (w * xi) / steps
                    val px = bmp.getPixel(x, y)
                    val a = AndroidColor.alpha(px)
                    val r = AndroidColor.red(px)
                    val g = AndroidColor.green(px)
                    val b = AndroidColor.blue(px)
                    total++
                    if (a < 40) {
                        // Transparent background treated as light & achromatic
                        achromatic++
                        light++
                    } else {
                        val maxC = maxOf(r, g, b)
                        val minC = minOf(r, g, b)
                        if (maxC - minC <= 38) achromatic++
                        val luma = (0.299 * r + 0.587 * g + 0.114 * b)
                        if (luma < 95) dark++
                        if (luma > 175) light++
                    }
                }
            }
            if (total == 0) return@runCatching false
            val achromaticRatio = achromatic.toFloat() / total
            val darkRatio = dark.toFloat() / total
            val lightRatio = light.toFloat() / total
            achromaticRatio >= 0.85f && darkRatio >= 0.06f && lightRatio >= 0.15f
        } finally {
            bmp.recycle()
        }
    }.getOrDefault(false)
}

fun isValidCachedQrDataUrl(dataUrl: String): Boolean {
    val bytes = decodeDataUrlToBytes(dataUrl) ?: return false
    return isLikelyRealQrCodeBitmap(bytes)
}

fun decodeValidQrDataUrlBitmap(dataUrl: String): Bitmap? {
    val bytes = decodeDataUrlToBytes(dataUrl) ?: return null
    if (!isLikelyRealQrCodeBitmap(bytes)) return null
    return runCatching { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
}

// ============================================================================
// PARSER NATIVO EM KOTLIN PARA O JSON DA API OFICIAL DE https://ru.unir.br/#/cardapio
// ============================================================================

private fun formatIsoDateBr(raw: String): String {
    val match = Regex("""^(\d{4})-(\d{2})-(\d{2})""").find(raw.trim()) ?: return raw.trim()
    return "${match.groupValues[3]}/${match.groupValues[2]}/${match.groupValues[1]}"
}

private fun normalizeMealName(raw: String): String {
    val cleaned = raw.trim()
    return when (cleaned.uppercase(Locale.ROOT).replace("Ç", "C").replace("Ã", "A").replace("É", "E").replace("Ê", "E")) {
        "ALMOCO", "ALMOÇO" -> "Almoço"
        "JANTAR", "JANTA" -> "Jantar"
        "DESJEJUM", "CAFE", "CAFE_DA_MANHA", "CAFE DA MANHA" -> "Desjejum"
        "LANCHE", "CEIA" -> "Lanche"
        else -> cleaned.lowercase(Locale.forLanguageTag("pt-BR"))
            .replace("_", " ")
            .split(" ")
            .filter { it.isNotBlank() }
            .joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Locale.forLanguageTag("pt-BR")) } }
            .ifBlank { "Refeição" }
    }
}

private fun prettyCategoryName(raw: String): String {
    val key = raw.trim()
    val norm = key.lowercase(Locale.ROOT)
        .replace("ç", "c").replace("ã", "a").replace("á", "a")
        .replace("é", "e").replace("í", "i").replace("ó", "o")
        .replace("ú", "u").replace(Regex("[^a-z0-9_]"), "")
    return when (norm) {
        "acompanhamento", "acompanhamentos" -> "Acompanhamento"
        "proteina", "prato_principal", "pratoprincipal", "principal" -> "Proteína"
        "proteina_vegetariana", "proteinavegetariana", "opcao_vegetariana", "vegetariano", "vegetariana", "vegano" -> "Proteína Vegetariana"
        "guarnicao", "guarnicoes" -> "Guarnição"
        "salada", "saladas" -> "Salada"
        "suco", "bebida", "bebidas" -> "Suco"
        "sobremesa", "sobremesas" -> "Sobremesa"
        "cafe_com_leite", "cafecomleite", "cafe_c_leite" -> "Café c/ Leite"
        else -> key.replace("_", " ").trim().replaceFirstChar { it.titlecase(Locale.forLanguageTag("pt-BR")) }
    }
}

private val MENU_META_KEYS = setOf(
    "id", "_id", "uuid", "ativo", "active", "status", "message", "msg", "success", "error",
    "created_at", "updated_at", "deleted_at", "createdat", "updatedat", "ordem", "order",
    "tipo", "refeicao", "tipo_refeicao", "tiporefeicao", "nome_refeicao", "nomerefeicao",
    "dia", "dia_label", "dialabel", "dia_semana", "diasemana", "data_ref", "dataref",
    "data", "data_inicio", "datainicio", "data_fim", "datafim", "titulo", "observacoes", "observacao",
    "cardapio_id", "dia_id", "refeicao_id", "categoria_id",
)

private val ruMenuJson = Json { ignoreUnknownKeys = true; isLenient = true }

private fun JsonObject.firstString(vararg keys: String): String {
    for (k in keys) {
        val direct = (this[k] as? JsonPrimitive)?.contentOrNull?.trim()
        if (!direct.isNullOrBlank() && direct != "null") return direct
    }
    val wanted = keys.map { it.lowercase(Locale.ROOT) }.toSet()
    for ((k, v) in this) {
        if (k.lowercase(Locale.ROOT) in wanted) {
            val s = (v as? JsonPrimitive)?.contentOrNull?.trim()
            if (!s.isNullOrBlank() && s != "null") return s
        }
    }
    return ""
}

private fun extractDishName(elem: JsonElement?): String {
    return when (elem) {
        is JsonPrimitive -> elem.contentOrNull?.trim().orEmpty()
        is JsonObject -> elem.firstString(
            "nome", "descricao", "prato", "item", "alimento", "titulo", "preparacao", "label", "texto", "value"
        )
        else -> ""
    }
}

private fun extractCategoryNameFromItem(obj: JsonObject): String {
    val direct = obj.firstString(
        "categoria", "categoria_nome", "categoriaNome", "categoria_label", "categoriaLabel",
        "grupo", "grupo_nome", "grupoNome", "tipo_prato", "tipoPrato", "tipo_item", "tipoItem",
        "classificacao", "secao", "subtitulo"
    )
    if (direct.isNotBlank()) return prettyCategoryName(direct)
    val subKeys = listOf("categoria", "grupo", "tipo_prato", "tipoPrato", "tipo")
    for (sk in subKeys) {
        val sub = obj[sk] as? JsonObject ?: continue
        val name = sub.firstString("nome", "label", "titulo", "descricao")
        if (name.isNotBlank()) return prettyCategoryName(name)
    }
    return ""
}

private fun parseMealBlockFromJson(mealObj: JsonObject, fallbackMealName: String = "Refeição"): RuMealBlock? {
    val rawMealName = mealObj.firstString(
        "tipo", "refeicao", "tipo_refeicao", "tipoRefeicao", "nome_refeicao", "nomeRefeicao", "nome", "titulo", "label"
    ).ifBlank { fallbackMealName }
    val mealName = normalizeMealName(rawMealName)

    val grouped = LinkedHashMap<String, MutableList<String>>()
    fun addDish(category: String, dish: String) {
        val cleanDish = dish.replace(Regex("""^\s*[-•*]\s*"""), "").trim()
        if (cleanDish.length < 2) return
        val cat = category.trim().ifBlank { "Cardápio" }
        val list = grouped.getOrPut(cat) { mutableListOf() }
        if (cleanDish !in list) list.add(cleanDish)
    }

    fun inspectArray(arr: JsonArray, inheritedCategory: String) {
        for (item in arr) {
            when (item) {
                is JsonPrimitive -> {
                    item.contentOrNull?.let { addDish(inheritedCategory, it) }
                }
                is JsonObject -> {
                    var foundSubArray = false
                    val groupTitle = item.firstString(
                        "categoria", "categoria_nome", "categoriaNome", "grupo", "nome", "titulo", "label"
                    )
                    for ((k, v) in item) {
                        if (v is JsonArray && v.isNotEmpty()) {
                            foundSubArray = true
                            val nextCat = groupTitle.takeIf { it.isNotBlank() }?.let(::prettyCategoryName)
                                ?: inheritedCategory.ifBlank { prettyCategoryName(k) }
                            inspectArray(v, nextCat)
                        }
                    }
                    if (!foundSubArray) {
                        val cat = extractCategoryNameFromItem(item).ifBlank { inheritedCategory }
                        val dish = extractDishName(item)
                        if (dish.isNotBlank()) {
                            addDish(cat, dish)
                        } else {
                            for ((fk, fv) in item) {
                                if (fk.lowercase(Locale.ROOT) in MENU_META_KEYS) continue
                                val str = (fv as? JsonPrimitive)?.contentOrNull?.trim()
                                if (!str.isNullOrBlank() && str != "null") {
                                    addDish(prettyCategoryName(fk), str)
                                }
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
    }

    fun inspectObject(obj: JsonObject, inheritedCategory: String, depth: Int) {
        if (depth > 8) return
        fun isWrapperKey(lk: String): Boolean =
            lk in setOf("itens", "items", "pratos", "categorias", "grupos", "preparacoes", "alimentos", "opcoes", "lista", "dados", "cardapio", "detalhes", "conteudo") ||
                lk.contains("iten") || lk.contains("item") || lk.contains("categ") || lk.contains("grup") || lk.contains("preparac")
        for ((k, v) in obj) {
            val lk = k.lowercase(Locale.ROOT)
            if (lk in MENU_META_KEYS) continue
            when (v) {
                is JsonArray -> {
                    val catForArray = if (isWrapperKey(lk)) inheritedCategory else prettyCategoryName(k)
                    inspectArray(v, catForArray)
                }
                is JsonObject -> {
                    val catForObj = if (isWrapperKey(lk)) inheritedCategory else prettyCategoryName(k)
                    inspectObject(v, catForObj, depth + 1)
                }
                is JsonPrimitive -> {
                    val str = v.contentOrNull?.trim()
                    if (!str.isNullOrBlank() && str != "null") {
                        val parts = str.split(Regex("""[\r\n;]+""")).map { it.trim() }.filter { it.length > 1 }
                        parts.forEach { p -> addDish(prettyCategoryName(k), p) }
                    }
                }
            }
        }
    }

    inspectObject(mealObj, "", 0)
    if (grouped.isEmpty()) return null
    return RuMealBlock(
        mealName = mealName,
        categories = grouped.map { (cat, dishes) -> RuMealCategory(cat, dishes) },
    )
}

private fun parseDayFromJson(dayObj: JsonObject): RuMenuDay? {
    val dayLabel = dayObj.firstString(
        "dia_label", "diaLabel", "dia_semana", "diaSemana", "dia", "nome_dia", "nomeDia", "label", "titulo"
    )
    if (dayLabel.isBlank()) return null
    val dateRef = dayObj.firstString("data_ref", "dataRef", "data").let {
        if (it.isNotBlank()) formatIsoDateBr(it) else ""
    }

    val meals = mutableListOf<RuMealBlock>()
    for ((k, v) in dayObj) {
        val lk = k.lowercase(Locale.ROOT)
        if (lk in MENU_META_KEYS) continue
        when (v) {
            is JsonArray -> {
                for (el in v) {
                    val mObj = el as? JsonObject ?: continue
                    parseMealBlockFromJson(mObj)?.let { meals.add(it) }
                }
            }
            is JsonObject -> {
                val mealHints = setOf("almoco", "almoço", "jantar", "desjejum", "cafe", "café", "lanche", "refeicoes")
                if (lk in mealHints) {
                    if (lk == "refeicoes") {
                        for ((mk, mv) in v) {
                            (mv as? JsonObject)?.let { mObj ->
                                parseMealBlockFromJson(mObj, mk)?.let { meals.add(it) }
                            }
                        }
                    } else {
                        parseMealBlockFromJson(v, k)?.let { meals.add(it) }
                    }
                }
            }
            else -> Unit
        }
    }

    if (meals.isEmpty()) return null
    return RuMenuDay(dayLabel = dayLabel.uppercase(Locale.forLanguageTag("pt-BR")), dateRef = dateRef, meals = meals)
}

/**
 * Parseia o JSON oficial retornado pela API de `https://ru.unir.br/#/cardapio`, suportando
 * qualquer profundidade de aninhamento (semanal -> dias -> refeições -> categorias -> pratos).
 */
internal fun parseRuWeeklyMenuJson(rawJson: String): RuWeeklyMenu? {
    val trimmed = rawJson.trim()
    if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return null
    return runCatching {
        val root = ruMenuJson.parseToJsonElement(trimmed)

        var title = ""
        var dataInicio = ""
        var dataFim = ""
        var notes = ""
        val days = mutableListOf<RuMenuDay>()
        val seenDayKeys = HashSet<String>()

        fun walk(node: JsonElement?, depth: Int) {
            if (node == null || depth > 10) return
            when (node) {
                is JsonObject -> {
                    if (title.isBlank()) {
                        val t = node.firstString("titulo", "nome_cardapio", "nomeCardapio")
                        if (t.isNotBlank()) title = t
                    }
                    if (dataInicio.isBlank()) dataInicio = node.firstString("data_inicio", "dataInicio")
                    if (dataFim.isBlank()) dataFim = node.firstString("data_fim", "dataFim")
                    if (notes.isBlank()) notes = node.firstString("observacoes", "observacao", "aviso")

                    val hasDayLabel = node.firstString("dia_label", "diaLabel", "dia_semana", "diaSemana").isNotBlank()
                    if (hasDayLabel) {
                        val parsedDay = parseDayFromJson(node)
                        if (parsedDay != null) {
                            val dKey = "${parsedDay.dayLabel}|${parsedDay.dateRef}"
                            if (seenDayKeys.add(dKey)) {
                                days.add(parsedDay)
                            }
                            return
                        }
                    }

                    for ((_, v) in node) {
                        if (v is JsonObject || v is JsonArray) {
                            walk(v, depth + 1)
                        }
                    }
                }
                is JsonArray -> {
                    for (el in node) {
                        walk(el, depth + 1)
                    }
                }
                else -> Unit
            }
        }

        walk(root, 0)
        if (days.isEmpty()) return null

        val range = when {
            dataInicio.isNotBlank() && dataFim.isNotBlank() ->
                "${formatIsoDateBr(dataInicio)} a ${formatIsoDateBr(dataFim)}"
            dataInicio.isNotBlank() -> formatIsoDateBr(dataInicio)
            else -> ""
        }
        RuWeeklyMenu(
            title = title.ifBlank { "Cardápio Oficial RU UNIR" },
            dateRange = range,
            notes = notes,
            days = days,
        )
    }.getOrNull()
}

private fun parseDomWeeklyMenu(obj: JSONObject): RuWeeklyMenu? {
    val title = obj.optString("title", "").trim()
    val notes = obj.optString("notes", "").trim()
    val daysArr = obj.optJSONArray("days") ?: return null
    val days = mutableListOf<RuMenuDay>()
    for (i in 0 until daysArr.length()) {
        val dObj = daysArr.optJSONObject(i) ?: continue
        val dayLabel = dObj.optString("dayLabel", "").trim()
        val mealsArr = dObj.optJSONArray("meals") ?: continue
        val meals = mutableListOf<RuMealBlock>()
        for (j in 0 until mealsArr.length()) {
            val mObj = mealsArr.optJSONObject(j) ?: continue
            val mealName = mObj.optString("mealName", "").trim()
            val catsArr = mObj.optJSONArray("categories") ?: continue
            val cats = mutableListOf<RuMealCategory>()
            for (k in 0 until catsArr.length()) {
                val cObj = catsArr.optJSONObject(k) ?: continue
                val cName = cObj.optString("name", "").trim()
                val dishesArr = cObj.optJSONArray("dishes") ?: continue
                val dishes = mutableListOf<String>()
                for (d in 0 until dishesArr.length()) {
                    val dish = dishesArr.optString(d, "").trim()
                    if (dish.isNotBlank()) dishes.add(dish)
                }
                if (cName.isNotBlank() && dishes.isNotEmpty()) {
                    cats.add(RuMealCategory(cName, dishes.distinct()))
                }
            }
            if (mealName.isNotBlank() && cats.isNotEmpty()) {
                meals.add(RuMealBlock(normalizeMealName(mealName), cats))
            }
        }
        if (dayLabel.isNotBlank() && meals.isNotEmpty()) {
            days.add(RuMenuDay(dayLabel = dayLabel, meals = meals))
        }
    }
    if (days.isEmpty()) return null
    return RuWeeklyMenu(
        title = title.ifBlank { "Cardápio Oficial RU UNIR" },
        notes = notes,
        days = days,
    )
}

private val HOOK_NETWORK_JS = """
    (function() {
      if (window.__sigaaRuHooked) return;
      window.__sigaaRuHooked = true;
      window.__sigaaRuApiPayloads = [];
      function recordPayload(url, text) {
        try {
          if (!text || text.length < 2) return;
          var bodyStr = String(text).slice(0, 120000);
          var urlStr = String(url || '');
          if (window.__sigaaRuApiPayloads.length > 30) window.__sigaaRuApiPayloads.shift();
          window.__sigaaRuApiPayloads.push({ url: urlStr, body: bodyStr });
          if (window.SigaaRuMenuBridge && window.SigaaRuMenuBridge.onRawMenuApiJson) {
            var trimmed = bodyStr.trim();
            if ((trimmed.charAt(0) === '{' || trimmed.charAt(0) === '[') &&
                (bodyStr.indexOf('dia_label') >= 0 || bodyStr.indexOf('diaLabel') >= 0 ||
                 bodyStr.indexOf('refeic') >= 0 || bodyStr.indexOf('ALMOCO') >= 0 ||
                 urlStr.toLowerCase().indexOf('cardapio') >= 0)) {
              window.SigaaRuMenuBridge.onRawMenuApiJson(urlStr, bodyStr);
            }
          }
        } catch (e) {}
      }
      if (window.fetch) {
        var origFetch = window.fetch;
        window.fetch = function() {
          var url = arguments[0] && arguments[0].url ? arguments[0].url : arguments[0];
          return origFetch.apply(this, arguments).then(function(resp) {
            try {
              resp.clone().text().then(function(t) { recordPayload(url, t); }).catch(function(){});
            } catch (e) {}
            return resp;
          });
        };
      }
      var origOpen = XMLHttpRequest.prototype.open;
      XMLHttpRequest.prototype.open = function(m, url) {
        this.__ruUrl = url;
        return origOpen.apply(this, arguments);
      };
      var origSend = XMLHttpRequest.prototype.send;
      XMLHttpRequest.prototype.send = function() {
        this.addEventListener('load', function() {
          try { recordPayload(this.__ruUrl, this.responseText); } catch (e) {}
        });
        return origSend.apply(this, arguments);
      };
    })();
""".trimIndent()

private fun buildSpaAutoLoginJs(user: String, pass: String): String {
    val jsUser = JSONObject.quote(user)
    val jsPass = JSONObject.quote(pass)
    return """
        (function() {
          try {
            var passInput = document.querySelector('input[type="password"]');
            if (!passInput) return "NO_PASS";
            var form = passInput.closest('form') || document;
            var candidates = Array.prototype.slice.call(form.querySelectorAll('input'));
            var userInput = candidates.find(function(el) {
              var t = (el.type || 'text').toLowerCase();
              if (t === 'password' || t === 'hidden' || t === 'checkbox' || t === 'radio' || t === 'submit' || t === 'button') return false;
              var m = ((el.name || '') + ' ' + (el.id || '') + ' ' + (el.placeholder || '')).toLowerCase();
              return m.indexOf('user') >= 0 || m.indexOf('usu') >= 0 || m.indexOf('login') >= 0 || m.indexOf('cpf') >= 0 || m.indexOf('matr') >= 0 || m.indexOf('email') >= 0 || t === 'text' || t === 'email' || t === 'tel' || t === 'number';
            });
            if (!userInput) return "NO_USER";
            function setVal(el, val) {
              el.focus();
              var proto = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value');
              if (proto && proto.set) { proto.set.call(el, val); } else { el.value = val; }
              el.dispatchEvent(new Event('input', { bubbles: true }));
              el.dispatchEvent(new Event('change', { bubbles: true }));
              el.dispatchEvent(new Event('blur', { bubbles: true }));
            }
            setVal(userInput, $jsUser);
            setVal(passInput, $jsPass);
            var btns = Array.prototype.slice.call(form.querySelectorAll('button, input[type="submit"], a.btn'));
            var submitBtn = btns.find(function(b) {
              var t = ((b.innerText || b.value || '') + ' ' + (b.type || '')).toLowerCase();
              return b.type === 'submit' || t.indexOf('entrar') >= 0 || t.indexOf('acessar') >= 0 || t.indexOf('login') >= 0 || t.indexOf('gerar') >= 0;
            }) || btns[0];
            setTimeout(function() {
              if (submitBtn) submitBtn.click();
              else if (form && form.submit) form.submit();
            }, 260);
            return "SUBMITTED";
          } catch (e) {
            return "ERR:" + e.message;
          }
        })();
    """.trimIndent()
}

private val EXTRACT_RU_QR_JS = """
    (function() {
      try {
        var host = (window.location && window.location.hostname) ? window.location.hostname.toLowerCase() : "";
        if (host !== 'ru.unir.br' && host.indexOf('.unir.br') < 0) return;
        var result = {
          isLoginPage: !!document.querySelector('input[type="password"]'),
          currentHash: window.location.hash || window.location.pathname || "",
          studentName: "",
          studentMeta: "",
          qrDataUrl: "",
          qrSourceUrl: "",
          qrFallbackText: "",
          pageError: ""
        };

        function sendNow() {
          if (window.SigaaRuBridge && window.SigaaRuBridge.onExtracted) {
            window.SigaaRuBridge.onExtracted(JSON.stringify(result));
          }
        }

        if (!result.isLoginPage && (result.currentHash || '').toLowerCase().indexOf('gera') >= 0) {
          var hasQrEl = !!document.querySelector('canvas, img[src*="qr"], img[src^="data:image"], svg rect');
          if (!hasQrEl && !window.__sigaaClickedGeraBtn) {
            var genBtns = Array.prototype.slice.call(document.querySelectorAll('button, input[type="submit"], a.btn'));
            var genBtn = genBtns.find(function(b) {
              var t = (b.innerText || b.value || '').toLowerCase();
              return t.indexOf('gerar') >= 0 || t.indexOf('carteirinha') >= 0 || t.indexOf('qr') >= 0;
            });
            if (genBtn) {
              window.__sigaaClickedGeraBtn = true;
              genBtn.click();
            }
          }
        }

        var payloads = window.__sigaaRuApiPayloads || [];
        for (var p = 0; p < payloads.length; p++) {
          try {
            var txt = payloads[p].body || '';
            if (txt.trim().charAt(0) === '{' || txt.trim().charAt(0) === '[') {
              var parsed = JSON.parse(txt);
              var scanObj = function(node, depth) {
                if (!node || depth > 4) return;
                if (Array.isArray(node)) {
                  node.forEach(function(item) { scanObj(item, depth + 1); });
                  return;
                }
                if (typeof node === 'object') {
                  Object.keys(node).forEach(function(k) {
                    var v = node[k];
                    var lk = k.toLowerCase();
                    if (typeof v === 'string') {
                      if (!result.studentName && (lk === 'nome' || lk === 'name' || lk === 'usuario' || lk === 'estudante') && v.length > 4 && /[a-zA-Z]/.test(v)) {
                        result.studentName = v.trim();
                      }
                      if (!result.qrDataUrl && (v.indexOf('data:image/') === 0)) {
                        result.qrDataUrl = v;
                      }
                      if (!result.qrDataUrl && (lk.indexOf('qr') >= 0 || lk.indexOf('imagem') >= 0 || lk.indexOf('image') >= 0) && v.length > 150 && /^[A-Za-z0-9+/=\s]+$/.test(v.trim())) {
                        result.qrDataUrl = 'data:image/png;base64,' + v.trim();
                      }
                    } else if (typeof v === 'object' && v !== null) {
                      scanObj(v, depth + 1);
                    }
                  });
                }
              };
              scanObj(parsed, 0);
            }
          } catch (e) {}
        }

        var bodyText = (document.body && document.body.innerText) ? document.body.innerText : "";
        var lines = bodyText.split(/\r?\n/).map(function(l) { return l.trim(); }).filter(function(l) { return l.length > 1; });
        for (var i = 0; i < lines.length; i++) {
          var low = lines[i].toLowerCase();
          if (!result.studentName && (low.indexOf('nome:') === 0 || low.indexOf('estudante:') === 0 || low.indexOf('discente:') === 0 || low.indexOf('olá,') === 0 || low.indexOf('ola,') === 0)) {
            var val = lines[i].replace(/^(nome|estudante|discente|ol[aá])[:,\s]+/i, '').trim();
            if (val.length > 3) result.studentName = val;
            else if (i + 1 < lines.length) result.studentName = lines[i + 1];
          }
          if (low.indexOf('matrícula') >= 0 || low.indexOf('matricula') >= 0 || low.indexOf('curso') >= 0 || low.indexOf('campus') >= 0) {
            if (lines[i].length < 110 && result.studentMeta.indexOf(lines[i]) < 0) {
              result.studentMeta = result.studentMeta ? (result.studentMeta + " • " + lines[i]) : lines[i];
            }
          }
        }

        if (!result.qrDataUrl) {
          var canvases = Array.prototype.slice.call(document.querySelectorAll('canvas'));
          for (var c = 0; c < canvases.length; c++) {
            var cv = canvases[c];
            var cw = cv.width || cv.clientWidth || 0;
            var ch = cv.height || cv.clientHeight || 0;
            if (cw >= 60 && ch >= 60) {
              var ratio = cw / ch;
              if (ratio >= 0.7 && ratio <= 1.4) {
                try {
                  var dUrl = cv.toDataURL('image/png');
                  if (dUrl && dUrl.length > 200) {
                    result.qrDataUrl = dUrl;
                    break;
                  }
                } catch (e) {}
              }
            }
          }
        }

        if (!result.qrDataUrl) {
          var imgs = Array.prototype.slice.call(document.querySelectorAll('img'));
          var qrImg = imgs.find(function(img) {
            var m = ((img.src || '') + ' ' + (img.alt || '') + ' ' + (img.id || '') + ' ' + (img.className || '')).toLowerCase();
            if (m.indexOf('logo') >= 0 || m.indexOf('icon') >= 0 || m.indexOf('avatar') >= 0) return false;
            if (m.indexOf('qr') >= 0 || m.indexOf('code') >= 0 || m.indexOf('gera') >= 0) return true;
            var w = img.naturalWidth || img.clientWidth || img.width || 0;
            var h = img.naturalHeight || img.clientHeight || img.height || 0;
            return w >= 90 && h >= 90 && Math.abs(w - h) <= 35;
          });
          if (qrImg && qrImg.src) {
            result.qrSourceUrl = qrImg.src;
            if (qrImg.src.indexOf('data:image') === 0) {
              result.qrDataUrl = qrImg.src;
            } else {
              try {
                var off = document.createElement('canvas');
                off.width = qrImg.naturalWidth || qrImg.clientWidth || 360;
                off.height = qrImg.naturalHeight || qrImg.clientHeight || 360;
                var ctx = off.getContext('2d');
                ctx.fillStyle = '#FFFFFF';
                ctx.fillRect(0, 0, off.width, off.height);
                ctx.drawImage(qrImg, 0, 0, off.width, off.height);
                result.qrDataUrl = off.toDataURL('image/png');
              } catch (e) {
                if (window.fetch) {
                  window.fetch(qrImg.src, { credentials: 'include' })
                    .then(function(r) { return r.blob(); })
                    .then(function(blob) {
                      var fr = new FileReader();
                      fr.onloadend = function() {
                        if (fr.result) result.qrDataUrl = String(fr.result);
                        sendNow();
                      };
                      fr.readAsDataURL(blob);
                    })
                    .catch(function() { sendNow(); });
                  return;
                }
              }
            }
          }
        }

        if (!result.qrDataUrl) {
          var svgs = Array.prototype.slice.call(document.querySelectorAll('svg'));
          var qrSvg = svgs.find(function(svg) {
            var m = ((svg.id || '') + ' ' + (svg.getAttribute('class') || '') + ' ' + (svg.getAttribute('aria-label') || '')).toLowerCase();
            if (m.indexOf('qr') >= 0) return true;
            var rect = svg.getBoundingClientRect();
            var shapes = svg.querySelectorAll('rect, path').length;
            return rect.width >= 80 && rect.height >= 80 && Math.abs(rect.width - rect.height) <= 30 && shapes >= 15;
          });
          if (qrSvg) {
            try {
              var xml = new XMLSerializer().serializeToString(qrSvg);
              var svgUrl = 'data:image/svg+xml;base64,' + btoa(unescape(encodeURIComponent(xml)));
              var tempImg = new Image();
              tempImg.onload = function() {
                try {
                  var c2 = document.createElement('canvas');
                  c2.width = 512;
                  c2.height = 512;
                  var g = c2.getContext('2d');
                  g.fillStyle = '#FFFFFF';
                  g.fillRect(0, 0, 512, 512);
                  g.drawImage(tempImg, 0, 0, 512, 512);
                  result.qrDataUrl = c2.toDataURL('image/png');
                } catch (e) {}
                sendNow();
              };
              tempImg.onerror = function() { sendNow(); };
              tempImg.src = svgUrl;
              return;
            } catch (e) {}
          }
        }

        sendNow();
      } catch (e) {}
    })();
""".trimIndent()

private val EXTRACT_RU_MENU_JS = """
    (function() {
      try {
        var host = (window.location && window.location.hostname) ? window.location.hostname.toLowerCase() : "";
        if (host !== 'ru.unir.br' && host.indexOf('.unir.br') < 0) return;
        var result = {
          isLoginPage: !!document.querySelector('input[type="password"]'),
          currentHash: window.location.hash || window.location.pathname || "",
          rawApiBodies: [],
          domWeeklyMenu: null,
          menuSections: [],
          menuImageDataUrls: [],
          menuPdfUrl: "",
          pageError: ""
        };

        function sendNow() {
          if (window.SigaaRuMenuBridge && window.SigaaRuMenuBridge.onMenuExtracted) {
            window.SigaaRuMenuBridge.onMenuExtracted(JSON.stringify(result));
          }
        }

        if (result.isLoginPage) {
          sendNow();
          return;
        }

        // 1) Envia payloads JSON brutos capturados para o parser nativo Kotlin (sem limite de profundidade!)
        var payloads = window.__sigaaRuApiPayloads || [];
        for (var p = 0; p < payloads.length; p++) {
          var pUrl = String(payloads[p].url || '').toLowerCase();
          if (pUrl.indexOf('login') >= 0 || pUrl.indexOf('auth') >= 0 || pUrl.indexOf('token') >= 0) continue;
          var body = String(payloads[p].body || '').trim();
          if ((body.charAt(0) === '{' || body.charAt(0) === '[') && body.length > 20) {
            result.rawApiBodies.push(body);
          }
        }

        // 2) Expande automaticamente os acordeões de dias (SEGUNDA-FEIRA, TERÇA-FEIRA, ...) no DOM como fallback
        var dayRegex = /\b(segunda-feira|ter[cç]a-feira|quarta-feira|quinta-feira|sexta-feira|s[aá]bado|domingo)\b/i;
        if (!window.__sigaaRuExpandedDays) {
          var headers = Array.prototype.slice.call(
            document.querySelectorAll('.v-expansion-panel-header, .v-expansion-panel-title, .mat-expansion-panel-header, .accordion-button, [role="button"], button')
          );
          var clickedAny = false;
          headers.forEach(function(h) {
            var txt = (h.innerText || h.textContent || '').trim();
            var expanded = h.getAttribute('aria-expanded');
            if (dayRegex.test(txt) && expanded !== 'true') {
              try { h.click(); clickedAny = true; } catch (e) {}
            }
          });
          if (clickedAny) window.__sigaaRuExpandedDays = true;
        }

        // 3) Extrai a estrutura semanal direto dos painéis expandidos no DOM
        var panels = Array.prototype.slice.call(
          document.querySelectorAll('.v-expansion-panel, .mat-expansion-panel, .accordion-item, [class*="expansion-panel"], [class*="accordion"]')
        );
        if (panels.length > 0) {
          var domTitleEl = document.querySelector('h1, h2, h3, .text-h5, .text-h4');
          var domDays = [];
          panels.forEach(function(panel) {
            var pText = (panel.innerText || '').trim();
            var dMatch = pText.match(dayRegex);
            if (!dMatch) return;
            var dayLabel = dMatch[1].toUpperCase();
            var mealRegex = /^(almo[cç]o|jantar|desjejum|caf[eé]\s*da\s*manh[aã]|lanche)$/i;
            var lines = pText.split(/\r?\n/).map(function(l) { return l.replace(/\s+/g, ' ').trim(); }).filter(Boolean);
            var meals = [];
            var currentMeal = null;
            var currentCat = null;
            for (var li = 0; li < lines.length; li++) {
              var line = lines[li];
              if (dayRegex.test(line) || /^\d+\s*refei[cç]/i.test(line)) continue;
              if (mealRegex.test(line)) {
                currentMeal = { mealName: line, categories: [] };
                meals.push(currentMeal);
                currentCat = null;
              } else if (currentMeal) {
                if (line.charAt(0) === '-' || line.charAt(0) === '•') {
                  var dish = line.replace(/^[-•*]\s*/, '').trim();
                  if (!currentCat) {
                    currentCat = { name: 'Cardápio', dishes: [] };
                    currentMeal.categories.push(currentCat);
                  }
                  if (dish.length > 1) currentCat.dishes.push(dish);
                } else if (line.length < 45) {
                  currentCat = { name: line, dishes: [] };
                  currentMeal.categories.push(currentCat);
                }
              }
            }
            if (meals.length > 0) {
              domDays.push({ dayLabel: dayLabel, meals: meals });
            }
          });
          if (domDays.length > 0) {
            result.domWeeklyMenu = {
              title: domTitleEl ? domTitleEl.innerText.trim() : 'Cardápio Oficial RU UNIR',
              notes: '',
              days: domDays
            };
          }
        }

        // 4) Captura PDF de cardápio caso exista
        var pdfEl = document.querySelector('a[href*=".pdf" i], iframe[src*=".pdf" i], embed[src*=".pdf" i]');
        if (pdfEl) {
          result.menuPdfUrl = pdfEl.href || pdfEl.src || '';
        }

        // 5) Captura imagens de cardápio caso exista
        var contentImgs = Array.prototype.slice.call(document.querySelectorAll('img')).filter(function(img) {
          var m = ((img.src || '') + ' ' + (img.alt || '') + ' ' + (img.id || '') + ' ' + (img.className || '')).toLowerCase();
          if (m.indexOf('logo') >= 0 || m.indexOf('icon') >= 0 || m.indexOf('avatar') >= 0 || m.indexOf('brasao') >= 0 || m.indexOf('qr') >= 0) return false;
          var w = img.naturalWidth || img.clientWidth || img.width || 0;
          var h = img.naturalHeight || img.clientHeight || img.height || 0;
          return (w >= 180 && h >= 120) || m.indexOf('cardapio') >= 0;
        }).slice(0, 3);
        contentImgs.forEach(function(img) {
          if (!img.src) return;
          if (img.src.indexOf('data:image') === 0) {
            result.menuImageDataUrls.push(img.src);
          } else {
            try {
              var c = document.createElement('canvas');
              c.width = Math.min(img.naturalWidth || img.clientWidth || 900, 1400);
              c.height = Math.min(img.naturalHeight || img.clientHeight || 900, 1800);
              var ctx = c.getContext('2d');
              ctx.fillStyle = '#FFFFFF';
              ctx.fillRect(0, 0, c.width, c.height);
              ctx.drawImage(img, 0, 0, c.width, c.height);
              var dataUrl = c.toDataURL('image/jpeg', 0.88);
              if (dataUrl && dataUrl.length > 300) result.menuImageDataUrls.push(dataUrl);
            } catch (e) {}
          }
        });

        sendNow();
      } catch (e) {}
    })();
""".trimIndent()
