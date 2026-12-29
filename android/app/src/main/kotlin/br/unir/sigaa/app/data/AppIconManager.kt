package br.unir.sigaa.app.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Sincroniza o ícone do app no launcher com a paleta escolhida no SIGAA UNIR
 * usando activity-aliases no AndroidManifest.
 *
 * IMPORTANTE: A troca do activity-alias é agendada via [scheduleForTheme] e aplicada SOMENTE
 * quando o app vai para segundo plano ([applyPendingOnBackground] em `MainActivity.onStop`),
 * evitando que o Android encerre o processo abruptamente enquanto o usuário troca de cor na tela!
 *
 * No modo Material You (`useDynamicColor = true`) ou Azul SIGAA (`id = 9`), mantém o ícone Azul padrão
 * (com suporte a `<monochrome>` para ícones temáticos nativos do Android quando o usuário ativa no sistema).
 */
object AppIconManager {

    private const val ALIAS_DEFAULT = "br.unir.sigaa.app.LauncherAliasDefault"

    private val THEME_TO_ALIAS: Map<Int, String> = mapOf(
        1 to "br.unir.sigaa.app.LauncherAliasRosa",
        2 to "br.unir.sigaa.app.LauncherAliasCarmim",
        3 to "br.unir.sigaa.app.LauncherAliasCoral",
        4 to "br.unir.sigaa.app.LauncherAliasLaranja",
        5 to "br.unir.sigaa.app.LauncherAliasVerdeLima",
        6 to "br.unir.sigaa.app.LauncherAliasVerdeUnir",
        7 to "br.unir.sigaa.app.LauncherAliasTurquesa",
        8 to "br.unir.sigaa.app.LauncherAliasAzulCeleste",
        9 to ALIAS_DEFAULT,
        10 to "br.unir.sigaa.app.LauncherAliasRoxo",
        11 to "br.unir.sigaa.app.LauncherAliasBordo",
        12 to "br.unir.sigaa.app.LauncherAliasGrafite",
    )

    private val ALL_ALIASES: List<String> = THEME_TO_ALIAS.values.distinct()

    @Volatile
    private var pendingThemeId: Int? = null

    @Volatile
    private var pendingUseDynamicColor: Boolean? = null

    /**
     * Registra a cor desejada do ícone sem interromper o processo em primeiro plano.
     * Será aplicada suavemente assim que o usuário sair para a tela inicial (`onStop`).
     */
    fun scheduleForTheme(sigaaThemeId: Int, useDynamicColor: Boolean) {
        pendingThemeId = sigaaThemeId
        pendingUseDynamicColor = useDynamicColor
    }

    /**
     * Aplica a troca pendente do ícone quando o app entra em segundo plano (`!isChangingConfigurations`).
     */
    fun applyPendingOnBackground(context: Context) {
        val themeId = pendingThemeId ?: return
        val useDynamic = pendingUseDynamicColor ?: return
        pendingThemeId = null
        pendingUseDynamicColor = null
        applyNow(context.applicationContext, themeId, useDynamic)
    }

    /**
     * Mantido por compatibilidade — agenda a troca para segundo plano para nunca fechar o app!
     */
    fun applyForTheme(@Suppress("UNUSED_PARAMETER") context: Context, sigaaThemeId: Int, useDynamicColor: Boolean) {
        scheduleForTheme(sigaaThemeId, useDynamicColor)
    }

    private fun applyNow(context: Context, sigaaThemeId: Int, useDynamicColor: Boolean) {
        runCatching {
            val pm = context.packageManager
            val pkg = context.packageName
            val targetAlias = if (useDynamicColor) {
                ALIAS_DEFAULT
            } else {
                THEME_TO_ALIAS[sigaaThemeId] ?: ALIAS_DEFAULT
            }

            val alreadyApplied = ALL_ALIASES.all { alias ->
                val state = pm.getComponentEnabledSetting(ComponentName(pkg, alias))
                if (alias == targetAlias) {
                    state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                        (alias == ALIAS_DEFAULT && state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
                } else {
                    state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
                        (alias != ALIAS_DEFAULT && state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
                }
            }
            if (alreadyApplied) return

            pm.setComponentEnabledSetting(
                ComponentName(pkg, targetAlias),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
            ALL_ALIASES.forEach { alias ->
                if (alias != targetAlias) {
                    val cur = pm.getComponentEnabledSetting(ComponentName(pkg, alias))
                    val shouldDisable = cur == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                        (alias == ALIAS_DEFAULT && cur == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
                    if (shouldDisable) {
                        pm.setComponentEnabledSetting(
                            ComponentName(pkg, alias),
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            PackageManager.DONT_KILL_APP,
                        )
                    }
                }
            }
        }
    }
}
