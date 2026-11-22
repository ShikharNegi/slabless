package app.slabless.theme

import javax.inject.Inject

/**
 * Decides whether a theme may be applied. Today every theme is free; a future one-time
 * unlock would replace the binding in ThemeModule without touching the picker or loader.
 */
interface ThemeEntitlements {
    fun isUnlocked(theme: ThemeDefinition): Boolean
}

class AllThemesUnlocked @Inject constructor() : ThemeEntitlements {
    override fun isUnlocked(theme: ThemeDefinition): Boolean = true
}
