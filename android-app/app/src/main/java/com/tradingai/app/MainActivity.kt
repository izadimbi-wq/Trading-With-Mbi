
package com.tradingai.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

private const val API_BASE =
    "https://trading-with-mbi-3.onrender.com"

private const val ACCOUNT_RISK_PERCENT = 1.0

private const val QUOTE_REFRESH_MS = 1000L
private const val ANALYSIS_REFRESH_MS = 30000L

private val FOREX_PAIRS = listOf(
    "EURUSD", "GBPUSD", "USDJPY", "USDCHF",
    "USDCAD", "AUDUSD", "NZDUSD",
    "EURGBP", "EURJPY", "EURCHF", "EURCAD",
    "EURAUD", "EURNZD",
    "GBPJPY", "GBPCHF", "GBPCAD",
    "GBPAUD", "GBPNZD",
    "AUDJPY", "AUDCHF", "AUDCAD", "AUDNZD",
    "NZDJPY", "NZDCHF", "NZDCAD",
    "CADJPY", "CADCHF", "CHFJPY"
)

private val TRADING_SYMBOLS =
    listOf("XAUUSD", "XAGUSD") + FOREX_PAIRS

private enum class AnalysisTimeframe(
    val title: String,
    val interval: String
) {
    M1("M1", "1m"),
    M5("M5", "5m"),
    M15("M15", "15m"),
    M30("M30", "30m"),
    H1("H1", "1h"),
    H4("H4", "4h"),
    D1("D1", "1d")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme {
                TradingDashboard()
            }
        }
    }
}

private data class Quote(
    val bid: Double,
    val ask: Double,
    val mid: Double,
    val spread: Double,
    val timestamp: String,
    val provider: String,
    val marketState: String,
    val stale: Boolean,
    val age: String
)

private data class ScreenState(
    val quote: Quote? = null,
    val analysis: JSONObject? = null,
    val quoteError: String? = null,
    val analysisError: String? = null,
    val quoteLoading: Boolean = true,
    val analysisLoading: Boolean = true
)

private enum class DashboardTab(val title: String) {
    SYMBOLS("نمادها"),
    ANALYSIS("تحلیل")
}

