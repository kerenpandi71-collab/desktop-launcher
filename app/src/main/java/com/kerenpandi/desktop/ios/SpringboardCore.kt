package com.kerenpandi.desktop.ios

import com.example.liquidglass.*
import com.kerenpandi.desktop.R

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.animation.PathInterpolator
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/** One launchable activity, with its icon already rendered into an iOS-style squircle. */
data class SpringboardApp(
    val label: String,
    val packageName: String,
    val className: String,
    val icon: Bitmap,
    val installTime: Long,
    val updateTime: Long,
    val category: String
) {
    val key: String get() = "$packageName/$className"
}

/** Small shared UI helpers (kept in one object to avoid clashing with library extensions). */
object Sb {
    fun dp(context: Context, value: Float): Int =
        (value * context.resources.displayMetrics.density + 0.5f).toInt()

    fun dpf(context: Context, value: Float): Float = value * context.resources.displayMetrics.density

    /** iOS-like "ease out" used for most transitions. */
    val EASE_OUT = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    /** Gentle overshoot that feels close to UIKit's default spring. */
    val SPRING = PathInterpolator(0.3f, 1.25f, 0.5f, 1f)

    val EASE_IN = PathInterpolator(0.55f, 0f, 0.75f, 0.2f)

    const val IOS_BLUE = 0xFF0A84FF.toInt()
    const val IOS_RED = 0xFFFF453A.toInt()
    const val IOS_GREEN = 0xFF30D158.toInt()
    const val IOS_ORANGE = 0xFFFF9F0A.toInt()
    const val IOS_PURPLE = 0xFF5E5CE6.toInt()

    fun frosted(context: Context, radiusDp: Float, fill: Int = 0x2EFFFFFF, stroke: Int = 0x1FFFFFFF): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dpf(context, radiusDp)
            setStroke(max(1, dp(context, 0.7f)), stroke)
        }

    fun round(color: Int, radiusPx: Float): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusPx
    }

    fun circle(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    fun font(weight: Int): Typeface = when {
        Build.VERSION.SDK_INT >= 28 -> Typeface.create(Typeface.DEFAULT, weight, false)
        weight >= 650 -> Typeface.DEFAULT_BOLD
        weight >= 500 -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        weight <= 300 -> Typeface.create("sans-serif-light", Typeface.NORMAL)
        else -> Typeface.DEFAULT
    }
}

/** Persists the user's Home Screen layout. */
class SpringboardStore(context: Context) {
    private val prefs = context.getSharedPreferences("iphone_launcher", Context.MODE_PRIVATE)

    private fun list(key: String): List<String> =
        prefs.getString(key, null)?.split('|')?.filter { it.isNotBlank() } ?: emptyList()

    private fun putList(key: String, value: List<String>) {
        prefs.edit().putString(key, value.joinToString("|")).apply()
    }

    var homeOrder: List<String>
        get() = list("home_order")
        set(value) = putList("home_order", value)

    val hasDock: Boolean get() = prefs.contains("dock_apps")

    var dock: List<String>
        get() = list("dock_apps")
        set(value) = putList("dock_apps", value)

    var hidden: Set<String>
        get() = prefs.getStringSet("hidden_apps", emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet("hidden_apps", HashSet(value)).apply()

    var wallpaperUri: String?
        get() = prefs.getString("wallpaper_uri", null)
        set(value) = prefs.edit().apply { if (value == null) remove("wallpaper_uri") else putString("wallpaper_uri", value) }.apply()

    /** null = follow the automatic device-tier detection. */
    var reduceGlass: Boolean?
        get() = if (prefs.contains("reduce_glass")) prefs.getBoolean("reduce_glass", false) else null
        set(value) = prefs.edit().apply { if (value == null) remove("reduce_glass") else putBoolean("reduce_glass", value) }.apply()

    fun launchCounts(): Map<String, Int> =
        prefs.getString("launch_counts", null)
            ?.split(';')
            ?.mapNotNull { entry ->
                val i = entry.lastIndexOf('=')
                if (i <= 0) null else entry.substring(0, i) to (entry.substring(i + 1).toIntOrNull() ?: 0)
            }
            ?.toMap() ?: emptyMap()

    fun recordLaunch(key: String) {
        val counts = launchCounts().toMutableMap()
        counts[key] = (counts[key] ?: 0) + 1
        val trimmed = counts.entries.sortedByDescending { it.value }.take(80)
        prefs.edit().putString("launch_counts", trimmed.joinToString(";") { "${it.key}=${it.value}" }).apply()
    }
}

/** Groups apps the way the iOS App Library does. */
object SpringboardCategories {
    const val SUGGESTIONS = "Suggestions"
    const val RECENT = "Recently Added"
    const val SOCIAL = "Social"
    const val ENTERTAINMENT = "Entertainment"
    const val PRODUCTIVITY = "Productivity & Finance"
    const val CREATIVITY = "Creativity"
    const val SHOPPING = "Shopping & Food"
    const val TRAVEL = "Travel"
    const val INFO = "Information & Reading"
    const val HEALTH = "Health & Fitness"
    const val GAMES = "Games"
    const val UTILITIES = "Utilities"
    const val OTHER = "Other"

