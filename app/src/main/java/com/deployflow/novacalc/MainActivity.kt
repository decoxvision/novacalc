package com.deployflow.novacalc

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.*

data class CalcHistoryEntry(
    val id: Long,
    val expression: String,
    val result: String
)

private val BgSpace = Color(0xFF050914)
private val PanelDark = Color(0xFF0B1224)
private val KeySurface = Color(0xFF111C35)
private val KeyMuted = Color(0xFF1E293B)
private val KeyBorder = Color(0xFF263554)
private val ElectricBlue = Color(0xFF3B82F6)
private val CyanGlow = Color(0xFF22D3EE)
private val DangerSoft = Color(0xFFF87171)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = ElectricBlue,
                    secondary = CyanGlow,
                    background = BgSpace,
                    surface = PanelDark,
                    onBackground = Color(0xFFF8FAFC),
                    onSurface = Color(0xFFF8FAFC)
                )
            ) {
                NovaCalcScreen()
            }
        }
    }
}

private fun loadHistory(context: Context): List<CalcHistoryEntry> {
    val raw = context.getSharedPreferences("novacalc_prefs", Context.MODE_PRIVATE)
        .getString("history_json", null) ?: return emptyList()
    return try {
        val arr = JSONArray(raw)
        (0 until arr.length()).map { i ->
            val obj = arr.getJSONObject(i)
            CalcHistoryEntry(
                id = obj.getLong("id"),
                expression = obj.getString("expression"),
                result = obj.getString("result")
            )
        }
    } catch (_: Exception) {
        emptyList()
    }
}

private fun saveHistory(context: Context, list: List<CalcHistoryEntry>) {
    val arr = JSONArray()
    list.take(40).forEach { entry ->
        arr.put(JSONObject().apply {
            put("id", entry.id)
            put("expression", entry.expression)
            put("result", entry.result)
        })
    }
    context.getSharedPreferences("novacalc_prefs", Context.MODE_PRIVATE)
        .edit()
        .putString("history_json", arr.toString())
        .apply()
}

private fun formatCalcNumber(value: Double): String {
    if (value.isNaN() || value.isInfinite()) return "Error"
    if (value == 0.0) return "0"
    return try {
        if (abs(value) >= 1e12 || (abs(value) > 0 && abs(value) < 1e-8)) {
            String.format(java.util.Locale.US, "%.6E", value)
        } else {
            val bd = BigDecimal.valueOf(value)
                .setScale(10, RoundingMode.HALF_UP)
                .stripTrailingZeros()
            if (bd.compareTo(BigDecimal.ZERO) == 0) "0" else bd.toPlainString()
        }
    } catch (_: Exception) {
        value.toString()
    }
}

private class ExpressionParser(private val src: String, private val useDegrees: Boolean) {
    private var pos = -1
    private var ch = 0

    private fun nextChar() {
        pos += 1
        ch = if (pos < src.length) src[pos].code else -1
    }

    private fun eat(charToEat: Int): Boolean {
        while (ch == ' '.code) nextChar()
        if (ch == charToEat) {
            nextChar()
            return true
        }
        return false
    }

    fun parse(): Double {
        nextChar()
        val x = parseExpression()
        if (pos < src.length) throw IllegalArgumentException("Unexpected character")
        return x
    }

    private fun parseExpression(): Double {
        var x = parseTerm()
        while (true) {
            when {
                eat('+'.code) -> x += parseTerm()
                eat('-'.code) -> x -= parseTerm()
                else -> return x
            }
        }
    }

    private fun parseTerm(): Double {
        var x = parseFactor()
        while (true) {
            when {
                eat('*'.code) -> x *= parseFactor()
                eat('/'.code) -> {
                    val d = parseFactor()
                    if (d == 0.0) throw ArithmeticException("Division by zero")
                    x /= d
                }
                eat('%'.code) -> x = (x / 100.0) * parseFactor()
                else -> return x
            }
        }
    }

    private fun parseFactor(): Double {
        if (eat('+'.code)) return parseFactor()
        if (eat('-'.code)) return -parseFactor()

        var x: Double
        val startPos = pos
        if (eat('('.code)) {
            x = parseExpression()
            if (!eat(')'.code)) throw IllegalArgumentException("Missing ')'")
        } else if ((ch in '0'.code..'9'.code) || ch == '.'.code) {
            while ((ch in '0'.code..'9'.code) || ch == '.'.code) nextChar()
            x = src.substring(startPos, pos).toDouble()
        } else if (ch in 'a'.code..'z'.code) {
            while (ch in 'a'.code..'z'.code) nextChar()
            val func = src.substring(startPos, pos)
            x = when (func) {
                "pi" -> Math.PI
                "e" -> Math.E
                else -> {
                    val arg = if (eat('('.code)) {
                        val inner = parseExpression()
                        if (!eat(')'.code)) throw IllegalArgumentException("Missing ')'")
                        inner
                    } else {
                        parseFactor()
                    }
                    when (func) {
                        "sqrt" -> {
                            if (arg < 0) throw ArithmeticException("Negative sqrt")
                            sqrt(arg)
                        }
                        "sin" -> sin(if (useDegrees) Math.toRadians(arg) else arg)
                        "cos" -> cos(if (useDegrees) Math.toRadians(arg) else arg)
                        "tan" -> tan(if (useDegrees) Math.toRadians(arg) else arg)
                        "log" -> log10(arg)
                        "ln" -> ln(arg)
                        else -> throw IllegalArgumentException("Unknown function: $func")
                    }
                }
            }
        } else {
            throw IllegalArgumentException("Unexpected token")
        }

        if (eat('^'.code)) {
            x = x.pow(parseFactor())
        }
        if (eat('%'.code)) {
            // Trailing percent e.g. 50% -> 0.5
            x /= 100.0
        }
        return x
    }
}