@Composable
private fun TradingDashboard() {

    var symbol by rememberSaveable {
        mutableStateOf("XAUUSD")
    }

    var balanceText by rememberSaveable {
        mutableStateOf("50")
    }

    var selectedTab by rememberSaveable {
        mutableStateOf(DashboardTab.SYMBOLS)
    }

    var selectedTimeframe by rememberSaveable {
        mutableStateOf(AnalysisTimeframe.M5)
    }

    var refresh by remember {
        mutableIntStateOf(0)
    }

    var state by remember {
        mutableStateOf(ScreenState())
    }

    val balance = balanceText.trim()
        .replace(',', '.')
        .toDoubleOrNull()

    val validBalance =
        balance != null &&
        balance.isFinite() &&
        balance > 0.0

    // مسیر اول: دریافت مستقل و سریع قیمت
    LaunchedEffect(symbol, refresh) {

        while (isActive) {

            try {

                val quote = withContext(Dispatchers.IO) {
                    loadQuote(symbol)
                }

                state = state.copy(
                    quote = quote,
                    quoteError = null,
                    quoteLoading = false
                )

            } catch (e: CancellationException) {
                throw e

            } catch (e: Exception) {

                state = state.copy(
                    quoteLoading = false,
                    quoteError = e.message
                        ?: "خطای دریافت قیمت"
                )
            }

            delay(QUOTE_REFRESH_MS)
        }
    }

    // مسیر دوم: تحلیل مستقل با تایم‌فریم انتخاب‌شده
    LaunchedEffect(
        symbol,
        balanceText,
        validBalance,
        selectedTimeframe,
        refresh
    ) {

        while (isActive) {

            if (!validBalance) {

                state = state.copy(
                    analysisLoading = false,
                    analysis = JSONObject()
                        .put("signal", "NO TRADE")
                        .put(
                            "signal_status",
                            "INVALID_ACCOUNT_BALANCE"
                        )
                        .put(
                            "signal_reason",
                            "موجودی باید عددی بزرگ‌تر از صفر باشد."
                        )
                )

            } else {

                try {

                    state = state.copy(
                        analysisLoading = true,
                        analysisError = null
                    )

                    val result = withContext(Dispatchers.IO) {
                        loadAnalysis(
                            symbol = symbol,
                            accountBalance = balance!!,
                            timeframe = selectedTimeframe
                        )
                    }

                    state = state.copy(
                        analysis = result,
                        analysisLoading = false,
                        analysisError = null
                    )

                } catch (e: CancellationException) {
                    throw e

                } catch (e: Exception) {

                    state = state.copy(
                        analysisLoading = false,
                        analysisError = e.message
                            ?: "خطای تحلیل",
                        analysis = JSONObject()
                            .put("signal", "NO TRADE")
                            .put(
                                "signal_status",
                                "ANALYSIS_REQUEST_FAILED"
                            )
                            .put(
                                "signal_reason",
                                "ارتباط با موتور تحلیل برقرار نشد."
                            )
                    )
                }
            }

            delay(ANALYSIS_REFRESH_MS)
        }
    }

    Scaffold(

        bottomBar = {

            NavigationBar {

                NavigationBarItem(
                    selected = selectedTab == DashboardTab.SYMBOLS,
                    onClick = {
                        selectedTab = DashboardTab.SYMBOLS
                    },
                    icon = {
                        Text("01")
                    },
                    label = {
                        Text("نمادها")
                    }
                )

                NavigationBarItem(
                    selected = selectedTab == DashboardTab.ANALYSIS,
                    onClick = {
                        selectedTab = DashboardTab.ANALYSIS
                    },
                    icon = {
                        Text("02")
                    },
                    label = {
                        Text("تحلیل")
                    }
                )
            }
        }

    ) { padding ->

        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),

            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {

            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {

                Column(
                    Modifier.weight(1f)
                ) {

                    Text(
                        "fxizadi",
                        style = MaterialTheme.typography.headlineMedium
                    )

                    Text("SMART MARKET ANALYSIS")
                }

                Button(
                    onClick = {
                        refresh++
                    }
                ) {
                    Text("بروزرسانی")
                }
            }

            HorizontalDivider()

            when (selectedTab) {

                DashboardTab.SYMBOLS -> {

                    SymbolsScreen(
                        symbol = symbol,
                        onSymbolChange = {
                            symbol = it
                        },
                        balanceText = balanceText,
                        onBalanceChange = {
                            balanceText = it
                        },
                        validBalance = validBalance,
                        balance = balance,
                        state = state
                    )
                }

                DashboardTab.ANALYSIS -> {

                    AnalysisScreen(
                        symbol = symbol,
                        balance = balance,
                        state = state,
                        selectedTimeframe = selectedTimeframe,
                        onTimeframeChange = { newTimeframe ->

                            if (selectedTimeframe != newTimeframe) {

                                selectedTimeframe = newTimeframe

                                // جلوگیری از نمایش سیگنال تایم‌فریم قبلی
                                state = state.copy(
                                    analysis = null,
                                    analysisLoading = true,
                                    analysisError = null
                                )
                            }
                        }
                    )
                }
            }

            state.quoteError?.let {
                Text(
                    "خطای قیمت: $it",
                    color = MaterialTheme.colorScheme.error
                )
            }

            state.analysisError?.let {
                Text(
                    "خطای تحلیل: $it",
                    color = MaterialTheme.colorScheme.error
                )
            }

            Text(
                "قیمت: هر ۱ ثانیه • تحلیل: هر ۳۰ ثانیه",
                style = MaterialTheme.typography.bodySmall
            )

            Text(
                "نمایش کندل غیرفعال است • سفارش خودکار غیرفعال است",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun SymbolsScreen(
    symbol: String,
    onSymbolChange: (String) -> Unit,
    balanceText: String,
    onBalanceChange: (String) -> Unit,
    validBalance: Boolean,
    balance: Double?,
    state: ScreenState
) {

    var symbolQuery by rememberSaveable {
        mutableStateOf("")
    }

    val filteredSymbols = TRADING_SYMBOLS.filter {
        it.contains(
            symbolQuery.trim().uppercase(Locale.US)
        )
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {

        Card(
            Modifier.fillMaxWidth()
        ) {

            Column(
                Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {

                Text(
                    "انتخاب نماد",
                    style = MaterialTheme.typography.titleLarge
                )

                OutlinedTextField(
                    value = symbolQuery,
                    onValueChange = {
                        symbolQuery = it
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = {
                        Text("جستجوی نماد")
                    }
                )

                Text("فلزات گران‌بها")

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {

                    listOf("XAUUSD", "XAGUSD").forEach {

                        FilterChip(
                            selected = symbol == it,
                            onClick = {
                                onSymbolChange(it)
                            },
                            label = {
                                Text(it)
                            }
                        )
                    }
                }

                Text("جفت‌ارزها")

                filteredSymbols
                    .filter { it in FOREX_PAIRS }
                    .chunked(3)
                    .forEach { group ->

                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(6.dp)
                        ) {

                            group.forEach { pair ->

                                FilterChip(
                                    selected = symbol == pair,
                                    onClick = {
                                        onSymbolChange(pair)
                                    },
                                    label = {
                                        Text(pair)
                                    }
                                )
                            }
                        }
                    }

                if (filteredSymbols.isEmpty()) {
                    Text("نمادی پیدا نشد.")
                }

                Text(
                    "نماد باید در فهرست نمادهای بروکر MT4 موجود باشد.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Card(
            Modifier.fillMaxWidth()
        ) {

            Column(
                Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {

                Text(
                    "مدیریت سرمایه",
                    style = MaterialTheme.typography.titleLarge
                )

                OutlinedTextField(
                    value = balanceText,
                    onValueChange = onBalanceChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal
                    ),
                    isError = !validBalance,
                    suffix = {
                        Text("USD")
                    },
                    supportingText = {

                        Text(
                            if (validBalance) {
                                "ریسک هر معامله: ۱٪ • بودجه ریسک: $${
                                    String.format(
                                        Locale.US,
                                        "%.2f",
                                        balance!! *
                                            ACCOUNT_RISK_PERCENT / 100.0
                                    )
                                }"
                            } else {
                                "موجودی معتبر وارد کنید."
                            }
                        )
                    }
                )
            }
        }

        Card(
            Modifier.fillMaxWidth()
        ) {

            Column(
                Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {

                Text(
                    "قیمت بازار",
                    style = MaterialTheme.typography.titleLarge
                )

                if (state.quoteLoading && state.quote == null) {
                    CircularProgressIndicator()
                }

                state.quote?.let { q ->

                    Text(
                        symbol,
                        style = MaterialTheme.typography.titleMedium
                    )

                    Text(
                        price(symbol, q.mid),
                        style = MaterialTheme.typography.headlineLarge
                    )

                    RowValue(
                        "قیمت فروش (Bid)",
                        price(symbol, q.bid),
                        Color(0xFFC62828)
                    )

                    RowValue(
                        "قیمت خرید (Ask)",
                        price(symbol, q.ask),
                        Color(0xFF16834A)
                    )

                    RowValue(
                        "Spread",
                        price(symbol, q.spread)
                    )

                    RowValue(
                        "وضعیت بازار",
                        q.marketState
                    )

                    RowValue(
                        "منبع",
                        q.provider
                    )

                    RowValue(
                        "سن قیمت (ثانیه)",
                        q.age
                    )

                    Text(
                        if (q.stale)
                            "هشدار: قیمت کهنه است."
                        else
                            "قیمت تازه دریافت شده",
                        color = if (q.stale)
                            MaterialTheme.colorScheme.error
                        else
                            MaterialTheme.colorScheme.primary
                    )

                    Text(
                        "زمان: ${q.timestamp}",
                        style = MaterialTheme.typography.bodySmall
                    )

                } ?: Text("قیمت لحظه‌ای در دسترس نیست.")
            }
        }
    }
}

@Composable
private fun AnalysisScreen(
    symbol: String,
    balance: Double?,
    state: ScreenState,
    selectedTimeframe: AnalysisTimeframe,
    onTimeframeChange: (AnalysisTimeframe) -> Unit
) {

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {

        Card(
            Modifier.fillMaxWidth()
        ) {

            Column(
                Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {

                Text(
                    "تحلیل و سیگنال",
                    style = MaterialTheme.typography.titleLarge
                )

                Text("نماد: $symbol")

                Text(
                    "انتخاب تایم‌فریم",
                    style = MaterialTheme.typography.titleMedium
                )

                AnalysisTimeframe.entries
                    .toList()
                    .chunked(3)
                    .forEach { group ->

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement =
                                Arrangement.spacedBy(6.dp)
                        ) {

                            group.forEach { timeframe ->

                                FilterChip(
                                    selected =
                                        selectedTimeframe == timeframe,
                                    onClick = {
                                        onTimeframeChange(timeframe)
                                    },
                                    label = {
                                        Text(timeframe.title)
                                    }
                                )
                            }
                        }
                    }

                Text(
                    "تایم‌فریم فعال: ${selectedTimeframe.title}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Card(
            Modifier.fillMaxWidth()
        ) {

            Column(
                Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {

                Text(
                    "نتیجه تحلیل",
                    style = MaterialTheme.typography.titleLarge
                )

                Text("نماد: $symbol")
                Text("تایم‌فریم: ${selectedTimeframe.title}")

                if (state.analysisLoading && state.analysis == null) {

                    CircularProgressIndicator()
                    Text("در حال دریافت تحلیل برای ${selectedTimeframe.title}…")

                } else {

                    val a = state.analysis

                    if (a == null) {

                        Text("هنوز پاسخی دریافت نشده است.")

                    } else {

                        val signal = a.optString(
                            "signal",
                            "NO TRADE"
                        ).uppercase(Locale.US)

                        val plan = a.optJSONObject("trade_plan")

                        val validPlan =
                            plan != null &&
                            plan.optString("status") ==
                                "ACCEPT_FOR_REVIEW" &&
                            signal in listOf("BUY", "SELL")

                        if (!validPlan) {

                            val signalStatus = a.optString(
                                "signal_status",
                                "NO_TRADE"
                            )

                            val signalReason = a.optString(
                                "signal_reason"
                            ).trim().ifBlank {

                                when (signalStatus) {

                                    "INVALID_ACCOUNT_BALANCE" ->
                                        "موجودی حساب معتبر نیست."

                                    "NO_VALID_CANDLES" ->
                                        "داده کندل معتبر دریافت نشده است."

                                    "ANALYSIS_REQUEST_FAILED" ->
                                        "ارتباط با موتور تحلیل برقرار نشد."

                                    else ->
                                        "شرایط ورود معتبر نیست. فعلاً معامله نکنید."
                                }
                            }

                            Text(
                                "NO TRADE",
                                style = MaterialTheme.typography.headlineMedium,
                                color = Color(0xFFE0A020)
                            )

                            HorizontalDivider()

                            Text(
                                signalReason,
                                style = MaterialTheme.typography.bodyLarge
                            )

                            Text(
                                "وضعیت تحلیل: $signalStatus",
                                style = MaterialTheme.typography.labelSmall
                            )

                        } else {

                            val direction =
                                if (signal == "BUY")
                                    "خرید (BUY)"
                                else
                                    "فروش (SELL)"

                            val signalColor =
                                if (signal == "BUY")
                                    Color(0xFF16834A)
                                else
                                    Color(0xFFC62828)

                            val entry = plan!!.optDouble(
                                "entry_price",
                                Double.NaN
                            )

                            val stop = plan.optDouble(
                                "stop_loss",
                                Double.NaN
                            )

                            val target = plan.optDouble(
                                "take_profit",
                                Double.NaN
                            )

                            val lots = plan.opt(
                                "lots"
                            )?.toString() ?: "—"

                            val risk = a.optJSONObject(
                                "account_risk_profile"
                            )?.optString("risk_percent") ?: "—"

                            val ratio =
                                if (
                                    entry.isFinite() &&
                                    stop.isFinite() &&
                                    target.isFinite() &&
                                    kotlin.math.abs(entry - stop) > 0.0
                                ) {

                                    String.format(
                                        Locale.US,
                                        "%.2f : 1",
                                        kotlin.math.abs(target - entry) /
                                            kotlin.math.abs(entry - stop)
                                    )

                                } else "—"

                            val validity = a.optString(
                                "validity_duration",
                                a.optString(
                                    "valid_for",
                                    a.optString("signal_validity", "—")
                                )
                            )

                            Text(
                                direction,
                                style = MaterialTheme.typography.headlineMedium,
                                color = signalColor
                            )

                            HorizontalDivider()

                            RowValue("قیمت ورود", price(symbol, entry))
                            RowValue("حد سود (TP)", price(symbol, target))
                            RowValue("حد ضرر (SL)", price(symbol, stop))
                            RowValue("مدت اعتبار سیگنال", validity)
                            RowValue("حجم معامله", lots)

                            RowValue(
                                "درصد ریسک",
                                if (risk == "—") risk else "$risk%"
                            )

                            RowValue(
                                "نسبت ریسک به بازده",
                                ratio
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowValue(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {

        Text(label)
        Text(value, color = valueColor)
    }
}

private fun price(
    symbol: String,
    value: Double
): String {

    if (!value.isFinite()) return "—"

    val decimals = when (symbol) {
        "XAUUSD" -> 2
        "XAGUSD" -> 3
        else -> 5
    }

    return String.format(
        Locale.US,
        "%.${decimals}f",
        value
    )
}

private fun loadQuote(symbol: String): Quote {

    val tick = getJson(
        "$API_BASE/api/v1/market/$symbol/tick"
    )

    val bid = tick.optDouble("bid", Double.NaN)
    val ask = tick.optDouble("ask", Double.NaN)
    val mid = tick.optDouble("mid", Double.NaN)
    val spread = tick.optDouble("spread", Double.NaN)

    require(
        bid.isFinite() &&
        ask.isFinite() &&
        mid.isFinite() &&
        spread.isFinite()
    ) {
        "پاسخ قیمت ناقص است."
    }

    return Quote(
        bid = bid,
        ask = ask,
        mid = mid,
        spread = spread,
        timestamp = tick.optString("timestamp", "—"),
        provider = tick.optString(
            "provider",
            tick.optString("source", "—")
        ),
        marketState = tick.optString("market_state", "—"),
        stale = tick.optBoolean("stale", true),
        age = tick.opt("quote_age_seconds")?.toString() ?: "—"
    )
}

private fun loadAnalysis(
    symbol: String,
    accountBalance: Double,
    timeframe: AnalysisTimeframe
): JSONObject {

    val response = getJson(
        "$API_BASE/api/v1/market/$symbol/ohlc" +
            "?interval=${timeframe.interval}&limit=100"
    )

    val bars = response.optJSONArray("bars")
        ?: response.optJSONArray("candles")
        ?: response.optJSONArray("data")
        ?: JSONArray()

    val requestCandles = JSONArray()

    for (i in 0 until bars.length()) {

        val bar = bars.optJSONObject(i) ?: continue

        if (
            bar.optBoolean(
                "isOpen",
                bar.optBoolean("is_open", false)
            )
        ) continue

        val o = bar.optDouble("open", Double.NaN)
        val h = bar.optDouble("high", Double.NaN)
        val l = bar.optDouble("low", Double.NaN)
        val c = bar.optDouble("close", Double.NaN)

        if (
            !o.isFinite() ||
            !h.isFinite() ||
            !l.isFinite() ||
            !c.isFinite()
        ) continue

        if (
            h < maxOf(o, c) ||
            l > minOf(o, c) ||
            h < l
        ) continue

        requestCandles.put(
            JSONObject()
                .put("open", o)
                .put("high", h)
                .put("low", l)
                .put("close", c)
        )
    }

    if (requestCandles.length() == 0) {

        return JSONObject()
            .put("signal", "NO TRADE")
            .put("signal_status", "NO_VALID_CANDLES")
            .put(
                "signal_reason",
                "هیچ کندل معتبر بسته‌شده‌ای برای تحلیل دریافت نشد."
            )
    }

    val payload = JSONObject()
        .put("symbol", symbol)
        .put("timeframe", timeframe.name)
        .put("candles", requestCandles)
        .put("balance", accountBalance)
        .put("risk_percent", ACCOUNT_RISK_PERCENT)

    return postJson(
        "$API_BASE/api/v1/analysis",
        payload
    )
}

private fun getJson(url: String): JSONObject {
    return requestJson(url, "GET", null)
}

private fun postJson(
    url: String,
    body: JSONObject
): JSONObject {
    return requestJson(url, "POST", body)
}

private fun requestJson(
    url: String,
    method: String,
    body: JSONObject?
): JSONObject {

    val connection =
        URL(url).openConnection() as HttpURLConnection

    try {

        connection.requestMethod = method
        connection.connectTimeout = 5000
        connection.readTimeout = 8000

        connection.setRequestProperty(
            "Accept",
            "application/json"
        )

        if (body != null) {

            connection.doOutput = true

            connection.setRequestProperty(
                "Content-Type",
                "application/json; charset=utf-8"
            )

            connection.outputStream.use {
                it.write(
                    body.toString().toByteArray(Charsets.UTF_8)
                )
            }
        }

        val code = connection.responseCode

        val stream =
            if (code in 200..299)
                connection.inputStream
            else
                connection.errorStream

        val response = stream
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { it.readText() }
            ?: ""

        if (code !in 200..299) {
            throw IllegalStateException(
                "HTTP $code: $response"
            )
        }

        return JSONObject(response)

    } finally {
        connection.disconnect()
    }
}