    val ORDER = listOf(SOCIAL, ENTERTAINMENT, PRODUCTIVITY, CREATIVITY, SHOPPING, TRAVEL, INFO, HEALTH, GAMES, UTILITIES, OTHER)

    private val rules: List<Pair<String, List<String>>> = listOf(
        UTILITIES to listOf("settings", "clock", "calculator", "calc", "files", "filemanager", "file manager", "dialer",
            "contacts", "phone", "mms", "messaging", "messages", "browser", "chrome", "compass", "recorder", "flashlight",
            "weather", "security", "cleaner", "launcher", "keyboard", "vpn", "authenticator", "sim toolkit", "stk",
            "fmradio", "radio", "backup", "theme", "wallet", "thememanager"),
        SOCIAL to listOf("whatsapp", "instagram", "telegram", "facebook", "messenger", "twitter", "x.android", "tiktok",
            "musically", "snapchat", "line", "discord", "signal", "threads", "linkedin", "wechat", "reddit", "pinterest",
            "michat", "viber", "skype", "zalo", "kakao"),
        ENTERTAINMENT to listOf("youtube", "netflix", "spotify", "music", "video", "player", "vidio", "disney", "hotstar",
            "prime", "joox", "soundcloud", "podcast", "twitch", "wetv", "iqiyi", "viu", "mxtech", "vlc", "anime", "tv"),
        CREATIVITY to listOf("camera", "photo", "gallery", "snapseed", "lightroom", "picsart", "capcut", "canva", "editor",
            "inshot", "vsco", "meitu", "kinemaster", "studio", "draw", "sketch"),
        PRODUCTIVITY to listOf("docs", "sheets", "slides", "office", "word", "excel", "powerpoint", "mail", "gmail", "outlook",
            "drive", "calendar", "notes", "keep", "notion", "evernote", "zoom", "meet", "teams", "slack", "bank", "bca",
            "mandiri", "bri", "bni", "dana", "ovo", "gopay", "paypal", "jenius", "livin", "finance", "invest", "bibit",
            "ajaib", "pdf", "scanner", "translate", "classroom", "dropbox", "onedrive", "authenticator"),
        SHOPPING to listOf("shopee", "tokopedia", "lazada", "blibli", "bukalapak", "amazon", "zalora", "alfagift",
            "gofood", "grabfood", "shopeefood", "food", "mcdonald", "kfc", "starbucks", "shop", "store", "mart", "temu",
            "aliexpress", "tiket"),
        TRAVEL to listOf("maps", "waze", "gojek", "grab", "maxim", "indrive", "uber", "traveloka", "agoda", "booking",
            "airbnb", "kai", "pegipegi", "flight", "transit", "trip"),
        INFO to listOf("news", "kompas", "detik", "tribun", "medium", "kindle", "books", "wattpad", "quora", "wikipedia",
            "read", "magazine", "quran", "bible"),
        HEALTH to listOf("health", "fit", "strava", "halodoc", "alodokter", "workout", "step", "sleep", "mi fitness",
            "wear", "samsung.health", "mihealth"),
        GAMES to listOf("game", "games", "mobile.legends", "mobilelegends", "pubg", "freefire", "dts.freefire", "garena",
            "roblox", "minecraft", "genshin", "honkai", "clash", "supercell", "candy", "chess", "moonton", "tencent.ig")
    )

