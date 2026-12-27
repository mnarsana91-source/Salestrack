package com.salestrack.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.widget.Toast
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToLong

private val LocalQcDark = staticCompositionLocalOf { false }

data class PriceItem(
    val code: String,
    val name: String,
    val category: String,
    val basic: Double,
    val mrp: Double,
    val gstPercent: Double = 18.0,
    val isCustom: Boolean = false
) {
    val searchTokens: String
        get() = "$name $code $category".lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), " ").trim()
    val compactSearch: String
        get() = "$name $code $category".lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "")
}

data class QuoteLine(
    val id: Long,
    val product: PriceItem,
    val discountPercent: Double,
    val qty: Int
) {
    val unitBasic: Double get() = product.basic
    val discountPerUnit: Double get() = unitBasic * (discountPercent / 100.0)
    val netUnitBasic: Double get() = unitBasic - discountPerUnit
    val lineTaxableBasic: Double get() = netUnitBasic * qty
    val lineGstAmount: Double get() = lineTaxableBasic * (product.gstPercent / 100.0)
    val lineTotalInclGst: Double get() = lineTaxableBasic + lineGstAmount
}

data class SavedQuotation(
    val id: String,
    val quoteRef: String,
    val dateStr: String,
    val customerCompany: String,
    val customerName: String,
    val customerPhone: String,
    val dealerName: String,
    val deliveryWeeks: String,
    val validityDays: String,
    val extraRemarks: String,
    val lines: List<QuoteLine>
) {
    val totalNetBasic: Double get() = lines.sumOf { it.lineTaxableBasic }
    val totalGst: Double get() = lines.sumOf { it.lineGstAmount }
    val grandTotal: Double get() = lines.sumOf { it.lineTotalInclGst }
}

private const val PREFS_NAME = "discount_calc_prefs"
private const val KEY_CUSTOM_PRODUCTS = "custom_products_json"
private const val KEY_QUOTE_SEQ = "quote_seq"
private const val KEY_QUOTE_HISTORY = "quote_history_json"

private const val COMPANY_NAME = "Gunnebo India Private Limited"
private const val COMPANY_TAGLINE = "For a Safer World  •  Safe Storage Solutions"
private const val COMPANY_BRANDS = "Gunnebo  |  Steelage (Since 1932)  |  Chubbsafes  |  Hamilton"
private const val COMPANY_WEBSITE = "www.steelage.com"
private const val COMPANY_ADDRESS = "Unit No. 102, 1st Floor, Akruti SMC, LBS Marg, Khopat, Thane (W) - 400 601, Maharashtra, India."
private const val SIGNATORY_NAME = "Mitul Narsana"
private const val SIGNATORY_ROLE = "Channel Sales - Mumbai"
private const val SIGNATORY_PHONE = "+91 9987999925"
private const val SIGNATORY_EMAIL = "mitul.narsana@gunnebo.com"

fun loadAllProducts(context: Context): List<PriceItem> {
    val list = mutableListOf<PriceItem>()
    try {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val customJson = prefs.getString(KEY_CUSTOM_PRODUCTS, "[]") ?: "[]"
        val cArr = JSONArray(customJson)
        for (i in 0 until cArr.length()) {
            val obj = cArr.getJSONObject(i)
            list.add(
                PriceItem(
                    code = obj.getString("code"),
                    name = obj.getString("name"),
                    category = obj.optString("category", "Custom Item"),
                    basic = obj.getDouble("basic"),
                    mrp = obj.getDouble("mrp"),
                    gstPercent = obj.optDouble("gstPercent", 18.0),
                    isCustom = true
                )
            )
        }
    } catch (_: Exception) {}

    try {
        val jsonStr = context.assets.open("pricelist.json").bufferedReader().use { it.readText() }
        val arr = JSONArray(jsonStr)
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val basic = obj.getDouble("basic")
            val mrp = obj.getDouble("mrp")
            val derivedGst = if (basic > 0) kotlin.math.round(((mrp / basic) - 1.0) * 100.0) else 18.0
            list.add(
                PriceItem(
                    code = obj.getString("code"),
                    name = obj.getString("name"),
                    category = obj.optString("category", "Standard"),
                    basic = basic,
                    mrp = mrp,
                    gstPercent = if (derivedGst > 0) derivedGst else 18.0,
                    isCustom = false
                )
            )
        }
    } catch (_: Exception) {}
    return list
}

fun saveCustomProduct(context: Context, item: PriceItem) {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val existing = JSONArray(prefs.getString(KEY_CUSTOM_PRODUCTS, "[]") ?: "[]")
    val obj = JSONObject().apply {
        put("code", item.code)
        put("name", item.name)
        put("category", item.category)
        put("basic", item.basic)
        put("mrp", item.mrp)
        put("gstPercent", item.gstPercent)
    }
    val updated = JSONArray()
    updated.put(obj)
    for (i in 0 until existing.length()) {
        updated.put(existing.getJSONObject(i))
    }
    prefs.edit().putString(KEY_CUSTOM_PRODUCTS, updated.toString()).apply()
}

fun deleteCustomProduct(context: Context, item: PriceItem) {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val existing = JSONArray(prefs.getString(KEY_CUSTOM_PRODUCTS, "[]") ?: "[]")
    val updated = JSONArray()
    var removed = false
    for (i in 0 until existing.length()) {
        val o = existing.getJSONObject(i)
        if (!removed && o.getString("code") == item.code && o.getString("name") == item.name) {
            removed = true
        } else {
            updated.put(o)
        }
    }
    prefs.edit().putString(KEY_CUSTOM_PRODUCTS, updated.toString()).apply()
}

// ==========================================
// QUOTATION HISTORY STORAGE
// ==========================================
fun loadQuotationHistory(context: Context): List<SavedQuotation> {
    val result = mutableListOf<SavedQuotation>()
    try {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = JSONArray(prefs.getString(KEY_QUOTE_HISTORY, "[]") ?: "[]")
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val linesArr = o.getJSONArray("lines")
            val lines = mutableListOf<QuoteLine>()
            for (j in 0 until linesArr.length()) {
                val lo = linesArr.getJSONObject(j)
                val po = lo.getJSONObject("product")
                val prod = PriceItem(
                    code = po.getString("code"),
                    name = po.getString("name"),
                    category = po.optString("category", "Standard"),
                    basic = po.getDouble("basic"),
                    mrp = po.getDouble("mrp"),
                    gstPercent = po.optDouble("gstPercent", 18.0),
                    isCustom = po.optBoolean("isCustom", false)
                )
                lines.add(
                    QuoteLine(
                        id = lo.optLong("id", System.currentTimeMillis() + j),
                        product = prod,
                        discountPercent = lo.getDouble("discountPercent"),
                        qty = lo.getInt("qty")
                    )
                )
            }
            result.add(
                SavedQuotation(
                    id = o.getString("id"),
                    quoteRef = o.getString("quoteRef"),
                    dateStr = o.getString("dateStr"),
                    customerCompany = o.getString("customerCompany"),
                    customerName = o.optString("customerName", ""),
                    customerPhone = o.optString("customerPhone", ""),
                    dealerName = o.optString("dealerName", ""),
                    deliveryWeeks = o.optString("deliveryWeeks", "2-3"),
                    validityDays = o.optString("validityDays", "15"),
                    extraRemarks = o.optString("extraRemarks", ""),
                    lines = lines
                )
            )
        }
    } catch (_: Exception) {}
    return result
}

fun upsertQuotationHistory(context: Context, quote: SavedQuotation) {
    val current = loadQuotationHistory(context).toMutableList()
    val existingIdx = current.indexOfFirst { it.id == quote.id }
    if (existingIdx >= 0) {
        current[existingIdx] = quote
    } else {
        current.add(0, quote)
    }
    val arr = JSONArray()
    for (q in current) {
        val linesArr = JSONArray()
        for (l in q.lines) {
            val po = JSONObject().apply {
                put("code", l.product.code)
                put("name", l.product.name)
                put("category", l.product.category)
                put("basic", l.product.basic)
                put("mrp", l.product.mrp)
                put("gstPercent", l.product.gstPercent)
                put("isCustom", l.product.isCustom)
            }
            val lo = JSONObject().apply {
                put("id", l.id)
                put("product", po)
                put("discountPercent", l.discountPercent)
                put("qty", l.qty)
            }
            linesArr.put(lo)
        }
        val qo = JSONObject().apply {
            put("id", q.id)
            put("quoteRef", q.quoteRef)
            put("dateStr", q.dateStr)
            put("customerCompany", q.customerCompany)
            put("customerName", q.customerName)
            put("customerPhone", q.customerPhone)
            put("dealerName", q.dealerName)
            put("deliveryWeeks", q.deliveryWeeks)
            put("validityDays", q.validityDays)
            put("extraRemarks", q.extraRemarks)
            put("lines", linesArr)
        }
        arr.put(qo)
    }
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_QUOTE_HISTORY, arr.toString())
        .apply()
}

fun deleteQuotationFromHistory(context: Context, quoteId: String) {
    val remaining = loadQuotationHistory(context).filterNot { it.id == quoteId }
    val arr = JSONArray()
    for (q in remaining) {
        val linesArr = JSONArray()
        for (l in q.lines) {
            val po = JSONObject().apply {
                put("code", l.product.code)
                put("name", l.product.name)
                put("category", l.product.category)
                put("basic", l.product.basic)
                put("mrp", l.product.mrp)
                put("gstPercent", l.product.gstPercent)
                put("isCustom", l.product.isCustom)
            }
            linesArr.put(JSONObject().apply {
                put("id", l.id)
                put("product", po)
                put("discountPercent", l.discountPercent)
                put("qty", l.qty)
            })
        }
        arr.put(JSONObject().apply {
            put("id", q.id)
            put("quoteRef", q.quoteRef)
            put("dateStr", q.dateStr)
            put("customerCompany", q.customerCompany)
            put("customerName", q.customerName)
            put("customerPhone", q.customerPhone)
            put("dealerName", q.dealerName)
            put("deliveryWeeks", q.deliveryWeeks)
            put("validityDays", q.validityDays)
            put("extraRemarks", q.extraRemarks)
            put("lines", linesArr)
        })
    }
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_QUOTE_HISTORY, arr.toString())
        .apply()
}

fun nextQuoteRef(context: Context): String {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val seq = prefs.getInt(KEY_QUOTE_SEQ, 100) + 1
    prefs.edit().putInt(KEY_QUOTE_SEQ, seq).apply()
    return "GIPL/MUM/${SimpleDateFormat("yyyyMM", Locale.US).format(Date())}/$seq"
}

fun searchProducts(allItems: List<PriceItem>, query: String): List<PriceItem> {
    val trimmed = query.trim().lowercase(Locale.US)
    if (trimmed.isEmpty()) return emptyList()
    val queryTokens = trimmed.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
    val compactQuery = trimmed.replace(Regex("[^a-z0-9]+"), "")
    if (queryTokens.isEmpty() && compactQuery.isEmpty()) return emptyList()

    return allItems.filter { item ->
        val allTokensMatch = queryTokens.all { tok ->
            item.searchTokens.contains(tok) || item.compactSearch.contains(tok)
        }
        allTokensMatch || (compactQuery.length >= 2 && item.compactSearch.contains(compactQuery))
    }
}

fun formatInr(amount: Double): String {
    val nf = NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN"))
    nf.maximumFractionDigits = 2
    nf.minimumFractionDigits = 0
    return "₹" + nf.format(amount)
}

fun formatPlainInr(amount: Double): String {
    val nf = NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN"))
    nf.maximumFractionDigits = 2
    nf.minimumFractionDigits = 2
    return "Rs. " + nf.format(amount)
}

class QuoteCalcActivity : AppCompatActivity() {
    private lateinit var rootFrame: FrameLayout
    private lateinit var appLock: AppLockManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        appLock = AppLockManager(this)
        val isDark = intent.getBooleanExtra("is_dark", false)
        appLock.setTheme(isDark)
        appLock.applyWindowSecurity()

        val initialScreen = intent.getIntExtra("open_screen", 2).coerceIn(0, 5)
        val prefillDealer = intent.getStringExtra("prefill_dealer_name").orEmpty()
        val loadQuoteId = intent.getStringExtra("load_quote_id").orEmpty()
        val dealers = QuoteCalcBridge.parseDealers(intent.getStringExtra("dealers_json"))
        val linkedQuoteIds = try {
            val arr = org.json.JSONArray(intent.getStringExtra("linked_quote_ids_json") ?: "[]")
            (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }.toSet()
        } catch (_: Exception) { emptySet() }

        val sysBg = if (isDark) android.graphics.Color.parseColor("#0F172A") else android.graphics.Color.WHITE
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !isDark
        controller.isAppearanceLightNavigationBars = !isDark

        var imeOpenState by mutableStateOf(false)
        rootFrame = FrameLayout(this).apply { setBackgroundColor(sysBg) }
        val composeView = ComposeView(this).apply {
            setContent {
                QuoteCalcTheme(darkTheme = isDark) {
                    Surface(Modifier.fillMaxSize()) {
                        Root(
                            initialScreen = initialScreen,
                            prefillDealerName = prefillDealer,
                            initialLoadQuoteId = loadQuoteId,
                            salesTrackDealers = dealers,
                            linkedQuoteIds = linkedQuoteIds,
                            imeOpen = imeOpenState,
                            onBeforeExternalShare = { appLock.suppressNextAutoLock() },
                            onBackToSalesTrack = { finish() },
                            onSendToFollowup = { quote ->
                                QuoteCalcBridge.enqueueQuoteFollowup(this@QuoteCalcActivity, quote)
                                setResult(RESULT_OK)
                                finish()
                            }
                        )
                    }
                }
            }
        }
        rootFrame.addView(
            composeView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(rootFrame)

        ViewCompat.setOnApplyWindowInsetsListener(rootFrame) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            imeOpenState = insets.isVisible(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    override fun onStart() {
        super.onStart()
        // Never double-lock on initial launch from already-unlocked MainActivity;
        // still locks if returning from background (>2.5s) while not launching PDF/share.
        appLock.onAppStart(rootFrame, coldStart = false)
    }

    override fun onStop() {
        super.onStop()
        appLock.onAppStop()
    }
}

// Official Gunnebo & Steelage Brand Palette (White-first, restrained blue accents)
private val GunneboDeepBlue = Color(0xFF05528A) // Official Steelage dark blue
private val GunneboBlue = Color(0xFF007AB8)     // Restrained corporate blue
private val GunneboMidBlue = Color(0xFF0089C4)  // Mid corporate blue
private val GunneboSky = Color(0xFF0090D4)      // Exact official Gunnebo "G." logo blue
private val GunneboIce = Color(0xFFF0F7FC)      // Whisper-soft blue tint
private val GunneboMist = Color(0xFFFAFBFD)     // Clean airy off-white canvas

@Composable
fun QuoteCalcTheme(darkTheme: Boolean = false, content: @Composable () -> Unit) {
    val scheme = if (darkTheme) darkColorScheme(
        primary = Color(0xFF38BDF8),
        onPrimary = Color(0xFF042238),
        primaryContainer = Color(0xFF10334F),
        onPrimaryContainer = Color(0xFFE1F2FE),
        secondary = Color(0xFF0090D4),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFF16324A),
        onSecondaryContainer = Color(0xFFE1F0FC),
        background = Color(0xFF0F172A),
        onBackground = Color(0xFFF1F5F9),
        surface = Color(0xFF0F172A),
        onSurface = Color(0xFFF1F5F9),
        surfaceVariant = Color(0xFF1E293B),
        onSurfaceVariant = Color(0xFF94A3B8),
        surfaceContainerHighest = Color(0xFF162133),
        outline = Color(0xFF334155)
    ) else lightColorScheme(
        primary = GunneboDeepBlue,
        onPrimary = Color.White,
        primaryContainer = GunneboIce,
        onPrimaryContainer = GunneboDeepBlue,
        secondary = GunneboSky,
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFEBF5FC),
        onSecondaryContainer = GunneboDeepBlue,
        background = Color.White,
        onBackground = Color(0xFF0F172A),
        surface = Color.White,
        onSurface = Color(0xFF0F172A),
        surfaceVariant = Color(0xFFF1F5F9),
        onSurfaceVariant = Color(0xFF475569),
        surfaceContainerHighest = Color.White,
        outline = Color(0xFFCBD5E1)
    )
    CompositionLocalProvider(LocalQcDark provides darkTheme) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

@Composable
fun BrandHeaderBadge(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Image(
            painterResource(R.drawable.gunnebo_g_logo),
            contentDescription = "Gunnebo Official G Logo",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(8.dp))
        )
        Box(
            Modifier
                .width(1.dp)
                .height(32.dp)
                .background(Color(0xFFCBD5E1))
        )
        Image(
            painterResource(R.drawable.steelage_chubb_logo),
            contentDescription = "Steelage & Chubbsafes Official Logo",
            contentScale = ContentScale.Fit,
            modifier = Modifier.height(36.dp)
        )
    }
}

