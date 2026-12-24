package ai.antigem.theme

import ai.antigem.R
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

enum class ArabicFontChoice(val key: String, val label: String, val subtitle: String) {
    SYSTEM("system", "النظام", "خط الهاتف"),
    CAIRO("cairo", "Cairo", "عصري للعناوين"),
    TAJAWAL("tajawal", "Tajawal", "خفيف وناعم"),
    IBM_PLEX("ibm_plex", "IBM Plex", "تقني وواضح"),
    ALMARAI("almarai", "Almarai", "مريح للقراءة");

    companion object {
        fun fromKey(key: String?): ArabicFontChoice =
            entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

/**
 * Bundled Arabic & Latin fonts for chat headings and chat body text.
 * Saved in the same synchronous prefs file used by AppFontScale so reads are
 * instant and survive upgrades/downgrades without crashing.
 */
object ArabicChatFonts {
    private const val PREFS = "anti_gem_sync_prefs"
    private const val KEY_HEADING = "chat_arabic_heading_font"
    private const val KEY_BODY = "chat_arabic_body_font"

    private var prefs: SharedPreferences? = null

    var headingChoice by mutableStateOf(ArabicFontChoice.CAIRO)
        private set
    var bodyChoice by mutableStateOf(ArabicFontChoice.IBM_PLEX)
        private set

    private val cairoFamily by lazy {
        FontFamily(
            Font(R.font.arabic_cairo_regular, FontWeight.Normal),
            Font(R.font.arabic_cairo_bold, FontWeight.Medium),
            Font(R.font.arabic_cairo_bold, FontWeight.SemiBold),
            Font(R.font.arabic_cairo_bold, FontWeight.Bold),
        )
    }

    private val tajawalFamily by lazy {
        FontFamily(
            Font(R.font.arabic_tajawal_regular, FontWeight.Normal),
            Font(R.font.arabic_tajawal_regular, FontWeight.Medium),
            Font(R.font.arabic_tajawal_bold, FontWeight.SemiBold),
            Font(R.font.arabic_tajawal_bold, FontWeight.Bold),
        )
    }

    private val ibmPlexFamily by lazy {
        FontFamily(
            Font(R.font.arabic_ibm_plex_regular, FontWeight.Normal),
            Font(R.font.arabic_ibm_plex_regular, FontWeight.Medium),
            Font(R.font.arabic_ibm_plex_bold, FontWeight.SemiBold),
            Font(R.font.arabic_ibm_plex_bold, FontWeight.Bold),
        )
    }

    private val almaraiFamily by lazy {
        FontFamily(
            Font(R.font.arabic_almarai_regular, FontWeight.Normal),
            Font(R.font.arabic_almarai_regular, FontWeight.Medium),
            Font(R.font.arabic_almarai_bold, FontWeight.SemiBold),
            Font(R.font.arabic_almarai_bold, FontWeight.Bold),
        )
    }

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = runCatching {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        }.getOrNull() ?: return
        prefs = p
        headingChoice = runCatching {
            p.getString(KEY_HEADING, null)?.let(ArabicFontChoice::fromKey)
        }.getOrNull() ?: ArabicFontChoice.CAIRO
        bodyChoice = runCatching {
            p.getString(KEY_BODY, null)?.let(ArabicFontChoice::fromKey)
        }.getOrNull() ?: ArabicFontChoice.IBM_PLEX
    }

    fun setHeading(choice: ArabicFontChoice) {
        headingChoice = choice
        runCatching { prefs?.edit()?.putString(KEY_HEADING, choice.key)?.apply() }
    }

    fun setBody(choice: ArabicFontChoice) {
        bodyChoice = choice
        runCatching { prefs?.edit()?.putString(KEY_BODY, choice.key)?.apply() }
    }

    fun fontFamilyOf(choice: ArabicFontChoice): FontFamily = when (choice) {
        ArabicFontChoice.SYSTEM -> FontFamily.Default
        ArabicFontChoice.CAIRO -> cairoFamily
        ArabicFontChoice.TAJAWAL -> tajawalFamily
        ArabicFontChoice.IBM_PLEX -> ibmPlexFamily
        ArabicFontChoice.ALMARAI -> almaraiFamily
    }

    fun headingFamily(): FontFamily = fontFamilyOf(headingChoice)
    fun bodyFamily(): FontFamily = fontFamilyOf(bodyChoice)
}
