package com.ultron.assistant.domain.tools

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.pow

/**
 * Pure local recursive-descent math expression evaluator so arithmetic is exact
 * and instantaneous (<1ms, zero LLM token cost or hallucination).
 */
object CalculatorEngine {

    private val PERCENT_OF = Regex("""(?i)^\s*([+-]?\d+(?:\.\d+)?)\s*%\s+of\s+([+-]?\d+(?:,\d{3})*(?:\.\d+)?)\s*$""")

    fun evaluate(rawExpression: String): Result<String> {
        val cleaned = rawExpression.trim()
        if (cleaned.isBlank()) return Result.failure(IllegalArgumentException("Expression is empty."))

        PERCENT_OF.matchEntire(cleaned)?.let { match ->
            val pct = match.groupValues[1].toDouble()
            val base = match.groupValues[2].replace(",", "").toDouble()
            return Result.success(formatNumber((pct / 100.0) * base))
        }

        val normalized = cleaned
            .replace(",", "")
            .replace("×", "*")
            .replace("÷", "/")
            .replace("x", "*", ignoreCase = false)
            .replace(" ", "")

        return runCatching {
            val value = Parser(normalized).parse()
            if (value.isNaN() || value.isInfinite()) error("Result is undefined")
            formatNumber(value)
        }
    }

    private fun formatNumber(value: Double): String {
        val bd = BigDecimal.valueOf(value).setScale(10, RoundingMode.HALF_UP).stripTrailingZeros()
        return bd.toPlainString()
    }

    private class Parser(private val src: String) {
        private var pos = -1
        private var ch = -1

        fun parse(): Double {
            nextChar()
            val x = parseExpression()
            if (pos < src.length) error("Unexpected '${ch.toChar()}'")
            return x
        }

        private fun nextChar() {
            pos++
            ch = if (pos < src.length) src[pos].code else -1
        }

        private fun eat(charToEat: Int): Boolean {
            if (ch == charToEat) {
                nextChar()
                return true
            }
            return false
        }

        private fun parseExpression(): Double {
            var x = parseTerm()
            while (true) {
                x = when {
                    eat('+'.code) -> x + parseTerm()
                    eat('-'.code) -> x - parseTerm()
                    else -> return x
                }
            }
        }

        private fun parseTerm(): Double {
            var x = parseFactor()
            while (true) {
                x = when {
                    eat('*'.code) -> x * parseFactor()
                    eat('/'.code) -> {
                        val d = parseFactor()
                        if (d == 0.0) error("Division by zero")
                        x / d
                    }
                    eat('%'.code) -> {
                        val d = parseFactor()
                        if (d == 0.0) error("Modulo by zero")
                        x % d
                    }
                    else -> return x
                }
            }
        }

        private fun parseFactor(): Double {
            if (eat('+'.code)) return parseFactor()
            if (eat('-'.code)) return -parseFactor()
            val startPos = pos
            var x: Double
            if (eat('('.code)) {
                x = parseExpression()
                if (!eat(')'.code)) error("Missing closing ')'")
            } else if ((ch in '0'.code..'9'.code) || ch == '.'.code) {
                while ((ch in '0'.code..'9'.code) || ch == '.'.code) nextChar()
                x = src.substring(startPos, pos).toDouble()
            } else {
                error("Invalid character in expression")
            }
            if (eat('^'.code)) x = x.pow(parseFactor())
            return x
        }
    }
}