    fun classify(packageName: String, label: String, info: ApplicationInfo?): String {
        val text = "$packageName $label".lowercase(Locale.ROOT)
        if (info != null) {
            @Suppress("DEPRECATION")
            if ((info.flags and ApplicationInfo.FLAG_IS_GAME) != 0) return GAMES
            if (Build.VERSION.SDK_INT >= 26) {
                when (info.category) {
                    ApplicationInfo.CATEGORY_GAME -> return GAMES
                    ApplicationInfo.CATEGORY_SOCIAL -> return SOCIAL
                    ApplicationInfo.CATEGORY_AUDIO, ApplicationInfo.CATEGORY_VIDEO -> return ENTERTAINMENT
                    ApplicationInfo.CATEGORY_IMAGE -> return CREATIVITY
                    ApplicationInfo.CATEGORY_NEWS -> return INFO
                    ApplicationInfo.CATEGORY_MAPS -> return TRAVEL
                    ApplicationInfo.CATEGORY_PRODUCTIVITY -> return PRODUCTIVITY
                }
            }
        }
        for ((category, words) in rules) {
            if (words.any { text.contains(it) }) return category
        }
        return OTHER
    }
}

/** Device-tier detection. Helio G85 (MT6769) and similar chips get the lightweight glass profile. */
object SpringboardPerf {
    private val lowEndChips = listOf("mt6769", "mt6768", "mt6765", "mt6762", "mt6761", "mt6785", "mt6833", "helio", "sdm439", "sdm450", "sm6115", "ums512", "t606", "t610", "t612", "t616")

    fun isLowEnd(context: Context): Boolean {
        val soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else ""
        val hw = listOf(Build.HARDWARE, Build.BOARD, Build.DEVICE, soc).joinToString(" ").lowercase(Locale.ROOT)
        if (lowEndChips.any { hw.contains(it) }) return true
        val am = context.getSystemService(ActivityManager::class.java) ?: return false
        if (am.isLowRamDevice) return true
        val mem = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mem)
        return mem.totalMem in 1 until 5_000_000_000L
    }
}

/** Applies the launcher's Liquid Glass recipe. The "lite" profile is tuned for Mali-G52 class GPUs. */
fun LiquidGlassView.applySpringboardGlass(radiusPx: Float, lite: Boolean, glassMaterial: GlassMaterial = GlassMaterial.CLEAR) {
    val d = context.resources.displayMetrics.density
    enableDynamicBackground = false      // no continuous redraw loop: the wallpaper behind is static
    collectFrameStats = false
    useShaderPipeline = true
    useHardwareBlurWhenPossible = true
    material = glassMaterial
    cornerRadius = radiusPx
    blurAmount = if (lite) 0.05f else 0.065f
    saturation = 150f
    refractionHeight = 10f * d
    bevelWidth = 18f * d
    enableEdgeHighlight = true
    edgeHighlightOpacity = 70f
    enableAdaptiveTint = false
    enableShadow = false
    enablePressEffect = false
    highQualityBlur = false
    enableSensorHighlight = !lite         // the gyro listener forces a redraw on every sensor tick
    enableChromaticAberration = !lite
    enableChromaticDispersion = false
    dispersionStrength = if (lite) 0f else 0.06f
    globalDownsampleFactor = if (lite) 0.5f else 0.75f
    downsampleScale = if (lite) 3 else 2
    setGlassTint(0xFFDDE4FF.toInt(), 0.10f)
}

/** Renders any launcher icon into an iOS continuous-corner squircle at a fixed pixel size. */
class SpringboardIconFactory(private val sizePx: Int) {
    private val shape: Path = squircle(sizePx.toFloat())