@Composable
fun Root(
    initialScreen: Int = 2,
    prefillDealerName: String = "",
    initialLoadQuoteId: String = "",
    salesTrackDealers: List<SalesTrackDealer> = emptyList(),
    linkedQuoteIds: Set<String> = emptySet(),
    imeOpen: Boolean = false,
    onBeforeExternalShare: () -> Unit = {},
    onBackToSalesTrack: () -> Unit = {},
    onSendToFollowup: (SavedQuotation) -> Unit = {}
) {
    val context = LocalContext.current
    var priceList by remember { mutableStateOf(loadAllProducts(context)) }
    var quoteHistory by remember { mutableStateOf(loadQuotationHistory(context)) }

    val initialQuote = remember(initialLoadQuoteId) {
        if (initialLoadQuoteId.isNotBlank()) quoteHistory.firstOrNull { it.id == initialLoadQuoteId } else null
    }
    var selectedScreen by remember { mutableStateOf(if (initialQuote != null) 2 else initialScreen) }
    var previousScreen by remember { mutableStateOf(selectedScreen) }
    var preselectedProduct by remember { mutableStateOf<PriceItem?>(null) }
    var preselectedUseMrp by remember { mutableStateOf(false) }
    var editingQuotation by remember { mutableStateOf<SavedQuotation?>(initialQuote) }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    BackHandler(enabled = drawerState.isOpen || selectedScreen != initialScreen) {
        if (drawerState.isOpen) {
            scope.launch { drawerState.close() }
        } else {
            selectedScreen = initialScreen
        }
    }

    fun navigateTo(index: Int) {
        if (index != selectedScreen) {
            previousScreen = selectedScreen
            selectedScreen = index
        }
    }

    val menuItems = listOf(
        Triple("Calculator", "Standard calculator", "∑"),
        Triple("Discount & GST", "Product lookup, discount & GST", "%"),
        Triple(
            "Make Quotation",
            if (editingQuotation != null) "Editing ${editingQuotation!!.quoteRef}" else "Create & share branded quote",
            "Q"
        ),
        Triple("Quotation History", "${quoteHistory.size} saved quotes • View & edit", "H"),
        Triple("Price List & Add Item", "${priceList.size} items • Add custom products", "₹"),
        Triple("Unit Converter", "MM, Inch, CM & Feet", "⇄")
    )

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest
            ) {
                // Clean White Drawer Header with Official Gunnebo "G." & Steelage/Chubbsafes Logos
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Color.White)
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BrandHeaderBadge()
                    Column {
                        Text(
                            "Gunnebo QuoteCalc",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF0F172A)
                        )
                        Text(
                            "$SIGNATORY_NAME • $SIGNATORY_ROLE",
                            fontSize = 11.sp,
                            color = Color(0xFF475569)
                        )
                    }
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(GunneboSky)
                )
                Spacer(Modifier.height(10.dp))
                menuItems.forEachIndexed { index, (title, subtitle, iconChar) ->
                    val isSelected = selectedScreen == index
                    val iconBg by animateColorAsState(
                        targetValue = if (isSelected) GunneboDeepBlue else MaterialTheme.colorScheme.surfaceVariant,
                        animationSpec = tween(250),
                        label = "nav_icon_bg"
                    )
                    val iconFg by animateColorAsState(
                        targetValue = if (isSelected) Color.White else GunneboDeepBlue,
                        animationSpec = tween(250),
                        label = "nav_icon_fg"
                    )
                    NavigationDrawerItem(
                        icon = {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(iconBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    iconChar,
                                    color = iconFg,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp
                                )
                            }
                        },
                        label = {
                            Column {
                                Text(
                                    title,
                                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    subtitle,
                                    fontSize = 11.sp,
                                    color = if (isSelected)
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    else
                                        MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        },
                        selected = isSelected,
                        onClick = {
                            navigateTo(index)
                            scope.launch { drawerState.close() }
                        },
                        colors = NavigationDrawerItemDefaults.colors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedTextColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            unselectedContainerColor = Color.Transparent
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                    Spacer(Modifier.height(4.dp))
                }
                Spacer(Modifier.weight(1f))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                NavigationDrawerItem(
                    icon = {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF0D7A70).copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("←", color = Color(0xFF0D7A70), fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                        }
                    },
                    label = { Text("Back to SalesTrack", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color(0xFF0D7A70)) },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onBackToSalesTrack()
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).padding(vertical = 8.dp)
                )
            }
        }
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(if (LocalQcDark.current) MaterialTheme.colorScheme.background else GunneboMist)
        ) {
            // Clean White Top App Bar with Official Logos & Subtle Blue Accent Line
            val barBg = if (LocalQcDark.current) MaterialTheme.colorScheme.surfaceContainerHighest else Color.White
            val barText = if (LocalQcDark.current) MaterialTheme.colorScheme.onSurface else Color(0xFF0F172A)
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(barBg)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalIconButton(
                    onClick = onBackToSalesTrack,
                    shape = RoundedCornerShape(10.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = Color(0xFF0D7A70).copy(alpha = 0.12f),
                        contentColor = if (LocalQcDark.current) Color(0xFF5EEAD4) else Color(0xFF0D7A70)
                    )
                ) {
                    Text("←", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                }
                Spacer(Modifier.width(6.dp))
                FilledTonalIconButton(
                    onClick = { scope.launch { drawerState.open() } },
                    shape = RoundedCornerShape(10.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = if (LocalQcDark.current) Color(0xFF1E293B) else Color(0xFFF1F5F9),
                        contentColor = barText
                    )
                ) {
                    Text("☰", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(8.dp))
                Image(
                    painterResource(R.drawable.gunnebo_g_logo),
                    contentDescription = "Gunnebo Official G Logo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(6.dp))
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    AnimatedContent(
                        targetState = menuItems[selectedScreen].first,
                        transitionSpec = {
                            (fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 2 }) togetherWith
                                (fadeOut(tween(150)) + slideOutVertically(tween(150)) { -it / 2 })
                        },
                        label = "top_bar_title"
                    ) { title ->
                        Text(
                            title,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = barText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        "Gunnebo India • Steelage",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Medium
                    )
                }
                if (!LocalQcDark.current) {
                    Image(
                        painterResource(R.drawable.steelage_chubb_logo),
                        contentDescription = "Steelage & Chubbsafes",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.height(26.dp)
                    )
                }
            }
            // Minimal hairline accent below clean white app bar
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(GunneboSky.copy(alpha = 0.75f))
            )

            // Smooth Animated Screen Transitions
            AnimatedContent(
                targetState = selectedScreen,
                modifier = Modifier.weight(1f),
                transitionSpec = {
                    val forward = targetState >= initialState
                    val enterOffset: (Int) -> Int = { if (forward) it / 8 else -it / 8 }
                    val exitOffset: (Int) -> Int = { if (forward) -it / 10 else it / 10 }
                    (fadeIn(tween(260, easing = FastOutSlowInEasing)) +
                        slideInHorizontally(tween(280, easing = FastOutSlowInEasing), enterOffset)) togetherWith
                        (fadeOut(tween(180)) +
                            slideOutHorizontally(tween(200), exitOffset))
                },
                label = "screen_transition"
            ) { screen ->
                when (screen) {
                    0 -> CalcScreen()
                    1 -> DiscountScreen(
                        priceList = priceList,
                        externalProduct = preselectedProduct,
                        externalUseMrp = preselectedUseMrp,
                        onExternalConsumed = { preselectedProduct = null }
                    )
                    2 -> QuotationScreen(
                        priceList = priceList,
                        editingQuote = editingQuotation,
                        salesTrackDealers = salesTrackDealers,
                        prefillDealerName = prefillDealerName,
                        linkedQuoteIds = linkedQuoteIds,
                        onClearEditing = { editingQuotation = null },
                        onQuotationSaved = { saved ->
                            upsertQuotationHistory(context, saved)
                            quoteHistory = loadQuotationHistory(context)
                        },
                        onBeforeExternalShare = onBeforeExternalShare,
                        onSendToFollowup = { saved ->
                            upsertQuotationHistory(context, saved)
                            quoteHistory = loadQuotationHistory(context)
                            onSendToFollowup(saved)
                        }
                    )
                    3 -> QuotationHistoryScreen(
                        history = quoteHistory,
                        linkedQuoteIds = linkedQuoteIds,
                        onBeforeExternalShare = onBeforeExternalShare,
                        onEditQuote = { quote ->
                            editingQuotation = quote
                            navigateTo(2)
                        },
                        onDeleteQuote = { quoteId ->
                            deleteQuotationFromHistory(context, quoteId)
                            if (editingQuotation?.id == quoteId) {
                                editingQuotation = null
                            }
                            quoteHistory = loadQuotationHistory(context)
                        },
                        onSendToFollowup = onSendToFollowup
                    )
                    4 -> PriceListAndAddScreen(
                        priceList = priceList,
                        onProductAdded = { newItem ->
                            saveCustomProduct(context, newItem)
                            priceList = loadAllProducts(context)
                        },
                        onProductDeleted = { item ->
                            deleteCustomProduct(context, item)
                            priceList = loadAllProducts(context)
                        },
                        onSelectForCalc = { item, useMrp ->
                            preselectedProduct = item
                            preselectedUseMrp = useMrp
                            navigateTo(1)
                        }
                    )
                    5 -> UnitConverterScreen()
                }
            }

            // Persistent bottom tab bar for 1-tap switching between Calc, Disc %, Quote, History, List, Units
            AnimatedVisibility(
                visible = !imeOpen,
                enter = expandVertically(tween(180)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(140)) + fadeOut(tween(120))
            ) {
                val isDark = LocalQcDark.current
                val navBg = if (isDark) MaterialTheme.colorScheme.surfaceContainerHighest else Color.White
                val navBorder = if (isDark) Color(0xFF334155) else Color(0xFFE2E8F0)
                val activeFg = if (isDark) Color(0xFF38BDF8) else GunneboDeepBlue
                val activePill = if (isDark) Color(0xFF1E293B) else GunneboIce
                val idleFg = MaterialTheme.colorScheme.onSurfaceVariant
                val quickTabs = listOf(
                    Triple(0, "∑", "Calc"),
                    Triple(1, "%", "Disc %"),
                    Triple(2, "Q", "Quote"),
                    Triple(3, "H", "History"),
                    Triple(4, "₹", "List"),
                    Triple(5, "⇄", "Units")
                )
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(navBg)
                ) {
                    HorizontalDivider(thickness = 1.dp, color = navBorder)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        quickTabs.forEach { (idx, glyph, shortLabel) ->
                            val active = selectedScreen == idx
                            val pillColor by animateColorAsState(
                                targetValue = if (active) activePill else Color.Transparent,
                                animationSpec = tween(200),
                                label = "qctab_bg_$idx"
                            )
                            val fgColor by animateColorAsState(
                                targetValue = if (active) activeFg else idleFg,
                                animationSpec = tween(200),
                                label = "qctab_fg_$idx"
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(pillColor)
                                    .clickable { navigateTo(idx) }
                                    .padding(vertical = 6.dp, horizontal = 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Box(contentAlignment = Alignment.TopEnd) {
                                        Text(
                                            text = glyph,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = fgColor,
                                            lineHeight = 17.sp,
                                            modifier = Modifier.padding(horizontal = if (idx == 3 && quoteHistory.isNotEmpty()) 6.dp else 0.dp)
                                        )
                                        if (idx == 3 && quoteHistory.isNotEmpty()) {
                                            Box(
                                                modifier = Modifier
                                                    .offset(x = 4.dp, y = (-3).dp)
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(GunneboSky)
                                                    .padding(horizontal = 3.5.dp, vertical = 0.dp)
                                            ) {
                                                Text(
                                                    text = if (quoteHistory.size > 99) "99+" else "${quoteHistory.size}",
                                                    fontSize = 8.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = Color.White,
                                                    lineHeight = 11.sp
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = shortLabel,
                                        fontSize = 10.sp,
                                        fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
                                        color = fgColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Clip
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

fun f2(x: Double): String =
    String.format(Locale.US, "%.2f", x).trimEnd('0').trimEnd('.').let { if (it == "-0" || it.isEmpty()) "0" else it }

fun fmtNum(x: Double): String =
    String.format(Locale.US, "%.6f", x).trimEnd('0').trimEnd('.').let { if (it == "-0" || it.isEmpty()) "0" else it }

fun solve(a: Map<Char, Double>): Map<Char, Double>? {
    var o = a['O']; var p = a['P']; var f = a['F']; var d = a['D']
    when {
        o != null && p != null -> { d = o * p / 100; f = o - d }
        o != null && f != null -> { d = o - f; p = if (o != 0.0) d / o * 100 else return null }
        o != null && d != null -> { f = o - d; p = if (o != 0.0) d / o * 100 else return null }
        p != null && f != null -> { if (p >= 100) return null; o = f / (1 - p / 100); d = o - f }
        p != null && d != null -> { if (p <= 0) return null; o = d / (p / 100); f = o - d }
        else -> { o = f!! + d!!; p = if (o != 0.0) d / o * 100 else return null }
    }
    val res = mapOf('O' to o!!, 'P' to p!!, 'F' to f!!, 'D' to d!!)
    val ok = res.values.all { it.isFinite() && it >= -1e-9 } && res['P']!! <= 100.0001 && res['F']!! <= res['O']!! + 1e-9
    return if (ok) res else null
}

// ==========================================
// 1. DISCOUNT & GST CALCULATOR SCREEN
// ==========================================
@Composable
fun DiscountScreen(
    priceList: List<PriceItem>,
    externalProduct: PriceItem? = null,
    externalUseMrp: Boolean = false,
    onExternalConsumed: () -> Unit = {}
) {
    val keys = listOf('O', 'P', 'F', 'D')
    val names = mapOf(
        'O' to "Original amount",
        'P' to "Discount %",
        'F' to "Net amount (after discount)",
        'D' to "Discount amount"
    )
    var texts by remember { mutableStateOf(keys.associateWith { "" }) }
    var anchors by remember { mutableStateOf(listOf<Char>()) }
    var gstPercent by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }

    var searchQuery by remember { mutableStateOf("") }
    var dropdownExpanded by remember { mutableStateOf(false) }
    var selectedProduct by remember { mutableStateOf<PriceItem?>(null) }
    var useMrpPrice by remember { mutableStateOf(false) }

    val sub = MaterialTheme.colorScheme.onSurfaceVariant

    fun update(k: Char, t: String) {
        val m = texts.toMutableMap()
        m[k] = t
        var a = anchors - k
        if (t.isNotEmpty()) a = (a + k).takeLast(2)
        msg = ""
        val others = keys.filter { it !in a }
        if (a.size == 2) {
            val vals = a.associateWith { m[it]!!.toDoubleOrNull() }
            val ready = vals.values.none { it == null }
            val r = if (ready) solve(vals.mapValues { it.value!! }) else null
            if (r == null) {
                others.forEach { m[it] = "" }
                if (ready) msg = "These values don’t work together. The net amount can’t be higher than the original, and the discount can’t be over 100%."
            } else {
                others.forEach { m[it] = f2(r[it]!!) }
            }
        } else {
            others.forEach { m[it] = "" }
        }
        texts = m
        anchors = a
    }

    fun applyProductPrice(item: PriceItem, useMrp: Boolean) {
        selectedProduct = item
        useMrpPrice = useMrp
        searchQuery = item.name
        dropdownExpanded = false
        val chosenAmount = if (useMrp) item.mrp else item.basic
        update('O', f2(chosenAmount))
        gstPercent = f2(item.gstPercent)
    }

    LaunchedEffect(externalProduct, externalUseMrp) {
        if (externalProduct != null) {
            applyProductPrice(externalProduct, externalUseMrp)
            onExternalConsumed()
        }
    }

    val matchingProducts = remember(searchQuery, priceList) {
        searchProducts(priceList, searchQuery).take(30)
    }

    val netVal = texts['F']?.toDoubleOrNull()
    val gstRate = gstPercent.toDoubleOrNull() ?: 0.0
    val hasGst = gstPercent.isNotEmpty() && gstRate > 0.0
    // When useMrpPrice is true, netVal ALREADY includes GST -> extract tax breakup instead of adding GST twice.
    val taxableAmt = if (netVal != null) {
        if (useMrpPrice && hasGst) netVal / (1.0 + gstRate / 100.0) else netVal
    } else null
    val gstAmt = if (netVal != null && hasGst) {
        if (useMrpPrice) netVal - (taxableAmt ?: netVal) else netVal * gstRate / 100.0
    } else 0.0
    val grandTotal = if (netVal != null) {
        if (useMrpPrice) netVal else netVal + gstAmt
    } else null
    val hasValidResult = keys.all { texts[it]!!.isNotEmpty() } && msg.isEmpty() && grandTotal != null

    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Select Product from Price List", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = {
                        searchQuery = it
                        dropdownExpanded = it.trim().isNotEmpty()
                        if (selectedProduct != null && it != selectedProduct!!.name) {
                            selectedProduct = null
                        }
                    },
                    label = { Text("Search name, model, size or code...") },
                    placeholder = { Text("e.g. Cobra 94 KL, Hallmark 276, SDL 75") },
                    singleLine = true,
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            TextButton(onClick = {
                                searchQuery = ""
                                selectedProduct = null
                                dropdownExpanded = false
                            }) { Text("✕") }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                AnimatedVisibility(
                    visible = dropdownExpanded && searchQuery.trim().isNotEmpty(),
                    enter = expandVertically(tween(220)) + fadeIn(tween(200)),
                    exit = shrinkVertically(tween(180)) + fadeOut(tween(150))
                ) {
                    Card(
                        Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
                    ) {
                        if (matchingProducts.isEmpty()) {
                            Text(
                                "No matching product found",
                                modifier = Modifier.padding(12.dp),
                                color = sub,
                                fontSize = 13.sp
                            )
                        } else {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 260.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                matchingProducts.forEachIndexed { idx, item ->
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable { applyProductPrice(item, useMrpPrice) }
                                            .padding(horizontal = 12.dp, vertical = 10.dp)
                                    ) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(
                                                item.name,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (item.isCustom) {
                                                Text(
                                                    "CUSTOM",
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.secondary
                                                )
                                            }
                                        }
                                        Text(
                                            "${item.code} • ${item.category}",
                                            fontSize = 11.sp,
                                            color = sub,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                "Basic: ${formatInr(item.basic)}",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                "Incl.: ${formatInr(item.mrp)}",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.secondary
                                            )
                                        }
                                    }
                                    if (idx < matchingProducts.lastIndex) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = !useMrpPrice,
                        onClick = {
                            useMrpPrice = false
                            selectedProduct?.let { applyProductPrice(it, false) }
                        },
                        label = {
                            val labelTxt = selectedProduct?.let { "Basic (${formatInr(it.basic)})" } ?: "Basic Price"
                            Text(labelTxt, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = useMrpPrice,
                        onClick = {
                            useMrpPrice = true
                            selectedProduct?.let { applyProductPrice(it, true) }
                        },
                        label = {
                            val labelTxt = selectedProduct?.let { "Inclusive (${formatInr(it.mrp)})" } ?: "Inclusive (MRP)"
                            Text(labelTxt, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        val animatedTotal by animateFloatAsState(
            targetValue = (grandTotal ?: 0.0).toFloat(),
            animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing),
            label = "grand_total_anim"
        )
        AnimatedVisibility(
            visible = hasValidResult,
            enter = expandVertically(spring(dampingRatio = Spring.DampingRatioLowBouncy)) + fadeIn(tween(240)) + scaleIn(initialScale = 0.94f),
            exit = shrinkVertically(tween(200)) + fadeOut(tween(150)) + scaleOut(targetScale = 0.96f)
        ) {
            Card(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                border = BorderStroke(1.2.dp, GunneboSky.copy(alpha = 0.65f)),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                ) {
                    Box(
                        Modifier
                            .width(5.dp)
                            .fillMaxHeight()
                            .background(GunneboSky)
                    )
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            if (useMrpPrice && hasGst) "Final Payable (MRP Incl. ${f2(gstRate)}% GST)"
                            else if (useMrpPrice) "Final Payable (MRP Inclusive)"
                            else if (hasGst) "Final Payable (Incl. ${f2(gstRate)}% GST)"
                            else "Final Payable",
                            color = sub,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            formatInr(animatedTotal.toDouble()),
                            fontSize = 36.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                "Saved: ${texts['D']} (${texts['P']}%)",
                                color = GunneboSky,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                            if (hasGst) {
                                Text(
                                    if (useMrpPrice) "Incl. GST: ${f2(gstAmt)}" else "GST: +${f2(gstAmt)}",
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                        if (useMrpPrice && hasGst && taxableAmt != null) {
                            Text(
                                "Excl. GST (Basic): ${formatInr(taxableAmt)}  •  GST already included",
                                color = sub,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        Text("Enter any two discount values, plus optional GST %.", color = sub, fontSize = 13.sp)

        keys.forEach { k ->
            val computed = k !in anchors && texts[k]!!.isNotEmpty()
            val suffix: (@Composable () -> Unit)? = if (k == 'P') { { Text("%") } } else null
            val note: (@Composable () -> Unit)? = if (computed) { { Text("Calculated automatically") } } else null
            OutlinedTextField(
                value = texts[k]!!,
                onValueChange = { update(k, it.filter { c -> c.isDigit() || c == '.' }) },
                label = { Text(names[k]!!) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                suffix = suffix,
                supportingText = note,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = if (computed) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline
                )
            )
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        Text("GST Details", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        if (useMrpPrice) {
            Text(
                "Inclusive mode active — GST is already included in the price, so tapping a slab shows the tax breakup without adding GST again.",
                color = GunneboDeepBlue,
                fontSize = 12.sp
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            OutlinedTextField(
                value = gstPercent,
                onValueChange = { gstPercent = it.filter { c -> c.isDigit() || c == '.' } },
                label = { Text("GST %") },
                suffix = { Text("%") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
            OutlinedTextField(
                value = if (netVal != null && hasGst) f2(gstAmt) else "",
                onValueChange = {},
                readOnly = true,
                label = { Text(if (useMrpPrice) "GST Included" else "GST Amount (+)") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = if (hasGst && netVal != null)
                        MaterialTheme.colorScheme.secondary
                    else
                        MaterialTheme.colorScheme.outline
                )
            )
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("5", "12", "18", "28").forEach { slab ->
                FilterChip(
                    selected = gstPercent == slab,
                    onClick = { gstPercent = if (gstPercent == slab) "" else slab },
                    label = { Text("$slab%") },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (msg.isNotEmpty()) Text(msg, color = MaterialTheme.colorScheme.error)

        OutlinedButton(
            onClick = {
                texts = keys.associateWith { "" }
                anchors = emptyList()
                gstPercent = ""
                useMrpPrice = false
                searchQuery = ""
                selectedProduct = null
                dropdownExpanded = false
                msg = ""
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Clear all")
        }
    }
}

// ==========================================
// 2. QUOTATION GENERATOR SCREEN (CREATE + EDIT)
// ==========================================
@Composable
fun QuotationScreen(
    priceList: List<PriceItem>,
    editingQuote: SavedQuotation? = null,
    salesTrackDealers: List<SalesTrackDealer> = emptyList(),
    prefillDealerName: String = "",
    linkedQuoteIds: Set<String> = emptySet(),
    onBeforeExternalShare: () -> Unit = {},
    onClearEditing: () -> Unit = {},
    onQuotationSaved: (SavedQuotation) -> Unit = {},
    onSendToFollowup: (SavedQuotation) -> Unit = {}
) {
    val context = LocalContext.current
    val sub = MaterialTheme.colorScheme.onSurfaceVariant

    var activeQuoteId by remember { mutableStateOf<String?>(null) }
    var activeQuoteRef by remember { mutableStateOf<String?>(null) }

    var customerName by remember { mutableStateOf("") }
    var customerCompany by remember { mutableStateOf("") }
    var customerPhone by remember { mutableStateOf("") }
    var dealerName by remember { mutableStateOf(prefillDealerName) }
    var dealerDropdownExpanded by remember { mutableStateOf(false) }
    var deliveryWeeks by remember { mutableStateOf("2-3") }
    var validityDays by remember { mutableStateOf("15") }
    var extraRemarks by remember { mutableStateOf("") }

    var searchQuery by remember { mutableStateOf("") }
    var dropdownExpanded by remember { mutableStateOf(false) }
    var selectedProduct by remember { mutableStateOf<PriceItem?>(null) }
    // Reverse Mode: 0 = Disc %, 1 = Target Unit Price (Incl. GST), 2 = Target Unit Price (Excl. GST)
    var priceMode by remember { mutableStateOf(0) }
    var discountInput by remember { mutableStateOf("0") }
    var targetPriceInput by remember { mutableStateOf("") }
    var qtyInput by remember { mutableStateOf("1") }

    // Overall Quote Reverse Target Price state
    var totalTargetInclGst by remember { mutableStateOf(true) }
    var totalTargetInput by remember { mutableStateOf("") }
    var totalTargetMsg by remember { mutableStateOf("") }

    var quoteLines by remember { mutableStateOf(listOf<QuoteLine>()) }

    // Inline line editor state
    var editingLineId by remember { mutableStateOf<Long?>(null) }
    var editLineDisc by remember { mutableStateOf("") }
    var editLineTargetIncl by remember { mutableStateOf("") }
    var editLineQty by remember { mutableStateOf("") }

    LaunchedEffect(editingQuote) {
        if (editingQuote != null) {
            activeQuoteId = editingQuote.id
            activeQuoteRef = editingQuote.quoteRef
            customerCompany = editingQuote.customerCompany
            customerName = editingQuote.customerName
            customerPhone = editingQuote.customerPhone
            dealerName = editingQuote.dealerName
            deliveryWeeks = editingQuote.deliveryWeeks
            validityDays = editingQuote.validityDays
            extraRemarks = editingQuote.extraRemarks
            quoteLines = editingQuote.lines
            editingLineId = null
        }
    }

    val matchingProducts = remember(searchQuery, priceList) {
        searchProducts(priceList, searchQuery).take(25)
    }

    val totalNetBasic = quoteLines.sumOf { it.lineTaxableBasic }
    val totalGstAmt = quoteLines.sumOf { it.lineGstAmount }
    val grandTotalInclGst = quoteLines.sumOf { it.lineTotalInclGst }

    fun buildCurrentSavedQuotation(): SavedQuotation {
        val dateStr = SimpleDateFormat("dd-MMM-yyyy", Locale.US).format(Date())
        val id = activeQuoteId ?: "Q_${System.currentTimeMillis()}".also { activeQuoteId = it }
        val ref = activeQuoteRef ?: nextQuoteRef(context).also { activeQuoteRef = it }
        return SavedQuotation(
            id = id,
            quoteRef = ref,
            dateStr = dateStr,
            customerCompany = customerCompany.trim().ifBlank { "Valued Customer" },
            customerName = customerName.trim(),
            customerPhone = customerPhone.trim(),
            dealerName = dealerName.trim(),
            deliveryWeeks = deliveryWeeks.trim().ifBlank { "2-3" },
            validityDays = validityDays.trim().ifBlank { "15" },
            extraRemarks = extraRemarks.trim(),
            lines = quoteLines
        )
    }

    fun resetToNewQuote() {
        activeQuoteId = null
        activeQuoteRef = null
        customerCompany = ""
        customerName = ""
        customerPhone = ""
        dealerName = ""
        deliveryWeeks = "2-3"
        validityDays = "15"
        extraRemarks = ""
        quoteLines = emptyList()
        selectedProduct = null
        searchQuery = ""
        priceMode = 0
        discountInput = "0"
        targetPriceInput = ""
        totalTargetInput = ""
        totalTargetMsg = ""
        qtyInput = "1"
        editingLineId = null
        onClearEditing()
    }

    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Editing Banner if loaded from History
        AnimatedVisibility(
            visible = activeQuoteRef != null,
            enter = expandVertically(tween(240)) + fadeIn(tween(200)),
            exit = shrinkVertically(tween(200)) + fadeOut(tween(150))
        ) {
            Card(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                border = BorderStroke(1.dp, GunneboSky.copy(alpha = 0.5f))
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Active Quote: ${activeQuoteRef ?: ""}", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("Changes update this saved quotation", fontSize = 11.sp, color = sub)
                    }
                    OutlinedButton(
                        onClick = { resetToNewQuote() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("+ New Quote", fontSize = 12.sp)
                    }
                }
            }
        }

        // Clean White Letterhead Preview Card with Official Gunnebo "G." & Steelage/Chubbsafes Logos
        Card(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, Color(0xFFD6E4F0)),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(Modifier.fillMaxWidth()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(GunneboSky)
                )
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Image(
                            painterResource(R.drawable.gunnebo_g_logo),
                            contentDescription = "Gunnebo Official G Logo",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Image(
                            painterResource(R.drawable.steelage_chubb_logo),
                            contentDescription = "Steelage & Chubbsafes Official Logo",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.height(44.dp)
                        )
                    }
                    HorizontalDivider(color = Color(0xFFE2E8F0))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            COMPANY_NAME.uppercase(Locale.US),
                            color = GunneboDeepBlue,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp,
                            lineHeight = 16.sp
                        )
                        Text(
                            COMPANY_ADDRESS,
                            color = Color(0xFF475569),
                            fontSize = 10.sp,
                            lineHeight = 13.sp
                        )
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFF4F9FD))
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "OFFICIAL A4 WHITE & BLUE PDF",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = GunneboDeepBlue
                    )
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, GunneboSky.copy(alpha = 0.5f))
                    ) {
                        Text(
                            "✓ Genuine Quote",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = GunneboSky,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }

        // Customer & Dealer Details Card
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Customer & Channel Partner Details", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                OutlinedTextField(
                    value = customerCompany,
                    onValueChange = { customerCompany = it },
                    label = { Text("Customer / Bank / Jeweller Name *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customerName,
                        onValueChange = { customerName = it },
                        label = { Text("Kind Attn (Contact)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = customerPhone,
                        onValueChange = { customerPhone = it },
                        label = { Text("Phone / Location") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                val matchingDealers = remember(dealerName, salesTrackDealers) {
                    val q = dealerName.trim().lowercase(Locale.US)
                    if (q.isEmpty()) salesTrackDealers.take(15)
                    else salesTrackDealers.filter {
                        it.name.lowercase(Locale.US).contains(q) ||
                            it.city.lowercase(Locale.US).contains(q)
                    }.take(15)
                }
                OutlinedTextField(
                    value = dealerName,
                    onValueChange = {
                        dealerName = it
                        dealerDropdownExpanded = salesTrackDealers.isNotEmpty()
                    },
                    label = { Text("Authorized Channel Partner (Dealer Name) *") },
                    placeholder = { Text("Pick from SalesTrack or type dealer name") },
                    singleLine = true,
                    trailingIcon = {
                        if (salesTrackDealers.isNotEmpty()) {
                            TextButton(
                                onClick = { dealerDropdownExpanded = !dealerDropdownExpanded },
                                contentPadding = PaddingValues(horizontal = 8.dp)
                            ) {
                                Text(if (dealerDropdownExpanded) "▴" else "▾", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                AnimatedVisibility(
                    visible = dealerDropdownExpanded && matchingDealers.isNotEmpty(),
                    enter = expandVertically(tween(200)) + fadeIn(tween(180)),
                    exit = shrinkVertically(tween(160)) + fadeOut(tween(130))
                ) {
                    Card(
                        Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, GunneboSky.copy(alpha = 0.5f))
                    ) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            matchingDealers.forEachIndexed { idx, dl ->
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            dealerName = dl.name
                                            dealerDropdownExpanded = false
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Text(dl.name, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    val meta = listOf(dl.contact, dl.city, dl.phone).filter { it.isNotBlank() }.joinToString(" • ")
                                    if (meta.isNotBlank()) Text(meta, fontSize = 11.sp, color = sub)
                                }
                                if (idx < matchingDealers.lastIndex) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Add Product to Quotation Card
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Add Item to Quotation", fontWeight = FontWeight.Bold, fontSize = 15.sp)

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = {
                        searchQuery = it
                        dropdownExpanded = it.trim().isNotEmpty()
                        if (selectedProduct != null && it != selectedProduct!!.name) {
                            selectedProduct = null
                        }
                    },
                    label = { Text("Search Product (Name, Code, Model)...") },
                    placeholder = { Text("Type e.g. Cobra 94, Hallmark 276, SDL") },
                    singleLine = true,
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            TextButton(onClick = {
                                searchQuery = ""
                                selectedProduct = null
                                dropdownExpanded = false
                            }) { Text("✕") }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                AnimatedVisibility(
                    visible = dropdownExpanded && searchQuery.trim().isNotEmpty(),
                    enter = expandVertically(tween(220)) + fadeIn(tween(200)),
                    exit = shrinkVertically(tween(180)) + fadeOut(tween(150))
                ) {
                    Card(
                        Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
                    ) {
                        if (matchingProducts.isEmpty()) {
                            Text("No matching product found", Modifier.padding(12.dp), color = sub, fontSize = 13.sp)
                        } else {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                matchingProducts.forEachIndexed { idx, item ->
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                selectedProduct = item
                                                searchQuery = item.name
                                                dropdownExpanded = false
                                            }
                                            .padding(horizontal = 12.dp, vertical = 9.dp)
                                    ) {
                                        Text(item.name, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        Text(
                                            "${item.code} • Basic: ${formatInr(item.basic)} | Incl (${f2(item.gstPercent)}%): ${formatInr(item.mrp)}",
                                            fontSize = 11.sp,
                                            color = sub
                                        )
                                    }
                                    if (idx < matchingProducts.lastIndex) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                                    }
                                }
                            }
                        }
                    }
                }

                // Mode selector: Forward (Disc %) or Reverse (Customer Target Price)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "Disc %", 1 to "Target (Incl. GST)", 2 to "Target (Excl. GST)").forEach { (m, label) ->
                        FilterChip(
                            selected = priceMode == m,
                            onClick = {
                                priceMode = m
                                val prod = selectedProduct
                                if (prod != null && m != 0) {
                                    val curDisc = discountInput.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 0.0
                                    val netBasic = prod.basic * (1.0 - curDisc / 100.0)
                                    val pref = if (m == 1) netBasic * (1.0 + prod.gstPercent / 100.0) else netBasic
                                    targetPriceInput = String.format(Locale.US, "%.0f", pref)
                                }
                            },
                            label = { Text(label, fontSize = 11.sp, maxLines = 1) },
                            modifier = Modifier.weight(if (m == 0) 0.72f else 1f)
                        )
                    }
                }

                // Compute effective discount (auto-solved in Reverse mode)
                val computedReverseRaw = selectedProduct?.let { prod ->
                    val tgt = targetPriceInput.toDoubleOrNull()
                    if (priceMode != 0 && tgt != null && prod.basic > 0.0) {
                        val tgtBasic = if (priceMode == 1) tgt / (1.0 + prod.gstPercent / 100.0) else tgt
                        ((prod.basic - tgtBasic) / prod.basic) * 100.0
                    } else null
                }
                val effectiveDisc = when {
                    priceMode == 0 -> discountInput.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 0.0
                    computedReverseRaw != null -> computedReverseRaw.coerceIn(0.0, 100.0)
                    else -> 0.0
                }

                // Auto-filled net preview (with Reverse Auto-Discount readout)
                AnimatedVisibility(
                    visible = selectedProduct != null,
                    enter = expandVertically(tween(220)) + fadeIn(tween(200)),
                    exit = shrinkVertically(tween(160)) + fadeOut(tween(130))
                ) {
                    selectedProduct?.let { prod ->
                        val qty = qtyInput.toIntOrNull()?.coerceAtLeast(1) ?: 1
                        val previewLine = QuoteLine(0L, prod, effectiveDisc, qty)
                        val isAboveList = computedReverseRaw != null && computedReverseRaw < 0.0
                        val isOverHundred = computedReverseRaw != null && computedReverseRaw > 100.0

                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (isAboveList) MaterialTheme.colorScheme.error.copy(alpha = 0.6f) else GunneboSky.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "Code: ${prod.code} • List Basic: ${formatInr(prod.basic)} • MRP: ${formatInr(prod.mrp)}",
                                    fontSize = 11.sp,
                                    color = sub
                                )
                                if (priceMode != 0 && computedReverseRaw != null) {
                                    Text(
                                        when {
                                            isAboveList -> "Target is above list price — discount clamped to 0%"
                                            isOverHundred -> "Target is ₹0 or negative — discount clamped to 100%"
                                            else -> "Auto-calculated Discount: ${String.format(Locale.US, "%.2f", effectiveDisc)}% (GST ${f2(prod.gstPercent)}%)"
                                        },
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (isAboveList || isOverHundred) MaterialTheme.colorScheme.error else GunneboDeepBlue
                                    )
                                }
                                Text(
                                    "Net Basic: ${formatInr(previewLine.lineTaxableBasic)}  |  Final (Incl. GST): ${formatInr(previewLine.lineTotalInclGst)}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (priceMode == 0) {
                        OutlinedTextField(
                            value = discountInput,
                            onValueChange = { discountInput = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text("Discount % (Internal)") },
                            suffix = { Text("%") },
                            singleLine = true,
                            modifier = Modifier.weight(1.35f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                    } else {
                        OutlinedTextField(
                            value = targetPriceInput,
                            onValueChange = { targetPriceInput = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text(if (priceMode == 1) "Target Unit (Incl. GST)" else "Target Unit (Excl. GST)") },
                            prefix = { Text("₹") },
                            singleLine = true,
                            modifier = Modifier.weight(1.35f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                    }
                    OutlinedTextField(
                        value = qtyInput,
                        onValueChange = { qtyInput = it.filter { c -> c.isDigit() } },
                        label = { Text("Qty") },
                        singleLine = true,
                        modifier = Modifier.weight(0.65f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }

                Button(
                    onClick = {
                        val prod = selectedProduct
                        if (prod == null) {
                            Toast.makeText(context, "Please select a product from the dropdown first", Toast.LENGTH_SHORT).show()
                        } else {
                            val qty = (qtyInput.toIntOrNull() ?: 1).coerceAtLeast(1)
                            val discToSave = if (priceMode == 0) {
                                discountInput.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 0.0
                            } else {
                                if (targetPriceInput.toDoubleOrNull() == null) {
                                    Toast.makeText(context, "Enter customer target unit price first", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                effectiveDisc
                            }
                            quoteLines = quoteLines + QuoteLine(
                                id = System.currentTimeMillis(),
                                product = prod,
                                discountPercent = discToSave,
                                qty = qty
                            )
                            selectedProduct = null
                            searchQuery = ""
                            discountInput = "0"
                            targetPriceInput = ""
                            qtyInput = "1"
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("+ Add Item to Quote", fontWeight = FontWeight.Bold)
                }
            }
        }

        // Line Items List (Clean format: Net Basic, GST, Final Total — with inline Edit button)
        AnimatedVisibility(
            visible = quoteLines.isNotEmpty(),
            enter = expandVertically(tween(260)) + fadeIn(tween(240)),
            exit = shrinkVertically(tween(200)) + fadeOut(tween(150))
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Quotation Items", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Surface(
                        color = GunneboBlue,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        AnimatedContent(
                            targetState = quoteLines.size,
                            transitionSpec = { (scaleIn(tween(180)) + fadeIn()) togetherWith fadeOut(tween(120)) },
                            label = "item_count_badge"
                        ) { count ->
                            Text(
                                "$count",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                quoteLines.forEachIndexed { idx, line ->
                    val isEditingThisLine = editingLineId == line.id
                    Card(
                        Modifier
                            .fillMaxWidth()
                            .animateContentSize(spring(dampingRatio = Spring.DampingRatioMediumBouncy)),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                        border = BorderStroke(
                            1.dp,
                            if (isEditingThisLine) GunneboSky else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                        )
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${idx + 1}. ${line.product.name}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Row {
                                    TextButton(
                                        onClick = {
                                            if (isEditingThisLine) {
                                                editingLineId = null
                                            } else {
                                                editingLineId = line.id
                                                editLineDisc = String.format(Locale.US, "%.2f", line.discountPercent)
                                                val unitIncl = line.netUnitBasic * (1.0 + line.product.gstPercent / 100.0)
                                                editLineTargetIncl = String.format(Locale.US, "%.0f", unitIncl)
                                                editLineQty = line.qty.toString()
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                    ) {
                                        Text(if (isEditingThisLine) "Cancel" else "Edit", fontSize = 12.sp)
                                    }
                                    TextButton(
                                        onClick = {
                                            quoteLines = quoteLines.filterNot { it.id == line.id }
                                            if (isEditingThisLine) editingLineId = null
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                    ) {
                                        Text("Remove", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                                    }
                                }
                            }

                            AnimatedContent(
                                targetState = isEditingThisLine,
                                transitionSpec = {
                                    (fadeIn(tween(180)) + expandVertically(tween(200))) togetherWith
                                        (fadeOut(tween(140)) + shrinkVertically(tween(160)))
                                },
                                label = "line_edit_mode"
                            ) { editing ->
                                if (editing) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedTextField(
                                                value = editLineDisc,
                                                onValueChange = { raw ->
                                                    val clean = raw.filter { c -> c.isDigit() || c == '.' }
                                                    editLineDisc = clean
                                                    val d = clean.toDoubleOrNull()?.coerceIn(0.0, 100.0)
                                                    if (d != null) {
                                                        val unitIncl = line.product.basic * (1.0 - d / 100.0) * (1.0 + line.product.gstPercent / 100.0)
                                                        editLineTargetIncl = String.format(Locale.US, "%.0f", unitIncl)
                                                    }
                                                },
                                                label = { Text("Disc %") },
                                                singleLine = true,
                                                modifier = Modifier.weight(0.9f),
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                                            )
                                            OutlinedTextField(
                                                value = editLineTargetIncl,
                                                onValueChange = { raw ->
                                                    val clean = raw.filter { c -> c.isDigit() || c == '.' }
                                                    editLineTargetIncl = clean
                                                    val tgtIncl = clean.toDoubleOrNull()
                                                    if (tgtIncl != null && line.product.basic > 0.0) {
                                                        val tgtBasic = tgtIncl / (1.0 + line.product.gstPercent / 100.0)
                                                        val d = (((line.product.basic - tgtBasic) / line.product.basic) * 100.0).coerceIn(0.0, 100.0)
                                                        editLineDisc = String.format(Locale.US, "%.2f", d)
                                                    }
                                                },
                                                label = { Text("Target/u Incl.") },
                                                prefix = { Text("₹") },
                                                singleLine = true,
                                                modifier = Modifier.weight(1.25f),
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                                            )
                                            OutlinedTextField(
                                                value = editLineQty,
                                                onValueChange = { editLineQty = it.filter { c -> c.isDigit() } },
                                                label = { Text("Qty") },
                                                singleLine = true,
                                                modifier = Modifier.weight(0.65f),
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                                            )
                                        }
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                            Button(
                                                onClick = {
                                                    val newDisc = editLineDisc.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: line.discountPercent
                                                    val newQty = (editLineQty.toIntOrNull() ?: line.qty).coerceAtLeast(1)
                                                    quoteLines = quoteLines.map {
                                                        if (it.id == line.id) it.copy(discountPercent = newDisc, qty = newQty) else it
                                                    }
                                                    editingLineId = null
                                                }
                                            ) {
                                                Text("Update Line")
                                            }
                                        }
                                    }
                                } else {
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            "Code: ${line.product.code}  •  Qty: ${line.qty}",
                                            fontSize = 12.sp,
                                            color = sub
                                        )
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(
                                                "Net Basic: ${formatInr(line.lineTaxableBasic)}",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                "GST (${f2(line.product.gstPercent)}%): +${formatInr(line.lineGstAmount)}",
                                                fontSize = 12.sp,
                                                color = sub
                                            )
                                        }
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                            Text(
                                                "Final Amount: ${formatInr(line.lineTotalInclGst)}",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Clean White Quotation Summary Card (Only Net Basic, Total GST, and Final Amount)
                val animatedQuoteGrand by animateFloatAsState(
                    targetValue = grandTotalInclGst.toFloat(),
                    animationSpec = tween(360, easing = FastOutSlowInEasing),
                    label = "quote_grand_anim"
                )
                Card(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                    border = BorderStroke(1.2.dp, GunneboSky.copy(alpha = 0.65f))
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("Quotation Summary", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = MaterialTheme.colorScheme.primary)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Net Total (Excl. GST):", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Text(formatInr(totalNetBasic), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Total GST:", color = sub, fontSize = 13.sp)
                                Text("+ ${formatInr(totalGstAmt)}", fontSize = 13.sp)
                            }
                        }
                        HorizontalDivider(color = GunneboSky.copy(alpha = 0.35f))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .background(if (LocalQcDark.current) Color(0xFF16324A) else Color(0xFFF2F8FD))
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Final Amount (Incl. GST):", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                                    Text(
                                        formatInr(animatedQuoteGrand.toDouble()),
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 19.sp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Text(
                                    amountToIndianWords(grandTotalInclGst),
                                    fontSize = 10.sp,
                                    color = sub,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        HorizontalDivider(color = GunneboSky.copy(alpha = 0.28f))
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "Reverse Target Price (Auto-Calculate Discount)",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = totalTargetInclGst,
                                    onClick = { totalTargetInclGst = true; totalTargetMsg = "" },
                                    label = { Text("Target Incl. GST", fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = !totalTargetInclGst,
                                    onClick = { totalTargetInclGst = false; totalTargetMsg = "" },
                                    label = { Text("Target Excl. GST", fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = totalTargetInput,
                                    onValueChange = {
                                        totalTargetInput = it.filter { c -> c.isDigit() || c == '.' }
                                        totalTargetMsg = ""
                                    },
                                    label = { Text(if (totalTargetInclGst) "Customer Target Total (Incl. GST)" else "Customer Target Basic (Excl. GST)") },
                                    prefix = { Text("₹") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                                )
                                Button(
                                    onClick = {
                                        val tgt = totalTargetInput.toDoubleOrNull()
                                        if (tgt == null || tgt <= 0.0) {
                                            Toast.makeText(context, "Enter a valid target price", Toast.LENGTH_SHORT).show()
                                            return@Button
                                        }
                                        val gross = if (totalTargetInclGst) {
                                            quoteLines.sumOf { it.unitBasic * it.qty * (1.0 + it.product.gstPercent / 100.0) }
                                        } else {
                                            quoteLines.sumOf { it.unitBasic * it.qty }
                                        }
                                        if (gross <= 0.0) return@Button
                                        val rawDisc = ((gross - tgt) / gross) * 100.0
                                        val appliedDisc = rawDisc.coerceIn(0.0, 100.0)
                                        quoteLines = quoteLines.map { it.copy(discountPercent = appliedDisc) }
                                        val newTotal = if (totalTargetInclGst) {
                                            quoteLines.sumOf { it.lineTotalInclGst }
                                        } else {
                                            quoteLines.sumOf { it.lineTaxableBasic }
                                        }
                                        totalTargetMsg = when {
                                            rawDisc < 0.0 -> "Target exceeds list price (${formatInr(gross)}). Discount set to 0%."
                                            rawDisc > 100.0 -> "Target is too low. Discount clamped to 100%."
                                            else -> "Applied ${String.format(Locale.US, "%.2f", appliedDisc)}% discount across ${quoteLines.size} item(s) → ${formatInr(newTotal)}"
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = GunneboDeepBlue)
                                ) {
                                    Text("Apply", fontWeight = FontWeight.Bold)
                                }
                            }
                            AnimatedVisibility(
                                visible = totalTargetMsg.isNotBlank(),
                                enter = expandVertically(tween(200)) + fadeIn(tween(180)),
                                exit = shrinkVertically(tween(160)) + fadeOut(tween(120))
                            ) {
                                val isWarn = totalTargetMsg.startsWith("Target")
                                Surface(
                                    color = if (isWarn) MaterialTheme.colorScheme.error.copy(alpha = 0.1f) else GunneboSky.copy(alpha = 0.12f),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        totalTargetMsg,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isWarn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Delivery Schedule & Commercial Terms Card
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Delivery Schedule & Terms", fontWeight = FontWeight.Bold, fontSize = 15.sp)

                        Text("Select Delivery Schedule (Weeks):", fontSize = 12.sp, color = sub)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("1-2", "2-3", "3-4", "4-6").forEach { wk ->
                                FilterChip(
                                    selected = deliveryWeeks == wk,
                                    onClick = { deliveryWeeks = wk },
                                    label = { Text("$wk Wks", fontSize = 12.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = deliveryWeeks,
                                onValueChange = { deliveryWeeks = it },
                                label = { Text("Delivery (Weeks)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = validityDays,
                                onValueChange = { validityDays = it.filter { c -> c.isDigit() } },
                                label = { Text("Validity (Days)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                            )
                        }

                        OutlinedTextField(
                            value = extraRemarks,
                            onValueChange = { extraRemarks = it },
                            label = { Text("Additional Note (Optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, GunneboSky.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("Standard Terms Included on Quote:", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                Text(
                                    "• Billing: Through our Authorized Channel Partner${if (dealerName.isNotBlank()) " — ${dealerName.trim()}" else " (Enter dealer name above)"}.",
                                    fontSize = 11.sp
                                )
                                Text("• Delivery Charges: Free for Ground Floor; any additional floor or mezzanine floor delivery charges will be extra.", fontSize = 11.sp)
                                Text("• Payment Terms: 100% Advance.", fontSize = 11.sp)
                                Text("• Delivery Schedule: ${deliveryWeeks.ifBlank { "2-3" }} Weeks from receipt of technically & commercially clear PO and advance.", fontSize = 11.sp)
                                Spacer(Modifier.height(4.dp))
                                Text("Signatory: $SIGNATORY_NAME | $SIGNATORY_ROLE", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                                Text("Mob: $SIGNATORY_PHONE | Email: $SIGNATORY_EMAIL", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }

                // Grouped Quotation Actions Card
                val isLinkedOrder = activeQuoteId != null && linkedQuoteIds.contains(activeQuoteId)
                Card(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    onBeforeExternalShare()
                                    val saved = buildCurrentSavedQuotation()
                                    onQuotationSaved(saved)
                                    generateAndShareQuotationPdf(context, saved, previewOnly = false)
                                },
                                modifier = Modifier.weight(1.25f)
                            ) {
                                Text("Share PDF", fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = {
                                    onBeforeExternalShare()
                                    val saved = buildCurrentSavedQuotation()
                                    onQuotationSaved(saved)
                                    generateAndShareQuotationPdf(context, saved, previewOnly = true)
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Preview", fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = {
                                    onBeforeExternalShare()
                                    val saved = buildCurrentSavedQuotation()
                                    onQuotationSaved(saved)
                                    val textSummary = buildTextQuotation(saved)
                                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, textSummary)
                                    }
                                    context.startActivity(Intent.createChooser(sendIntent, "Share Quotation Text"))
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp)
                            ) {
                                Text("Text", fontWeight = FontWeight.SemiBold)
                            }
                        }

                        Button(
                            onClick = {
                                if (quoteLines.isEmpty()) {
                                    Toast.makeText(context, "Add at least one item first", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                if (dealerName.isBlank() && customerCompany.isBlank()) {
                                    Toast.makeText(context, "Enter Dealer or Customer Name before adding to follow-up", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                val saved = buildCurrentSavedQuotation()
                                onSendToFollowup(saved)
                                Toast.makeText(
                                    context,
                                    if (isLinkedOrder) "Updated ${saved.quoteRef} in Sales Follow-up!" else "Added ${saved.quoteRef} to Sales Follow-up!",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D7A70))
                        ) {
                            Text(
                                if (isLinkedOrder) "↻ Update Sales Follow-up (Incl. GST)" else "+ Add to Sales Follow-up (Incl. GST)",
                                fontWeight = FontWeight.ExtraBold
                            )
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    val saved = buildCurrentSavedQuotation()
                                    onQuotationSaved(saved)
                                    Toast.makeText(context, "Saved to History (${saved.quoteRef})", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(vertical = 6.dp)
                            ) {
                                Text("Save to History", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = { resetToNewQuote() },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(vertical = 6.dp)
                            ) {
                                Text("Fresh Quote", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ==========================================
// 3. QUOTATION HISTORY SCREEN
// ==========================================
@Composable
fun QuotationHistoryScreen(
    history: List<SavedQuotation>,
    linkedQuoteIds: Set<String> = emptySet(),
    onBeforeExternalShare: () -> Unit = {},
    onEditQuote: (SavedQuotation) -> Unit,
    onDeleteQuote: (String) -> Unit,
    onSendToFollowup: (SavedQuotation) -> Unit = {}
) {
    val context = LocalContext.current
    val sub = MaterialTheme.colorScheme.onSurfaceVariant
    var searchQuery by remember { mutableStateOf("") }

    val filtered = remember(searchQuery, history) {
        val q = searchQuery.trim().lowercase(Locale.US)
        if (q.isEmpty()) history
        else history.filter {
            it.customerCompany.lowercase(Locale.US).contains(q) ||
                it.customerName.lowercase(Locale.US).contains(q) ||
                it.quoteRef.lowercase(Locale.US).contains(q) ||
                it.dealerName.lowercase(Locale.US).contains(q) ||
                it.lines.any { l -> l.product.name.lowercase(Locale.US).contains(q) }
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            label = { Text("Search saved quotes (Customer, Ref, Dealer, Product)...") },
            singleLine = true,
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    TextButton(onClick = { searchQuery = "" }) { Text("✕") }
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Text("Saved Quotations (${filtered.size})", fontSize = 12.sp, color = sub)
        Spacer(Modifier.height(8.dp))

        if (filtered.isEmpty()) {
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest)
            ) {
                Text(
                    "No quotations saved yet. Generate or save a quotation from 'Make Quotation' and it will appear here for future viewing, sharing, or editing.",
                    modifier = Modifier.padding(16.dp),
                    color = sub,
                    fontSize = 13.sp
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.id }) { quote ->
                    Card(
                        Modifier
                            .fillMaxWidth()
                            .animateItem(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        quote.quoteRef,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                                Text(quote.dateStr, fontSize = 12.sp, color = sub)
                            }
                            Text(
                                quote.customerCompany,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            if (quote.customerName.isNotBlank() || quote.dealerName.isNotBlank()) {
                                Text(
                                    buildString {
                                        if (quote.customerName.isNotBlank()) append("Attn: ${quote.customerName}")
                                        if (quote.dealerName.isNotBlank()) {
                                            if (isNotEmpty()) append(" • ")
                                            append("Dealer: ${quote.dealerName}")
                                        }
                                    },
                                    fontSize = 12.sp,
                                    color = sub
                                )
                            }
                            Text(
                                "${quote.lines.size} item(s): " + quote.lines.joinToString(", ") { "${it.product.name} (×${it.qty})" },
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Net Total: ${formatInr(quote.totalNetBasic)}", fontSize = 12.sp, color = sub)
                                Text(
                                    "Final: ${formatInr(quote.grandTotal)}",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Button(
                                    onClick = { onEditQuote(quote) },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                                ) {
                                    Text("Edit", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = { onBeforeExternalShare(); generateAndShareQuotationPdf(context, quote, previewOnly = true) },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                                ) {
                                    Text("Preview", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = { onBeforeExternalShare(); generateAndShareQuotationPdf(context, quote, previewOnly = false) },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                                ) {
                                    Text("Share", fontSize = 12.sp)
                                }
                                TextButton(
                                    onClick = { onDeleteQuote(quote.id) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                                ) {
                                    Text("Del", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                                }
                            }
                            val alreadyLinked = linkedQuoteIds.contains(quote.id)
                            Button(
                                onClick = {
                                    if (quote.dealerName.isBlank() && quote.customerCompany.isBlank()) {
                                        Toast.makeText(context, "Edit quote and add a Dealer or Customer name first", Toast.LENGTH_SHORT).show()
                                        return@Button
                                    }
                                    onSendToFollowup(quote)
                                    Toast.makeText(
                                        context,
                                        if (alreadyLinked) "Updated ${quote.quoteRef} in Sales Follow-up!" else "Added ${quote.quoteRef} to Sales Follow-up!",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D7A70))
                            ) {
                                Text(
                                    if (alreadyLinked) "↻ Update Sales Follow-up" else "+ Add to Sales Follow-up",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

fun buildTextQuotation(q: SavedQuotation): String {
    val sb = StringBuilder()
    sb.append("*$COMPANY_NAME*\n")
    sb.append("_${COMPANY_ADDRESS}_\n\n")
    sb.append("*QUOTATION / COMMERCIAL OFFER*\n")
    sb.append("Ref: ${q.quoteRef} | Date: ${q.dateStr}\n")
    sb.append("*To:* ${q.customerCompany}")
    if (q.customerName.isNotBlank()) sb.append(" (Attn: ${q.customerName})")
    sb.append("\n\n")

    q.lines.forEachIndexed { idx, l ->
        sb.append("${idx + 1}. *${l.product.name}* (${l.product.code}) — Qty: ${l.qty}\n")
        sb.append("   Net Basic: ${formatInr(l.lineTaxableBasic)} + GST (${f2(l.product.gstPercent)}%): ${formatInr(l.lineGstAmount)} = *Final Amount: ${formatInr(l.lineTotalInclGst)}*\n\n")
    }

    sb.append("*Net Total (Excl. GST):* ${formatInr(q.totalNetBasic)}\n")
    sb.append("*Total GST:* ${formatInr(q.totalGst)}\n")
    sb.append("*Final Amount (Incl. GST): ${formatInr(q.grandTotal)}*\n\n")

    sb.append("*Terms & Conditions:*\n")
    val dealerText = if (q.dealerName.isNotBlank()) q.dealerName else "Authorized Channel Partner"
    sb.append("1. *Billing:* Billing will be done through our Authorized Channel Partner — *$dealerText*.\n")
    sb.append("2. *Delivery Charges:* Delivery is free for Ground Floor; any additional floor or mezzanine floor delivery charges will be extra.\n")
    sb.append("3. *Payment:* 100% Advance.\n")
    sb.append("4. *Delivery Schedule:* ${q.deliveryWeeks} Weeks from receipt of clear PO & advance.\n")
    sb.append("5. *Offer Validity:* ${q.validityDays} Days.\n")
    if (q.extraRemarks.isNotBlank()) {
        sb.append("6. *Note:* ${q.extraRemarks}\n")
    }
    sb.append("\nWarm Regards,\n*$SIGNATORY_NAME*\n$SIGNATORY_ROLE\nMob: $SIGNATORY_PHONE\nEmail: $SIGNATORY_EMAIL\n$COMPANY_NAME\n$COMPANY_ADDRESS")
    return sb.toString()
}

private fun twoDigitWords(n: Int): String {
    val ones = arrayOf(
        "", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine",
        "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen",
        "Seventeen", "Eighteen", "Nineteen"
    )
    val tens = arrayOf("", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety")
    return when {
        n == 0 -> ""
        n < 20 -> ones[n]
        n % 10 == 0 -> tens[n / 10]
        else -> "${tens[n / 10]} ${ones[n % 10]}"
    }
}

private fun numberToIndianWords(num: Long): String {
    if (num == 0L) return "Zero"
    var n = num
    val parts = mutableListOf<String>()
    val crore = n / 10_000_000L
    if (crore > 0) {
        parts.add("${numberToIndianWords(crore)} Crore")
        n %= 10_000_000L
    }
    val lakh = n / 100_000L
    if (lakh > 0) {
        parts.add("${twoDigitWords(lakh.toInt())} Lakh")
        n %= 100_000L
    }
    val thousand = n / 1_000L
    if (thousand > 0) {
        parts.add("${twoDigitWords(thousand.toInt())} Thousand")
        n %= 1_000L
    }
    val hundred = n / 100L
    if (hundred > 0) {
        parts.add("${twoDigitWords(hundred.toInt())} Hundred")
        n %= 100L
    }
    if (n > 0) {
        parts.add(twoDigitWords(n.toInt()))
    }
    return parts.joinToString(" ")
}

fun amountToIndianWords(amount: Double): String {
    val totalPaise = (kotlin.math.abs(amount) * 100.0).roundToLong()
    val rupees = totalPaise / 100L
    val paise = (totalPaise % 100L).toInt()
    val prefix = "Rupees ${numberToIndianWords(rupees)}"
    return if (paise > 0) "$prefix and ${twoDigitWords(paise)} Paise Only" else "$prefix Only"
}

private fun formatPdfAmount(amount: Double): String {
    val nf = NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN"))
    nf.maximumFractionDigits = 2
    nf.minimumFractionDigits = 2
    return nf.format(amount)
}

private fun wrapPdfText(text: String, paint: Paint, maxWidth: Float): List<String> {
    if (text.isBlank()) return emptyList()
    val words = text.trim().split(Regex("\\s+"))
    val lines = mutableListOf<String>()
    var current = StringBuilder()
    for (w in words) {
        val candidate = if (current.isEmpty()) w else "$current $w"
        if (paint.measureText(candidate) <= maxWidth) {
            current = StringBuilder(candidate)
        } else {
            if (current.isNotEmpty()) lines.add(current.toString())
            current = StringBuilder(w)
        }
    }
    if (current.isNotEmpty()) lines.add(current.toString())
    return lines
}

private fun decodePdfLogo(context: Context, resId: Int, blendWhiteFraction: Float = 0f): Bitmap? {
    val opts = BitmapFactory.Options().apply {
        inScaled = false
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val raw = BitmapFactory.decodeResource(context.resources, resId, opts) ?: return null
    val out = Bitmap.createBitmap(raw.width, raw.height, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(out)
    c.drawColor(android.graphics.Color.WHITE)
    val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        alpha = ((1f - blendWhiteFraction.coerceIn(0f, 1f)) * 255f).toInt()
    }
    c.drawBitmap(raw, 0f, 0f, p)
    if (raw !== out) raw.recycle()
    return out
}

private fun drawBitmapFit(
    canvas: android.graphics.Canvas,
    bmp: Bitmap,
    dst: RectF,
    alpha: Int = 255,
    alignRight: Boolean = false
) {
    val bmpW = bmp.width.toFloat()
    val bmpH = bmp.height.toFloat()
    if (bmpW <= 0f || bmpH <= 0f) return
    val scale = minOf(dst.width() / bmpW, dst.height() / bmpH)
    val drawW = bmpW * scale
    val drawH = bmpH * scale
    val left = if (alignRight) dst.right - drawW else dst.left + (dst.width() - drawW) / 2f
    val top = dst.top + (dst.height() - drawH) / 2f
    val outRect = RectF(left, top, left + drawW, top + drawH)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        this.alpha = alpha.coerceIn(0, 255)
    }
    canvas.drawBitmap(bmp, Rect(0, 0, bmp.width, bmp.height), outRect, paint)
}

fun generateAndShareQuotationPdf(
    context: Context,
    q: SavedQuotation,
    previewOnly: Boolean = false
) {
    var gunneboBmp: Bitmap? = null
    var gunneboWmBmp: Bitmap? = null
    var steelageBmp: Bitmap? = null
    try {
        gunneboBmp = decodePdfLogo(context, R.drawable.gunnebo_g_logo, blendWhiteFraction = 0f)
        gunneboWmBmp = decodePdfLogo(context, R.drawable.gunnebo_g_logo, blendWhiteFraction = 0.92f)
        steelageBmp = decodePdfLogo(context, R.drawable.steelage_chubb_logo, blendWhiteFraction = 0f)

        val pdf = PdfDocument()
        // A4 size at 72 DPI: 595 x 842 pts
        val pageWidth = 595
        val pageHeight = 842
        val pageWf = pageWidth.toFloat()
        val pageHf = pageHeight.toFloat()
        val margin = 28f
        val contentRight = pageWf - margin
        val contentWidth = contentRight - margin

        // Official Gunnebo & Steelage Palette — White-first with crisp light blue accents
        val cDeepBlue = android.graphics.Color.rgb(5, 82, 138)     // Official Steelage #05528A
        val cSky = android.graphics.Color.rgb(0, 144, 212)         // Official Gunnebo #0090D4
        val cTint = android.graphics.Color.rgb(242, 248, 252)      // Very soft #F2F8FC
        val cTintAlt = android.graphics.Color.rgb(248, 251, 254)   // Whisper #F8FBFE
        val cBorder = android.graphics.Color.rgb(203, 213, 225)    // Crisp slate #CBD5E1
        val cBorderBlue = android.graphics.Color.rgb(186, 217, 236)// Light blue #BAD9EC
        val cGuide = android.graphics.Color.rgb(226, 236, 245)     // Faint table rule
        val cTextDark = android.graphics.Color.rgb(15, 23, 42)     // #0F172A
        val cTextMuted = android.graphics.Color.rgb(71, 85, 105)   // #475569

        val pWhite = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; style = Paint.Style.FILL }
        val pSky = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cSky; style = Paint.Style.FILL }
        val pDeepBlue = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cDeepBlue; style = Paint.Style.FILL }
        val pTint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cTint; style = Paint.Style.FILL }
        val pTintAlt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cTintAlt; style = Paint.Style.FILL }
        val pBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cBorder; strokeWidth = 0.8f; style = Paint.Style.STROKE }
        val pBorderBlue = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cBorderBlue; strokeWidth = 0.9f; style = Paint.Style.STROKE }
        val pBorderGuide = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cGuide; strokeWidth = 0.6f; style = Paint.Style.STROKE }
        val pFrameOuter = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cBorderBlue; strokeWidth = 1.0f; style = Paint.Style.STROKE }
        val pAccentLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cSky; strokeWidth = 1.2f; style = Paint.Style.STROKE }

        val pCompanyDark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cDeepBlue
            textSize = 13.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val pTaglineBlue = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cSky
            textSize = 8.0f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val pAddrMuted = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cTextMuted
            textSize = 7.3f
        }
        val pSectionTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cDeepBlue
            textSize = 7.6f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val pTitleBar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cDeepBlue
            textSize = 11.2f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val pBold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cTextDark
            textSize = 8.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val pBoldRight = Paint(pBold).apply { textAlign = Paint.Align.RIGHT }
        val pBoldBlue = Paint(pBold).apply { color = cDeepBlue }
        val pRegular = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cTextDark
            textSize = 8.2f
        }
        val pRegularRight = Paint(pRegular).apply { textAlign = Paint.Align.RIGHT }
        val pRegularCenter = Paint(pRegular).apply { textAlign = Paint.Align.CENTER }
        val pSmallMuted = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cTextMuted
            textSize = 7.3f
        }
        val pSmallMutedRight = Paint(pSmallMuted).apply { textAlign = Paint.Align.RIGHT }
        val pTableHeader = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 7.7f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val pTableHeaderRight = Paint(pTableHeader).apply { textAlign = Paint.Align.RIGHT }
        val pTableHeaderCenter = Paint(pTableHeader).apply { textAlign = Paint.Align.CENTER }

        // Precompute table columns (Clean: NO Unit Basic & NO Discount %)
        val colSrCenter = margin + 14f
        val colDescX = margin + 32f
        val colDescMaxW = 240f
        val colQtyCenter = 316f
        val colNetRight = 406f
        val colGstRight = 472f
        val colFinalRight = contentRight - 8f

        val rowLayouts = q.lines.map { line ->
            val nameLines = wrapPdfText(line.product.name, pBold, colDescMaxW).take(3)
            val rowH = kotlin.math.max(30f, 16f + nameLines.size * 10.5f)
            Triple(line, nameLines, rowH)
        }

        val firstPageTableStart = 238f
        val contPageTableStart = 96f
        val footerTopY = 798f
        val finalPageBottomReserve = 312f
        val finalPageTableLimit = footerTopY - finalPageBottomReserve // ~486f
        val contPageTableLimit = footerTopY - 26f // ~772f

        val pages = mutableListOf<List<Triple<QuoteLine, List<String>, Float>>>()
        var cursor = 0
        var isFirst = true
        while (cursor < rowLayouts.size || pages.isEmpty()) {
            val startY = if (isFirst) firstPageTableStart else contPageTableStart
            var yAcc = startY
            val currentPageRows = mutableListOf<Triple<QuoteLine, List<String>, Float>>()
            while (cursor < rowLayouts.size) {
                val rH = rowLayouts[cursor].third
                val isPotentiallyLast = (cursor == rowLayouts.lastIndex)
                val limit = if (isPotentiallyLast) finalPageTableLimit else contPageTableLimit
                if (currentPageRows.isNotEmpty() && yAcc + rH > limit) break
                currentPageRows.add(rowLayouts[cursor])
                yAcc += rH
                cursor++
            }
            pages.add(currentPageRows)
            isFirst = false
            if (cursor >= rowLayouts.size) break
        }
        val lastPageStart = if (pages.size == 1) firstPageTableStart else contPageTableStart
        val lastPageRowsH = pages.last().sumOf { it.third.toDouble() }.toFloat()
        if (lastPageStart + lastPageRowsH > finalPageTableLimit) {
            pages.add(emptyList())
        }
        val totalPages = pages.size

        fun drawFullPageDecor(canvas: android.graphics.Canvas, pageNum: Int, isFirstPage: Boolean) {
            // 1. Clean pure white full-page base
            canvas.drawRect(0f, 0f, pageWf, pageHf, pWhite)

            // Subtle airy white-to-ice top edge tint (very light, keeps page predominantly white)
            val subtleTop = Paint().apply {
                shader = LinearGradient(
                    0f, 0f, 0f, 120f,
                    android.graphics.Color.rgb(245, 250, 254),
                    android.graphics.Color.WHITE,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, pageWf, 120f, subtleTop)

            // 2. Subtle Centered Official Gunnebo "G." Watermark (pre-blended opaque bitmap for all PDF viewers)
            gunneboWmBmp?.let { wmBmp ->
                drawBitmapFit(
                    canvas,
                    wmBmp,
                    RectF(pageWf / 2f - 88f, pageHf * 0.44f - 88f, pageWf / 2f + 88f, pageHf * 0.44f + 88f)
                )
            }

            // 3. Delicate Full-Page Outer Blue Border Frame
            canvas.drawRect(14f, 14f, pageWf - 14f, pageHf - 14f, pFrameOuter)
            // Crisp official Gunnebo blue top stripe
            canvas.drawRect(14f, 14f, pageWf - 14f, 19f, pSky)

            // 4. Clean White Header Band with Official Logos
            if (isFirstPage) {
                // Left: Official Gunnebo "G." Logo
                gunneboBmp?.let { gBmp ->
                    drawBitmapFit(canvas, gBmp, RectF(margin, 32f, margin + 52f, 84f))
                }

                // Center: Company Name, Tagline, Address
                canvas.drawText(COMPANY_NAME.uppercase(Locale.US), 90f, 46f, pCompanyDark)
                canvas.drawText(COMPANY_TAGLINE, 90f, 59f, pTaglineBlue)
                val addrLines = wrapPdfText(COMPANY_ADDRESS, pAddrMuted, 285f)
                var ay = 72f
                addrLines.take(2).forEach {
                    canvas.drawText(it, 90f, ay, pAddrMuted)
                    ay += 10f
                }
                canvas.drawText("Mob: $SIGNATORY_PHONE   |   Email: $SIGNATORY_EMAIL", 90f, 95f, pAddrMuted)

                // Subtle vertical divider before Steelage / Chubbsafes logo
                canvas.drawLine(418f, 30f, 418f, 94f, pBorder)

                // Right: Official STEELAGE + Chubbsafes ("Trusted the world over.") logo
                steelageBmp?.let { sBmp ->
                    drawBitmapFit(canvas, sBmp, RectF(428f, 28f, contentRight, 94f), alignRight = true)
                }

                // Thin accent divider below white letterhead
                canvas.drawLine(margin, 108f, contentRight, 108f, pAccentLine)

                // Title Strip below Header (very soft blue-white tint)
                val titleRect = RectF(margin, 118f, contentRight, 144f)
                canvas.drawRoundRect(titleRect, 4f, 4f, pTint)
                canvas.drawRoundRect(titleRect, 4f, 4f, pBorderBlue)
                canvas.drawRect(margin, 118f, margin + 4f, 144f, pSky)
                canvas.drawText("COMMERCIAL QUOTATION / PROPOSAL", margin + 12f, 135f, pTitleBar)
                val refRight = Paint(pBoldBlue).apply { textAlign = Paint.Align.RIGHT; textSize = 8.2f }
                canvas.drawText("Ref: ${q.quoteRef}   |   Date: ${q.dateStr}", contentRight - 10f, 134.5f, refRight)

                // Two-Column Clean White Customer & Partner Details Cards
                val cardTop = 152f
                val cardBottom = 224f
                val leftCardRight = 328f
                val rightCardLeft = 338f

                // Left Card: Customer
                val custRect = RectF(margin, cardTop, leftCardRight, cardBottom)
                canvas.drawRoundRect(custRect, 4f, 4f, pWhite)
                canvas.drawRoundRect(custRect, 4f, 4f, pBorderBlue)
                canvas.drawRect(margin, cardTop, leftCardRight, cardTop + 16f, pTint)
                canvas.drawLine(margin, cardTop + 16f, leftCardRight, cardTop + 16f, pBorderBlue)
                canvas.drawText("QUOTATION PREPARED FOR", margin + 8f, cardTop + 11f, pSectionTitle)
                canvas.drawText(q.customerCompany, margin + 8f, cardTop + 30f, Paint(pBold).apply { textSize = 9.8f })
                var cyInfo = cardTop + 42.5f
                if (q.customerName.isNotBlank()) {
                    canvas.drawText("Kind Attn: ${q.customerName}", margin + 8f, cyInfo, pRegular)
                    cyInfo += 11f
                }
                if (q.customerPhone.isNotBlank()) {
                    canvas.drawText("Contact / Location: ${q.customerPhone}", margin + 8f, cyInfo, pRegular)
                    cyInfo += 11f
                }
                canvas.drawText(
                    "Subject: Commercial Offer — Physical Security Solutions",
                    margin + 8f,
                    kotlin.math.min(cardBottom - 7f, cyInfo + 1f),
                    pSmallMuted
                )

                // Right Card: Authorized Channel Partner & Quote Info
                val partnerRect = RectF(rightCardLeft, cardTop, contentRight, cardBottom)
                canvas.drawRoundRect(partnerRect, 4f, 4f, pWhite)
                canvas.drawRoundRect(partnerRect, 4f, 4f, pBorderBlue)
                canvas.drawRect(rightCardLeft, cardTop, contentRight, cardTop + 16f, pTint)
                canvas.drawLine(rightCardLeft, cardTop + 16f, contentRight, cardTop + 16f, pBorderBlue)
                canvas.drawText("CHANNEL PARTNER & OFFER INFO", rightCardLeft + 8f, cardTop + 11f, pSectionTitle)
                val dealerVal = q.dealerName.ifBlank { "Authorized Channel Partner" }
                val metaPairs = listOf(
                    "Channel Partner:" to dealerVal.take(28),
                    "Delivery Schedule:" to "${q.deliveryWeeks} Weeks (ex clear PO)",
                    "Offer Validity:" to "${q.validityDays} Days from Quote Date",
                    "Currency / Tax:" to "INR (Rs.)  •  GST Applicable"
                )
                var my = cardTop + 29f
                metaPairs.forEach { (k, v) ->
                    canvas.drawText(k, rightCardLeft + 8f, my, pSmallMuted)
                    canvas.drawText(v, rightCardLeft + 82f, my, Paint(pBold).apply { textSize = 7.6f })
                    my += 11.5f
                }
            } else {
                // Compact white branded header for continuation pages
                gunneboBmp?.let { gBmp ->
                    drawBitmapFit(canvas, gBmp, RectF(margin, 26f, margin + 32f, 58f))
                }
                canvas.drawText(COMPANY_NAME.uppercase(Locale.US), margin + 40f, 38f, Paint(pCompanyDark).apply { textSize = 11f })
                canvas.drawText("Ref: ${q.quoteRef}   |   Customer: ${q.customerCompany}   |   Date: ${q.dateStr}", margin + 40f, 52f, pAddrMuted)
                steelageBmp?.let { sBmp ->
                    drawBitmapFit(canvas, sBmp, RectF(contentRight - 96f, 24f, contentRight, 60f), alignRight = true)
                }
                canvas.drawLine(margin, 66f, contentRight, 66f, pAccentLine)
                canvas.drawText("QUOTATION (CONTD.) — PAGE $pageNum OF $totalPages", margin, 84f, pSectionTitle)
            }

            // 5. Clean Slim Soft-Tinted Footer Band (less blue, crisp white-blue corporate finish)
            canvas.drawRect(15f, footerTopY, pageWf - 15f, pageHf - 15f, pTint)
            canvas.drawLine(14f, footerTopY, pageWf - 14f, footerTopY, pAccentLine)
            gunneboBmp?.let { gBmp ->
                drawBitmapFit(canvas, gBmp, RectF(margin, footerTopY + 7f, margin + 17f, footerTopY + 24f))
            }
            canvas.drawText(
                COMPANY_BRANDS,
                margin + 24f,
                footerTopY + 13.5f,
                Paint(pSectionTitle).apply { textSize = 7.4f }
            )
            canvas.drawText(
                "Thane Office: $COMPANY_ADDRESS   •   $COMPANY_WEBSITE",
                margin + 24f,
                footerTopY + 24f,
                Paint(pAddrMuted).apply { textSize = 6.5f }
            )
            val pgPaint = Paint(pSectionTitle).apply {
                textSize = 7.5f
                textAlign = Paint.Align.RIGHT
            }
            canvas.drawText("Page $pageNum of $totalPages", contentRight, footerTopY + 13.5f, pgPaint)
            canvas.drawText(
                "Computer Generated Genuine Offer",
                contentRight,
                footerTopY + 24f,
                Paint(pAddrMuted).apply { textSize = 6.3f; textAlign = Paint.Align.RIGHT }
            )
        }

        fun drawTableHeader(canvas: android.graphics.Canvas, yPos: Float) {
            val h = 23f
            canvas.drawRect(margin, yPos, contentRight, yPos + h, pDeepBlue)
            canvas.drawText("#", colSrCenter, yPos + 14.5f, pTableHeaderCenter)
            canvas.drawText("Item Code & Description", colDescX, yPos + 14.5f, pTableHeader)
            canvas.drawText("Qty", colQtyCenter, yPos + 14.5f, pTableHeaderCenter)
            canvas.drawText("Net Basic (Rs.)", colNetRight, yPos + 14.5f, pTableHeaderRight)
            canvas.drawText("GST (Rs.)", colGstRight, yPos + 14.5f, pTableHeaderRight)
            canvas.drawText("Final Amt (Rs.)", colFinalRight, yPos + 14.5f, pTableHeaderRight)
        }

        var globalIdx = 0
        pages.forEachIndexed { pageIdx, pageRows ->
            val pageNum = pageIdx + 1
            val isFirstPage = pageIdx == 0
            val isLastPage = pageIdx == pages.lastIndex
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
            val canvas = page.canvas

            drawFullPageDecor(canvas, pageNum, isFirstPage)

            val tableStartY = if (isFirstPage) firstPageTableStart else contPageTableStart
            var y = tableStartY

            if (pageRows.isNotEmpty()) {
                drawTableHeader(canvas, y)
                y += 23f

                pageRows.forEach { (line, nameLines, rowH) ->
                    if (globalIdx % 2 == 1) {
                        canvas.drawRect(margin, y, contentRight, y + rowH, Paint(pTintAlt).apply { alpha = 195 })
                    }
                    canvas.drawRect(margin, y, contentRight, y + rowH, pBorderBlue)

                    listOf(margin + 28f, 298f, 334f, 414f, 480f).forEach { vx ->
                        canvas.drawLine(vx, y, vx, y + rowH, pBorderGuide)
                    }

                    canvas.drawText("${globalIdx + 1}", colSrCenter, y + 14f, pRegularCenter)
                    var ty = y + 12f
                    nameLines.forEach { nl ->
                        canvas.drawText(nl, colDescX, ty, pBold)
                        ty += 10.2f
                    }
                    canvas.drawText("Code: ${line.product.code}", colDescX, ty + 1f, pSmallMuted)

                    canvas.drawText("${line.qty}", colQtyCenter, y + 15f, pRegularCenter)
                    canvas.drawText(formatPdfAmount(line.lineTaxableBasic), colNetRight, y + 15f, pRegularRight)
                    canvas.drawText("${f2(line.product.gstPercent)}%", colGstRight, y + 12f, pSmallMutedRight)
                    canvas.drawText(formatPdfAmount(line.lineGstAmount), colGstRight, y + 23f, pRegularRight)
                    canvas.drawText(formatPdfAmount(line.lineTotalInclGst), colFinalRight, y + 15f, pBoldRight)

                    y += rowH
                    globalIdx++
                }
            }

            // Full-page visual fill: clean faint ruled guide rows on last page so entire A4 sheet is balanced
            if (isLastPage) {
                val targetTableBottom = 474f
                if (y < targetTableBottom && pageRows.isNotEmpty()) {
                    val emptyH = 26f
                    var gy = y
                    while (gy + emptyH <= targetTableBottom) {
                        canvas.drawRect(margin, gy, contentRight, gy + emptyH, pBorderGuide)
                        listOf(margin + 28f, 298f, 334f, 414f, 480f).forEach { vx ->
                            canvas.drawLine(vx, gy, vx, gy + emptyH, pBorderGuide)
                        }
                        gy += emptyH
                    }
                    if (targetTableBottom - y >= 50f) {
                        val notePaint = Paint(pSmallMuted).apply {
                            textAlign = Paint.Align.CENTER
                            color = android.graphics.Color.argb(150, 71, 85, 105)
                            typeface = Typeface.create(Typeface.DEFAULT, Typeface.ITALIC)
                        }
                        canvas.drawText(
                            "— End of Quotation Items (${q.lines.size} item${if (q.lines.size == 1) "" else "s"}) —",
                            (margin + contentRight) / 2f,
                            y + 16f,
                            notePaint
                        )
                    }
                    y = gy
                }
                if (pageRows.isNotEmpty()) {
                    canvas.drawLine(margin, y, contentRight, y, pDeepBlue)
                }

                // Anchor lower executive sections cleanly right down to the footer
                val sumTop = kotlin.math.max(y + 12f, 488f)
                val sumH = 74f

                // Left Box: Amount in Words (clean white with soft blue header)
                val wordsRect = RectF(margin, sumTop, 326f, sumTop + sumH)
                canvas.drawRoundRect(wordsRect, 4f, 4f, pWhite)
                canvas.drawRoundRect(wordsRect, 4f, 4f, pBorderBlue)
                canvas.drawRect(margin, sumTop, 326f, sumTop + 16f, pTint)
                canvas.drawLine(margin, sumTop + 16f, 326f, sumTop + 16f, pBorderBlue)
                canvas.drawText("FINAL AMOUNT IN WORDS (INR)", margin + 8f, sumTop + 11f, Paint(pSectionTitle).apply { textSize = 7.3f })
                val wordLines = wrapPdfText(amountToIndianWords(q.grandTotal), pBoldBlue, 282f)
                var wy = sumTop + 31f
                wordLines.take(3).forEach { wl ->
                    canvas.drawText(wl, margin + 8f, wy, Paint(pBoldBlue).apply { textSize = 8.4f })
                    wy += 11f
                }
                canvas.drawText("Note: Pricing is valid for this offer only. E. & O.E.", margin + 8f, sumTop + sumH - 8f, pSmallMuted)

                // Right Box: Quotation Totals Summary Card (clean white + soft blue highlight row)
                val sumLeft = 336f
                val sumRect = RectF(sumLeft, sumTop, contentRight, sumTop + sumH)
                canvas.drawRoundRect(sumRect, 4f, 4f, pWhite)
                canvas.drawRoundRect(sumRect, 4f, 4f, pBorderBlue)

                canvas.drawText("Net Total (Excl. GST):", sumLeft + 10f, sumTop + 17f, pRegular)
                canvas.drawText(formatPlainInr(q.totalNetBasic), contentRight - 10f, sumTop + 17f, pRegularRight)
                canvas.drawLine(sumLeft + 8f, sumTop + 24f, contentRight - 8f, sumTop + 24f, pBorderGuide)

                canvas.drawText("Total GST:", sumLeft + 10f, sumTop + 38f, pRegular)
                canvas.drawText("+ ${formatPlainInr(q.totalGst)}", contentRight - 10f, sumTop + 38f, pRegularRight)

                canvas.drawRect(sumLeft, sumTop + 47f, contentRight, sumTop + sumH, pTint)
                canvas.drawLine(sumLeft, sumTop + 47f, contentRight, sumTop + 47f, pSky)
                canvas.drawText("FINAL AMOUNT:", sumLeft + 10f, sumTop + 64f, Paint(pBold).apply { textSize = 9.4f; color = cDeepBlue })
                canvas.drawText(formatPlainInr(q.grandTotal), contentRight - 10f, sumTop + 64f, Paint(pBoldRight).apply { textSize = 9.6f; color = cDeepBlue })

                // Brand Trust Strip (soft tint, minimal blue)
                val trustTop = sumTop + sumH + 9f
                val trustH = 22f
                val trustRect = RectF(margin, trustTop, contentRight, trustTop + trustH)
                canvas.drawRoundRect(trustRect, 4f, 4f, pTintAlt)
                canvas.drawRoundRect(trustRect, 4f, 4f, pBorderBlue)
                val trustText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = cDeepBlue
                    textSize = 6.8f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(
                    "● BIS Certified Security Solutions   ● 250+ Yrs Global Gunnebo Heritage   ● Steelage — Since 1932   ● Pan-India Service",
                    (margin + contentRight) / 2f,
                    trustTop + 13.5f,
                    trustText
                )

                // Commercial Terms & Conditions Box (white body + soft header)
                val termsTop = trustTop + trustH + 9f
                val termsH = 92f
                val termsRect = RectF(margin, termsTop, contentRight, termsTop + termsH)
                canvas.drawRoundRect(termsRect, 4f, 4f, pWhite)
                canvas.drawRoundRect(termsRect, 4f, 4f, pBorderBlue)
                canvas.drawRect(margin, termsTop, contentRight, termsTop + 16f, pTint)
                canvas.drawLine(margin, termsTop + 16f, contentRight, termsTop + 16f, pBorderBlue)
                canvas.drawText("COMMERCIAL TERMS & CONDITIONS", margin + 8f, termsTop + 11f, pSectionTitle)

                val dealerDisplay = if (q.dealerName.isNotBlank()) q.dealerName else "our Authorized Channel Partner"
                val termsLines = mutableListOf(
                    "1. Billing: Billing will be executed through our Authorized Channel Partner — $dealerDisplay.",
                    "2. Delivery Charges: Free for Ground Floor delivery; any additional floor or mezzanine floor delivery charges will be extra.",
                    "3. Payment Terms: 100% Advance along with Purchase Order.",
                    "4. Delivery Schedule: ${q.deliveryWeeks} Weeks from receipt of technically & commercially clear PO and advance.",
                    "5. Offer Validity: ${q.validityDays} Days from the date of quotation."
                )
                if (q.extraRemarks.isNotBlank()) {
                    termsLines.add("6. Remarks: ${q.extraRemarks}")
                }
                var ty = termsTop + 28f
                termsLines.forEachIndexed { i, clause ->
                    val cPaint = if (i == 0) Paint(pBold).apply { textSize = 7.6f } else Paint(pRegular).apply { textSize = 7.5f }
                    val wrapped = wrapPdfText(clause, cPaint, contentWidth - 18f)
                    wrapped.forEach { wLine ->
                        if (ty < termsTop + termsH - 5f) {
                            canvas.drawText(wLine, margin + 8f, ty, cPaint)
                            ty += 10.2f
                        }
                    }
                    ty += 1.2f
                }

                // Dual Signature & Customer Acceptance Row (clean white cards with official Gunnebo G logo)
                val sigTop = termsTop + termsH + 10f
                val sigBottom = footerTopY - 10f
                val sigLeftRight = 352f
                val sigRightLeft = 362f

                // Left: Authorized Signatory
                val sigRect = RectF(margin, sigTop, sigLeftRight, sigBottom)
                canvas.drawRoundRect(sigRect, 4f, 4f, pWhite)
                canvas.drawRoundRect(sigRect, 4f, 4f, pBorderBlue)
                canvas.drawRect(margin, sigTop, sigLeftRight, sigTop + 15f, pTint)
                canvas.drawLine(margin, sigTop + 15f, sigLeftRight, sigTop + 15f, pBorderBlue)
                canvas.drawText("FOR ${COMPANY_NAME.uppercase(Locale.US)}", margin + 8f, sigTop + 10.5f, Paint(pSectionTitle).apply { textSize = 7.1f })
                gunneboBmp?.let { gBmp ->
                    drawBitmapFit(canvas, gBmp, RectF(sigLeftRight - 46f, sigTop + 24f, sigLeftRight - 10f, sigTop + 60f))
                }
                canvas.drawText(SIGNATORY_NAME, margin + 8f, sigTop + 31f, Paint(pBold).apply { textSize = 9.5f })
                canvas.drawText(SIGNATORY_ROLE, margin + 8f, sigTop + 42f, Paint(pRegular).apply { textSize = 7.8f })
                canvas.drawText("Mob: $SIGNATORY_PHONE  |  $SIGNATORY_EMAIL", margin + 8f, sigTop + 53f, Paint(pSmallMuted).apply { textSize = 7.1f })
                canvas.drawText("Authorized Signatory", margin + 8f, sigBottom - 7f, Paint(pBoldBlue).apply { textSize = 7.3f })

                // Right: Customer Acceptance
                val accRect = RectF(sigRightLeft, sigTop, contentRight, sigBottom)
                canvas.drawRoundRect(accRect, 4f, 4f, pWhite)
                canvas.drawRoundRect(accRect, 4f, 4f, pBorderBlue)
                canvas.drawRect(sigRightLeft, sigTop, contentRight, sigTop + 15f, pTint)
                canvas.drawLine(sigRightLeft, sigTop + 15f, contentRight, sigTop + 15f, pBorderBlue)
                canvas.drawText("CUSTOMER ACCEPTANCE", sigRightLeft + 8f, sigTop + 10.5f, Paint(pSectionTitle).apply { textSize = 7.1f })
                canvas.drawLine(sigRightLeft + 10f, sigBottom - 20f, contentRight - 10f, sigBottom - 20f, pBorder)
                canvas.drawText("Authorized Sign, Stamp & Date", sigRightLeft + 10f, sigBottom - 9f, Paint(pSmallMuted).apply { textSize = 7.0f })
            }

            pdf.finishPage(page)
        }

        val safeRef = q.quoteRef.replace("/", "_")
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(context.cacheDir, "${safeRef}_${stamp}.pdf")
        FileOutputStream(outFile).use { pdf.writeTo(it) }
        pdf.close()

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        if (previewOnly) {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                context.startActivity(Intent.createChooser(viewIntent, "Preview Quotation PDF"))
            } catch (_: Exception) {
                Toast.makeText(context, "No PDF viewer app found — opening share menu", Toast.LENGTH_SHORT).show()
                val shareFallback = Intent(Intent.ACTION_SEND).apply {
                    type = "application/pdf"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Quotation ${q.quoteRef} - ${q.customerCompany} ($COMPANY_NAME)")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(shareFallback, "Share Quotation PDF"))
            }
        } else {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Quotation ${q.quoteRef} - ${q.customerCompany} ($COMPANY_NAME)")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Share Quotation PDF"))
        }
    } catch (e: Exception) {
        Toast.makeText(context, "Error creating PDF: ${e.message}", Toast.LENGTH_LONG).show()
    } finally {
        gunneboBmp?.recycle()
        gunneboWmBmp?.recycle()
        steelageBmp?.recycle()
    }
}


// ==========================================
// 4. PRICE LIST + MANUAL ADD PRODUCT SCREEN
// ==========================================
@Composable
fun PriceListAndAddScreen(
    priceList: List<PriceItem>,
    onProductAdded: (PriceItem) -> Unit,
    onProductDeleted: (PriceItem) -> Unit,
    onSelectForCalc: (PriceItem, Boolean) -> Unit
) {
    val context = LocalContext.current
    val sub = MaterialTheme.colorScheme.onSurfaceVariant

    var showAddForm by remember { mutableStateOf(false) }
    var codeInput by remember { mutableStateOf("") }
    var nameInput by remember { mutableStateOf("") }
    var categoryInput by remember { mutableStateOf("Custom Item") }
    var basicInput by remember { mutableStateOf("") }
    var gstInput by remember { mutableStateOf("18") }
    var mrpInput by remember { mutableStateOf("") }
    var lastEditedPriceField by remember { mutableStateOf("BASIC") }

    fun recalcPrices(newBasic: String, newMrp: String, newGst: String, edited: String) {
        basicInput = newBasic
        mrpInput = newMrp
        gstInput = newGst
        lastEditedPriceField = edited

        val g = newGst.toDoubleOrNull() ?: 18.0
        val factor = 1.0 + (g / 100.0)
        if (edited == "BASIC") {
            val b = newBasic.toDoubleOrNull()
            mrpInput = if (b != null && factor > 0) f2(b * factor) else ""
        } else if (edited == "MRP") {
            val m = newMrp.toDoubleOrNull()
            basicInput = if (m != null && factor > 0) f2(m / factor) else ""
        } else if (edited == "GST") {
            if (lastEditedPriceField == "MRP") {
                val m = newMrp.toDoubleOrNull()
                basicInput = if (m != null && factor > 0) f2(m / factor) else ""
            } else {
                val b = newBasic.toDoubleOrNull()
                mrpInput = if (b != null && factor > 0) f2(b * factor) else ""
            }
        }
    }

    var query by remember { mutableStateOf("") }
    val filtered = remember(query, priceList) {
        if (query.trim().isEmpty()) priceList else searchProducts(priceList, query)
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Button(
            onClick = { showAddForm = !showAddForm },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                if (showAddForm) "▲ Hide Add Product Form" else "+ Add New Product Manually",
                fontWeight = FontWeight.Bold
            )
        }

        AnimatedVisibility(
            visible = showAddForm,
            enter = expandVertically(spring(dampingRatio = Spring.DampingRatioLowBouncy)) + fadeIn(tween(220)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(150))
        ) {
            Column {
                Spacer(Modifier.height(10.dp))
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                ) {
                Column(
                    Modifier
                        .padding(12.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Add Product to Master Price List", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = codeInput,
                            onValueChange = { codeInput = it },
                            label = { Text("Product Code *") },
                            placeholder = { Text("e.g. P0000999") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = categoryInput,
                            onValueChange = { categoryInput = it },
                            label = { Text("Category") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Item Name / Description *") },
                        placeholder = { Text("e.g. Defender Plus 61 KL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = basicInput,
                            onValueChange = {
                                val clean = it.filter { c -> c.isDigit() || c == '.' }
                                recalcPrices(clean, mrpInput, gstInput, "BASIC")
                            },
                            label = { Text("Basic Price *") },
                            singleLine = true,
                            modifier = Modifier.weight(1.1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                        OutlinedTextField(
                            value = gstInput,
                            onValueChange = {
                                val clean = it.filter { c -> c.isDigit() || c == '.' }
                                recalcPrices(basicInput, mrpInput, clean, "GST")
                            },
                            label = { Text("GST %") },
                            suffix = { Text("%") },
                            singleLine = true,
                            modifier = Modifier.weight(0.75f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                        OutlinedTextField(
                            value = mrpInput,
                            onValueChange = {
                                val clean = it.filter { c -> c.isDigit() || c == '.' }
                                recalcPrices(basicInput, clean, gstInput, "MRP")
                            },
                            label = { Text("With GST *") },
                            singleLine = true,
                            modifier = Modifier.weight(1.15f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                    }

                    Button(
                        onClick = {
                            val b = basicInput.toDoubleOrNull()
                            val m = mrpInput.toDoubleOrNull()
                            val g = gstInput.toDoubleOrNull() ?: 18.0
                            if (nameInput.isBlank() || b == null || m == null) {
                                Toast.makeText(context, "Please enter Item Name and Basic / With-GST Amount", Toast.LENGTH_SHORT).show()
                            } else {
                                val finalCode = codeInput.trim().ifEmpty { "CUST-${System.currentTimeMillis() % 100000}" }
                                onProductAdded(
                                    PriceItem(
                                        code = finalCode,
                                        name = nameInput.trim(),
                                        category = categoryInput.trim().ifEmpty { "Custom Item" },
                                        basic = b,
                                        mrp = m,
                                        gstPercent = g,
                                        isCustom = true
                                    )
                                )
                                codeInput = ""
                                nameInput = ""
                                basicInput = ""
                                mrpInput = ""
                                gstInput = "18"
                                showAddForm = false
                                Toast.makeText(context, "Product saved! Now available in Discount & Quotation.", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save Product", fontWeight = FontWeight.Bold)
                    }
                }
            }
            }
        }

        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search product in any format...") },
            placeholder = { Text("e.g. Cobra 94, Hallmark 276, AVA, 27012") },
            singleLine = true,
            trailingIcon = {
                if (query.isNotEmpty()) {
                    TextButton(onClick = { query = "" }) { Text("✕") }
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Showing ${filtered.size} of ${priceList.size} items • Tap Basic or Incl. to load in calculator",
            fontSize = 12.sp,
            color = sub
        )
        Spacer(Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filtered, key = { "${it.isCustom}_${it.code}_${it.name}" }) { item ->
                Card(
                    Modifier
                        .fillMaxWidth()
                        .animateItem(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                item.name,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                modifier = Modifier.weight(1f)
                            )
                            if (item.isCustom) {
                                TextButton(
                                    onClick = { onProductDeleted(item) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                ) {
                                    Text("Delete", color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
                                }
                            }
                        }
                        Text(
                            "${item.code} • ${item.category} • GST ${f2(item.gstPercent)}%",
                            fontSize = 12.sp,
                            color = sub
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onSelectForCalc(item, false) },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text("Basic: ${formatInr(item.basic)}", fontSize = 12.sp, maxLines = 1)
                            }
                            Button(
                                onClick = { onSelectForCalc(item, true) },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text("Incl: ${formatInr(item.mrp)}", fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ==========================================
// 5. UNIT CONVERTER SCREEN
// ==========================================
@Composable
fun UnitConverterScreen() {
    val units = listOf(
        Triple("MM", "Millimeters (mm)", 1.0),
        Triple("INCH", "Inches (in)", 25.4),
        Triple("CM", "Centimeters (cm)", 10.0),
        Triple("FEET", "Feet (ft)", 304.8)
    )

    var values by remember { mutableStateOf(units.associate { it.first to "" }) }
    var activeUnit by remember { mutableStateOf<String?>(null) }
    val sub = MaterialTheme.colorScheme.onSurfaceVariant

    fun onUnitChange(code: String, rawInput: String) {
        val clean = rawInput.filter { it.isDigit() || it == '.' }
        if (clean.count { it == '.' } > 1) return

        activeUnit = code
        if (clean.isEmpty()) {
            values = units.associate { it.first to "" }
            activeUnit = null
            return
        }

        val inputVal = clean.toDoubleOrNull()
        if (inputVal == null) {
            values = values.toMutableMap().apply { put(code, clean) }
            return
        }

        val factorToMm = units.first { it.first == code }.third
        val mmValue = inputVal * factorToMm

        values = units.associate { (uCode, _, uFactor) ->
            if (uCode == code) {
                uCode to clean
            } else {
                uCode to fmtNum(mmValue / uFactor)
            }
        }
    }

    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            "Enter a value in any unit below — the other three convert automatically.",
            color = sub,
            fontSize = 14.sp
        )

        units.forEach { (code, label, _) ->
            val isComputed = activeUnit != null && activeUnit != code && values[code]!!.isNotEmpty()
            OutlinedTextField(
                value = values[code]!!,
                onValueChange = { onUnitChange(code, it) },
                label = { Text(label) },
                suffix = { Text(code.lowercase()) },
                supportingText = if (isComputed) { { Text("Converted automatically") } } else null,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = if (isComputed)
                        MaterialTheme.colorScheme.secondary
                    else
                        MaterialTheme.colorScheme.outline
                )
            )
        }

        OutlinedButton(
            onClick = {
                values = units.associate { it.first to "" }
                activeUnit = null
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Clear all")
        }
    }
}

// ==========================================
// 6. STANDARD CALCULATOR SCREEN
// ==========================================
@Composable
fun CalcScreen() {
    var disp by remember { mutableStateOf("0") }
    var acc by remember { mutableStateOf<Double?>(null) }
    var op by remember { mutableStateOf<Char?>(null) }
    var fresh by remember { mutableStateOf(true) }

    fun num() = disp.toDoubleOrNull() ?: 0.0
    fun calc(a: Double, o: Char, b: Double) = when (o) {
        '+' -> a + b; '−' -> a - b; '×' -> a * b
        else -> if (b == 0.0) Double.NaN else a / b
    }
    fun show(x: Double) = if (x.isNaN() || x.isInfinite()) "Error" else fmtNum(x)

    fun press(k: String) {
        if (disp == "Error") { disp = "0"; acc = null; op = null; fresh = true; if (k == "AC") return }
        when (k) {
            "AC" -> { disp = "0"; acc = null; op = null; fresh = true }
            "⌫" -> if (!fresh) disp = if (disp.length <= 1 || (disp.length == 2 && disp[0] == '-')) "0" else disp.dropLast(1)
            "±" -> if (disp != "0") disp = if (disp.startsWith("-")) disp.drop(1) else "-$disp"
            "%" -> {
                val a = acc; val v = num()
                disp = show(if (a != null && (op == '+' || op == '−')) a * v / 100 else v / 100); fresh = true
            }
            "." -> if (fresh) { disp = "0."; fresh = false } else if ('.' !in disp) disp += "."
            "+", "−", "×", "÷" -> {
                val a = acc; val o = op
                if (a != null && o != null && !fresh) {
                    val r = calc(a, o, num()); disp = show(r); acc = if (r.isNaN() || r.isInfinite()) null else r
                } else acc = num()
                op = k[0]; fresh = true
            }
            "=" -> {
                val a = acc; val o = op
                if (a != null && o != null) { disp = show(calc(a, o, num())); acc = null; op = null; fresh = true }
            }
            else -> {
                if (!fresh && disp.length >= 15) return
                if (fresh) { disp = k; fresh = false } else disp = if (disp == "0") k else disp + k
            }
        }
    }

    val rows = listOf(listOf("AC", "±", "%", "÷"), listOf("7", "8", "9", "×"), listOf("4", "5", "6", "−"), listOf("1", "2", "3", "+"), listOf("⌫", "0", ".", "="))
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Card(
            Modifier.weight(1f).fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.Bottom,
                horizontalAlignment = Alignment.End
            ) {
                AnimatedContent(
                    targetState = if (acc != null && op != null) "${fmtNum(acc!!)} $op" else "",
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                    label = "calc_expr"
                ) { expr ->
                    Text(expr, fontSize = 20.sp, color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(4.dp))
                val targetSize by animateFloatAsState(
                    targetValue = if (disp.length > 11) 34f else 54f,
                    animationSpec = tween(160),
                    label = "calc_font_size"
                )
                AnimatedContent(
                    targetState = disp,
                    transitionSpec = {
                        (fadeIn(tween(110)) + slideInVertically(tween(120)) { it / 6 }) togetherWith
                            fadeOut(tween(80))
                    },
                    label = "calc_disp"
                ) { txt ->
                    Text(
                        txt,
                        fontSize = targetSize.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        rows.forEach { r ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                r.forEach { k -> CalcKey(k, Modifier.weight(1f)) { press(k) } }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
fun CalcKey(k: String, m: Modifier, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "calc_key_scale"
    )
    val mod = m
        .height(64.dp)
        .scale(scale)
    val isOp = k in listOf("÷", "×", "−", "+", "=")
    if (isOp)
        Button(
            onClick = onClick,
            modifier = mod,
            shape = RoundedCornerShape(16.dp),
            interactionSource = interactionSource,
            contentPadding = PaddingValues(0.dp)
        ) { Text(k, fontSize = 26.sp, fontWeight = FontWeight.Bold) }
    else
        FilledTonalButton(
            onClick = onClick,
            modifier = mod,
            shape = RoundedCornerShape(16.dp),
            interactionSource = interactionSource,
            contentPadding = PaddingValues(0.dp)
        ) { Text(k, fontSize = 22.sp, fontWeight = FontWeight.SemiBold) }
}