private fun evaluateExpression(displayExpr: String, useDegrees: Boolean): String? {
    if (displayExpr.isBlank()) return null
    val normalized = displayExpr
        .replace('×', '*')
        .replace('÷', '/')
        .replace('−', '-')
        .replace("π", "pi")
        .replace("√", "sqrt")
        .trim()
    if (normalized.isEmpty()) return null
    return try {
        val value = ExpressionParser(normalized, useDegrees).parse()
        val formatted = formatCalcNumber(value)
        if (formatted == "Error") null else formatted
    } catch (_: Exception) {
        null
    }
}

@Composable
fun NovaCalcScreen() {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var expression by remember { mutableStateOf("") }
    var justEvaluated by remember { mutableStateOf(false) }
    var showScientific by remember { mutableStateOf(false) }
    var useDegrees by remember { mutableStateOf(true) }
    var showHistory by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(loadHistory(context)) }

    val livePreview = remember(expression, useDegrees) {
        evaluateExpression(expression, useDegrees)
    }

    fun appendToken(token: String, isOperator: Boolean = false) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (justEvaluated) {
            expression = if (isOperator) {
                expression + token
            } else {
                token
            }
            justEvaluated = false
            return
        }
        expression += token
    }

    fun onEquals() {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        val res = evaluateExpression(expression, useDegrees)
        if (res != null && expression.isNotBlank() && res != expression) {
            val next = listOf(CalcHistoryEntry(System.currentTimeMillis(), expression, res)) + history
            history = next.take(40)
            saveHistory(context, history)
            expression = res
            justEvaluated = true
        }
    }

    fun onBackspace() {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (expression.isEmpty()) return
        justEvaluated = false
        val funcs = listOf("sin(", "cos(", "tan(", "log(", "ln(", "√(")
        val matchedFunc = funcs.firstOrNull { expression.endsWith(it) }
        expression = if (matchedFunc != null) {
            expression.dropLast(matchedFunc.length)
        } else {
            expression.dropLast(1)
        }
    }

    Scaffold(containerColor = BgSpace) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "NovaCalc",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = CyanGlow
                        )
                        Text(
                            text = "DeployFlow Edition · v${BuildConfig.VERSION_NAME}",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFF64748B)
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (showScientific) ElectricBlue.copy(alpha = 0.25f) else KeySurface)
                                .border(
                                    1.dp,
                                    if (showScientific) CyanGlow.copy(alpha = 0.6f) else KeyBorder,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { showScientific = !showScientific }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "SCI",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = if (showScientific) CyanGlow else Color(0xFFCBD5E1)
                            )
                        }

                        if (showScientific) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(KeySurface)
                                    .border(1.dp, KeyBorder, RoundedCornerShape(10.dp))
                                    .clickable { useDegrees = !useDegrees }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = if (useDegrees) "DEG" else "RAD",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    color = CyanGlow
                                )
                            }
                        }

                        IconButton(onClick = { showHistory = true }) {
                            Icon(
                                imageVector = Icons.Default.History,
                                contentDescription = "Calculation History",
                                tint = CyanGlow
                            )
                        }
                    }
                }

                // Display Card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(vertical = 10.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(PanelDark)
                        .border(1.dp, KeyBorder, RoundedCornerShape(24.dp))
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.Bottom,
                    horizontalAlignment = Alignment.End
                ) {
                    val exprScroll = rememberScrollState()
                    LaunchedEffect(expression) {
                        exprScroll.animateScrollTo(exprScroll.maxValue)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(exprScroll),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Text(
                            text = expression.ifEmpty { "0" },
                            fontSize = if (expression.length > 14) 32.sp else 44.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFFF8FAFC),
                            textAlign = TextAlign.End,
                            maxLines = 1
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = if (justEvaluated || livePreview == null) "" else "= $livePreview",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        color = CyanGlow,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Scientific Keypad Extension
                AnimatedVisibility(visible = showScientific) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SciButton("sin", Modifier.weight(1f)) { appendToken("sin(") }
                            SciButton("cos", Modifier.weight(1f)) { appendToken("cos(") }
                            SciButton("tan", Modifier.weight(1f)) { appendToken("tan(") }
                            SciButton("log", Modifier.weight(1f)) { appendToken("log(") }
                            SciButton("ln", Modifier.weight(1f)) { appendToken("ln(") }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SciButton("√", Modifier.weight(1f)) { appendToken("√(") }
                            SciButton("x²", Modifier.weight(1f)) { appendToken("^2", isOperator = true) }
                            SciButton("xʸ", Modifier.weight(1f)) { appendToken("^", isOperator = true) }
                            SciButton("π", Modifier.weight(1f)) { appendToken("π") }
                            SciButton("e", Modifier.weight(1f)) { appendToken("e") }
                        }
                    }
                }

                // Main Keypad
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CalcKey("AC", KeyMuted, DangerSoft, Modifier.weight(1f)) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            expression = ""
                            justEvaluated = false
                        }
                        CalcKey("( )", KeyMuted, CyanGlow, Modifier.weight(1f)) {
                            val opens = expression.count { it == '(' }
                            val closes = expression.count { it == ')' }
                            val last = expression.lastOrNull()
                            val shouldClose =
                                opens > closes && last != null && (last.isDigit() || last == ')' || last == 'π' || last == 'e')
                            appendToken(if (shouldClose) ")" else "(")
                        }
                        CalcKey("%", KeyMuted, CyanGlow, Modifier.weight(1f)) {
                            appendToken("%", isOperator = true)
                        }
                        CalcKey("÷", ElectricBlue.copy(alpha = 0.22f), CyanGlow, Modifier.weight(1f)) {
                            appendToken("÷", isOperator = true)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CalcKey("7", KeySurface, Color.White, Modifier.weight(1f)) { appendToken("7") }
                        CalcKey("8", KeySurface, Color.White, Modifier.weight(1f)) { appendToken("8") }
                        CalcKey("9", KeySurface, Color.White, Modifier.weight(1f)) { appendToken("9") }
                        CalcKey("×", ElectricBlue.copy(alpha = 0.22f), CyanGlow, Modifier.weight(1f)) {
                            appendToken("×", isOperator = true)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CalcKey("4", KeySurface, Color.White, Modifier.weight(1f)) { appendToken("4") }
                        CalcKey("5", KeySurface, Color.White, Modifier.weight(1f)) { appendToken("5") }
                        CalcKey("6", KeySurface, Color.White, Modifier.weight(1f)) { appendToken("6") }
                        CalcKey("−", ElectricBlue.copy(alpha = 0.22f), CyanGlow, Modifier.weight(1f)) {
                            appendToken("−", isOperator = true)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CalcKey("1", KeySurface, Color.White, Modifier.weight(1f)) { appendToken("1") }
                        CalcKey("2", KeySurface, Color.White, Modifier.weight(1f)) { appendToken("2") }
                        CalcKey("3", KeySurface, Color.White, Modifier.weight(1f)) { appendToken("3") }
                        CalcKey("+", ElectricBlue.copy(alpha = 0.22f), CyanGlow, Modifier.weight(1f)) {
                            appendToken("+", isOperator = true)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CalcKey("0", KeySurface, Color.White, Modifier.weight(1f)) { appendToken("0") }
                        CalcKey(".", KeySurface, Color.White, Modifier.weight(1f)) { appendToken(".") }
                        CalcKey("⌫", KeyMuted, Color(0xFFCBD5E1), Modifier.weight(1f)) { onBackspace() }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(64.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    Brush.horizontalGradient(listOf(ElectricBlue, CyanGlow))
                                )
                                .clickable { onEquals() },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "=",
                                fontSize = 28.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            // History Overlay Sheet
            if (showHistory) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.72f))
                        .clickable { showHistory = false },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(0.62f)
                            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                            .background(PanelDark)
                            .border(
                                1.dp,
                                KeyBorder,
                                RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                            )
                            .clickable(enabled = false) {}
                            .padding(20.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Calculation History",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Row {
                                if (history.isNotEmpty()) {
                                    IconButton(onClick = {
                                        history = emptyList()
                                        saveHistory(context, emptyList())
                                    }) {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = "Clear history",
                                            tint = DangerSoft
                                        )
                                    }
                                }
                                IconButton(onClick = { showHistory = false }) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "Close history",
                                        tint = Color(0xFF94A3B8)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        if (history.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "No saved calculations yet.",
                                    color = Color(0xFF64748B),
                                    fontSize = 14.sp
                                )
                            }
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(history, key = { it.id }) { item ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(KeySurface)
                                            .border(1.dp, KeyBorder, RoundedCornerShape(14.dp))
                                            .clickable {
                                                expression = item.result
                                                justEvaluated = true
                                                showHistory = false
                                            }
                                            .padding(14.dp),
                                        horizontalAlignment = Alignment.End
                                    ) {
                                        Text(
                                            text = item.expression,
                                            fontSize = 13.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = Color(0xFF94A3B8)
                                        )
                                        Text(
                                            text = "= ${item.result}",
                                            fontSize = 19.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace,
                                            color = CyanGlow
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
}

@Composable
private fun CalcKey(
    label: String,
    bgColor: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(64.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(bgColor)
            .border(1.dp, KeyBorder.copy(alpha = 0.7f), RoundedCornerShape(18.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            color = textColor
        )
    }
}

@Composable
private fun SciButton(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(KeySurface)
            .border(1.dp, KeyBorder, RoundedCornerShape(12.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            color = CyanGlow
        )
    }
}