    fun render(drawable: Drawable): Bitmap {
        val content = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(content)
        if (Build.VERSION.SDK_INT >= 26 && drawable is AdaptiveIconDrawable) {
            val inset = (sizePx * 0.25f).toInt()
            val bounds = Rect(-inset, -inset, sizePx + inset, sizePx + inset)
            val bg = drawable.background
            if (bg != null) { bg.bounds = bounds; bg.draw(canvas) } else canvas.drawColor(Color.WHITE)
            drawable.foreground?.let { it.bounds = bounds; it.draw(canvas) }
        } else {
            drawable.setBounds(0, 0, sizePx, sizePx)
            drawable.draw(canvas)
            if (!isFullBleed(content)) {
                content.eraseColor(Color.WHITE)
                val pad = (sizePx * 0.15f).toInt()
                drawable.setBounds(pad, pad, sizePx - pad, sizePx - pad)
                drawable.draw(canvas)
            }
        }
        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(content, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        Canvas(out).drawPath(shape, paint)
        content.recycle()
        return out
    }

    private fun isFullBleed(bmp: Bitmap): Boolean {
        val m = sizePx / 2
        val e = (sizePx * 0.04f).toInt().coerceAtLeast(1)
        val points = listOf(e to m, sizePx - 1 - e to m, m to e, m to sizePx - 1 - e)
        return points.all { (x, y) -> Color.alpha(bmp.getPixel(x, y)) > 240 }
    }

    companion object {
        fun squircle(size: Float, exponent: Double = 5.0): Path {
            val path = Path()
            val r = size / 2f
            val steps = 120
            for (i in 0..steps) {
                val t = 2 * PI * i / steps
                val c = cos(t)
                val s = sin(t)
                val x = r + r * sign(c) * abs(c).pow(2.0 / exponent)
                val y = r + r * sign(s) * abs(s).pow(2.0 / exponent)
                if (i == 0) path.moveTo(x.toFloat(), y.toFloat()) else path.lineTo(x.toFloat(), y.toFloat())
            }
            path.close()
            return path
        }
    }
}

/** Loads launchable apps off the main thread, reusing already-rendered icons when nothing changed. */
object SpringboardLoader {
    fun load(context: Context, factory: SpringboardIconFactory, previous: Map<String, SpringboardApp>): List<SpringboardApp> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val ownPackage = context.packageName
        val ownLauncher = "com.kerenpandi.desktop.MainActivity"
        return pm.queryIntentActivities(intent, 0).mapNotNull { resolve ->
            runCatching {
                val ai = resolve.activityInfo
                if (ai.packageName == ownPackage && ai.name == ownLauncher) return@runCatching null
                val key = "${ai.packageName}/${ai.name}"
                val pkgInfo = runCatching { pm.getPackageInfo(ai.packageName, 0) }.getOrNull()
                val updated = pkgInfo?.lastUpdateTime ?: 0L
                val label = resolve.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: ai.packageName
                val old = previous[key]
                val icon = if (old != null && old.updateTime == updated && !old.icon.isRecycled) old.icon
                else factory.render(resolve.loadIcon(pm))
                SpringboardApp(
                    label = label,
                    packageName = ai.packageName,
                    className = ai.name,
                    icon = icon,
                    installTime = pkgInfo?.firstInstallTime ?: 0L,
                    updateTime = updated,
                    category = SpringboardCategories.classify(ai.packageName, label, ai.applicationInfo)
                )
            }.getOrNull()
        }.distinctBy { it.key }.sortedBy { it.label.lowercase(Locale.getDefault()) }
    }
}

/** Tiny CPU blur used once per wallpaper to produce the frosted App Library / Today / overlay backdrop. */
object SpringboardBlur {
    fun blurredCopy(src: Bitmap, targetWidth: Int = 96, radius: Int = 5, dim: Float = 0.22f): Bitmap {
        val w = targetWidth.coerceAtMost(src.width).coerceAtLeast(1)
        val h = max(1, (src.height * (w.toFloat() / src.width)).toInt())
        val small = Bitmap.createScaledBitmap(src, w, h, true)
        val a = IntArray(w * h)
        small.getPixels(a, 0, w, 0, 0, w, h)
        if (small !== src) small.recycle()
        val b = IntArray(w * h)
        repeat(3) {
            pass(a, b, w, h, radius, true)
            pass(b, a, w, h, radius, false)
        }
        val keep = 1f - dim
        for (i in a.indices) {
            val c = a[i]
            var r = ((c shr 16) and 0xFF).toFloat()
            var g = ((c shr 8) and 0xFF).toFloat()
            var bl = (c and 0xFF).toFloat()
            val l = 0.299f * r + 0.587f * g + 0.114f * bl
            r = (l + (r - l) * 1.25f) * keep
            g = (l + (g - l) * 1.25f) * keep
            bl = (l + (bl - l) * 1.25f) * keep
            a[i] = Color.rgb(r.toInt().coerceIn(0, 255), g.toInt().coerceIn(0, 255), bl.toInt().coerceIn(0, 255))
        }
        return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun idx(horizontal: Boolean, line: Int, k: Int, w: Int) = if (horizontal) line * w + k else k * w + line

    private fun pass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val len = if (horizontal) w else h
        val lines = if (horizontal) h else w
        val div = 2 * r + 1
        for (line in 0 until lines) {
            var sr = 0; var sg = 0; var sb = 0
            for (i in -r..r) {
                val c = src[idx(horizontal, line, i.coerceIn(0, len - 1), w)]
                sr += (c shr 16) and 0xFF; sg += (c shr 8) and 0xFF; sb += c and 0xFF
            }
            for (i in 0 until len) {
                dst[idx(horizontal, line, i, w)] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val outC = src[idx(horizontal, line, (i - r).coerceIn(0, len - 1), w)]
                val inC = src[idx(horizontal, line, (i + r + 1).coerceIn(0, len - 1), w)]
                sr += ((inC shr 16) and 0xFF) - ((outC shr 16) and 0xFF)
                sg += ((inC shr 8) and 0xFF) - ((outC shr 8) and 0xFF)
                sb += (inC and 0xFF) - (outC and 0xFF)
            }
        }
    }
}
