package br.unir.sigaa.app.ui.components

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject

/**
 * WebView autenticada em ModalBottomSheet para serviços externos integrados ao SSO do SIGAA UNIR
 * (Matrícula Oficial, Biblioteca Digital, Alterar Senha, Auxílios SIPAC).
 */
@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AuthenticatedWebViewSheet(
    title: String,
    url: String,
    sessionCookieHeader: String,
    onDismiss: () -> Unit,
) {
    var isLoading by remember { mutableStateOf(true) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 520.dp, max = 740.dp)
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = url,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ExpressiveRefreshIconButton(
                        isRefreshing = isLoading,
                        onClick = { webViewRef?.reload() },
                        contentDescription = "Recarregar",
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Fechar")
                    }
                }
            }

            if (isLoading) {
                LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                factory = { ctx ->
                    injectSigaaCookies(sessionCookieHeader)
                    WebView(ctx).apply {
                        configureStandardSettings()
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean = false

                            override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                                isLoading = false
                            }
                        }
                        webChromeClient = WebChromeClient()
                        webViewRef = this
                        loadUrl(url)
                    }
                },
            )
        }
    }
}

/**
 * WebView embutida dedicada para o Restaurante Universitário (`https://ru.unir.br` + Saldo/GRU SIPAC).
 * - Injeta automaticamente o cookie `JSESSIONID` do SIGAA/SIPAC.
 * - Quando detecta a tela de login em `ru.unir.br`, preenche e submete automaticamente com as
 *   mesmas credenciais já autenticadas do SIGAA (1 tentativa segura por sessão para evitar loop),
 *   exibindo o nome do estudante, QR Code e cardápio diretamente dentro da aba do RU!
 */
@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RuEmbeddedWebView(
    url: String,
    sessionCookieHeader: String,
    sigaaUsername: String,
    sigaaPassword: String,
    reloadNonce: Int = 0,
    modifier: Modifier = Modifier,
) {
    var isLoading by remember { mutableStateOf(true) }
    var autoLoginAttempted by remember(url) { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(url, reloadNonce) {
        val wv = webViewRef ?: return@LaunchedEffect
        isLoading = true
        injectSigaaCookies(sessionCookieHeader)
        if (wv.url != url || reloadNonce > 0) {
            wv.loadUrl(url)
        }
    }

    Column(modifier = modifier) {
        if (isLoading) {
            LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            factory = { ctx ->
                injectSigaaCookies(sessionCookieHeader)
                WebView(ctx).apply {
                    configureStandardSettings()
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val reqUri = request?.url ?: return false
                            val host = reqUri.host?.lowercase().orEmpty()
                            val isHttpsUnir = reqUri.scheme.equals("https", ignoreCase = true) &&
                                (host == "unir.br" || host.endsWith(".unir.br"))
                            if (isHttpsUnir) return false
                            // Abre links externos fora da WebView autenticada para não expor cookies da UNIR
                            runCatching {
                                val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, reqUri).apply {
                                    addCategory(android.content.Intent.CATEGORY_BROWSABLE)
                                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                ctx.startActivity(intent)
                            }
                            return true
                        }

                        override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                            isLoading = false
                            val current = loadedUrl.orEmpty()
                            val parsedUri = runCatching { android.net.Uri.parse(current) }.getOrNull()
                            val isExactRuHost = parsedUri?.scheme.equals("https", ignoreCase = true) &&
                                parsedUri?.host.equals("ru.unir.br", ignoreCase = true)
                            if (!autoLoginAttempted &&
                                isExactRuHost &&
                                sigaaUsername.isNotBlank() &&
                                sigaaPassword.isNotBlank()
                            ) {
                                autoLoginAttempted = true
                                val jsUser = JSONObject.quote(sigaaUsername)
                                val jsPass = JSONObject.quote(sigaaPassword)
                                val script = """
                                    (function() {
                                      try {
                                        var passInput = document.querySelector('input[type="password"]');
                                        if (!passInput) return;
                                        var form = passInput.closest('form') || document;
                                        var userInput = form.querySelector('input[type="text"], input[type="email"], input[name*="user"], input[name*="login"], input[name*="cpf"], input[id*="user"], input[id*="login"], input[id*="cpf"]');
                                        if (!userInput) return;
                                        function setNativeVal(el, val) {
                                          var proto = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value');
                                          if (proto && proto.set) { proto.set.call(el, val); } else { el.value = val; }
                                          el.dispatchEvent(new Event('input', { bubbles: true }));
                                          el.dispatchEvent(new Event('change', { bubbles: true }));
                                        }
                                        setNativeVal(userInput, $jsUser);
                                        setNativeVal(passInput, $jsPass);
                                        var btn = form.querySelector('button[type="submit"], input[type="submit"], button:not([type="button"])');
                                        setTimeout(function() {
                                          if (btn) { btn.click(); }
                                          else if (form && form.submit) { form.submit(); }
                                        }, 250);
                                      } catch (e) {}
                                    })();
                                """.trimIndent()
                                view?.evaluateJavascript(script, null)
                            }
                        }
                    }
                    webChromeClient = WebChromeClient()
                    webViewRef = this
                    loadUrl(url)
                }
            },
        )
    }
}

private fun injectSigaaCookies(sessionCookieHeader: String) {
    val cm = CookieManager.getInstance()
    cm.setAcceptCookie(true)
    if (sessionCookieHeader.isNotBlank()) {
        sessionCookieHeader.split(";").forEach { part ->
            val trimmed = part.trim()
            if (trimmed.isNotBlank()) {
                cm.setCookie("https://sigaa.unir.br", "$trimmed; Path=/; Secure")
                cm.setCookie("https://sipac.unir.br", "$trimmed; Path=/; Secure")
                cm.setCookie("https://ru.unir.br", "$trimmed; Path=/; Secure")
            }
        }
        cm.flush()
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun WebView.configureStandardSettings() {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
    settings.builtInZoomControls = true
    settings.displayZoomControls = false
    settings.loadWithOverviewMode = true
    settings.useWideViewPort = true
    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
}
