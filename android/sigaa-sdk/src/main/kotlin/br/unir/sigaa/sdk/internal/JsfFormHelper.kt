package br.unir.sigaa.sdk.internal

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

internal data class JsfCall(
    val formId: String,
    val params: Map<String, String>,
    val target: String,
)

internal data class FormState(
    val action: String,
    val hiddenInputs: Map<String, String>,
    val menuLinks: Map<String, JsfCall>,
)

internal object JsfFormHelper {

    private val jsfcljsRegex = Regex(
        """jsfcljs\(\s*document\.getElementById\(\s*'([^']+)'\s*\)\s*,\s*\{([^}]*)\}\s*,\s*'([^']*)'\s*\)"""
    )
    private val pairRegex = Regex("""'([^']+)'\s*:\s*'([^']*)'""")

    fun parseJsfcljs(onclick: String?): JsfCall? {
        if (onclick.isNullOrBlank()) return null
        val match = jsfcljsRegex.find(onclick) ?: return null
        val formId = match.groupValues[1]
        val mapBody = match.groupValues[2]
        val target = match.groupValues[3]
        val params = LinkedHashMap<String, String>()
        pairRegex.findAll(mapBody).forEach { pair ->
            params[pair.groupValues[1]] = pair.groupValues[2]
        }
        return JsfCall(formId = formId, params = params, target = target)
    }

    fun extractHiddenInputs(form: Element): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        form.select("input[name]").forEach { input ->
            val type = input.attr("type").lowercase()
            if (type != "submit" && type != "button" && type != "image" && type != "file") {
                val name = input.attr("name")
                if (name.isNotBlank()) {
                    result[name] = input.attr("value")
                }
            }
        }
        return result
    }

    fun extractMenuState(doc: Document): FormState? {
        val formMenu = doc.selectFirst("form#formMenu") ?: return null
        val action = formMenu.attr("action")
        if (action.isBlank()) return null
        val hiddenInputs = extractHiddenInputs(formMenu)
        val links = LinkedHashMap<String, JsfCall>()
        formMenu.select("a[onclick]").forEach { anchor ->
            val label = anchor.text().trim()
            val call = parseJsfcljs(anchor.attr("onclick"))
            if (label.isNotBlank() && call != null) {
                links[label] = call
            }
        }
        return FormState(action = action, hiddenInputs = hiddenInputs, menuLinks = links)
    }

    fun extractFormSelects(form: Element): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        form.select("select[name]").forEach { select ->
            val name = select.attr("name")
            if (name.isNotBlank()) {
                val chosen = select.selectFirst("option[selected]") ?: select.selectFirst("option")
                result[name] = chosen?.attr("value").orEmpty()
            }
        }
        return result
    }

    fun buildFormPayload(form: Element, extraParams: Map<String, String>): Map<String, String> {
        val payload = LinkedHashMap<String, String>()
        payload.putAll(extractHiddenInputs(form))
        payload.putAll(extraParams)
        return payload
    }

    fun buildFullFormPayload(form: Element, extraParams: Map<String, String>): Map<String, String> {
        val payload = LinkedHashMap<String, String>()
        payload.putAll(extractHiddenInputs(form))
        payload.putAll(extractFormSelects(form))
        payload.putAll(extraParams)
        return payload
    }

    fun findAnchorByText(root: Element, exactOrContains: String): Element? {
        val normalized = exactOrContains.trim().lowercase()
        val anchors = root.select("a[onclick]")
        return anchors.firstOrNull { it.text().trim().lowercase() == normalized }
            ?: anchors.firstOrNull { it.text().trim().lowercase().contains(normalized) }
    }
}
