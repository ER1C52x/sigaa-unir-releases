package br.unir.sigaa.sdk.internal

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.util.concurrent.ConcurrentHashMap

internal class InMemoryCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, ConcurrentHashMap<String, Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val hostMap = store.computeIfAbsent(url.host) { ConcurrentHashMap() }
        val now = System.currentTimeMillis()
        for (cookie in cookies) {
            if (cookie.expiresAt < now) {
                hostMap.remove(cookie.name)
            } else {
                hostMap[cookie.name] = cookie
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val hostMap = store[url.host] ?: return emptyList()
        val now = System.currentTimeMillis()
        val valid = mutableListOf<Cookie>()
        val iterator = hostMap.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.value.expiresAt < now) {
                iterator.remove()
            } else if (
                entry.value.matches(url) ||
                (entry.value.domain == url.host && (url.encodedPath.startsWith("/shared/") || url.encodedPath.startsWith("/cxpostal/")))
            ) {
                valid.add(entry.value)
            }
        }
        return valid
    }

    fun getCookieHeader(host: String): String {
        val hostMap = store[host] ?: return ""
        return hostMap.values.joinToString("; ") { "${it.name}=${it.value}" }
    }

    fun getJSessionId(host: String): String? {
        return store[host]?.get("JSESSIONID")?.value
    }

    fun restoreJSessionId(host: String, jsessionId: String) {
        if (jsessionId.isBlank()) return
        val hostMap = store.computeIfAbsent(host) { ConcurrentHashMap() }
        val cookie = Cookie.Builder()
            .name("JSESSIONID")
            .value(jsessionId)
            .domain(host)
            .path("/")
            .secure()
            .httpOnly()
            .build()
        hostMap["JSESSIONID"] = cookie
    }

    fun clear() {
        store.clear()
    }
}
