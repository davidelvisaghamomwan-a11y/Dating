package com.example.util

import com.example.model.KindredConstants
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

sealed interface UsernameValidationResult {
    data object Empty : UsernameValidationResult
    data class Valid(val normalized: String) : UsernameValidationResult
    data class Invalid(val message: String) : UsernameValidationResult
}

data class UsernameChangeEvaluation(
    val normalizedUsername: String,
    val nextMonthKey: String,
    val nextChangesInMonth: Long,
    val changed: Boolean
)

object UsernameUtils {
    const val MIN_LENGTH = 3
    const val MAX_LENGTH = 30
    const val MAX_CHANGES_PER_MONTH = 3

    private val USERNAME_ALLOWED_REGEX = Regex("^[a-z0-9._]+$")
    private val MONTH_KEY_REGEX = Regex("^[0-9]{4}-[0-9]{2}$")

    fun normalize(raw: String): String = raw.trim().lowercase(Locale.US)

    fun currentMonthKey(nowMillis: Long = System.currentTimeMillis()): String {
        val formatter = SimpleDateFormat("yyyy-MM", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return formatter.format(Date(nowMillis))
    }

    fun usedChangesInMonth(
        existingMonth: String,
        existingCount: Long,
        currentMonth: String = currentMonthKey()
    ): Int {
        if (existingMonth != currentMonth || !MONTH_KEY_REGEX.matches(existingMonth)) {
            return 0
        }
        return existingCount.toInt().coerceIn(0, MAX_CHANGES_PER_MONTH)
    }

    fun remainingChangesInMonth(
        existingMonth: String,
        existingCount: Long,
        currentMonth: String = currentMonthKey()
    ): Int = (MAX_CHANGES_PER_MONTH - usedChangesInMonth(existingMonth, existingCount, currentMonth))
        .coerceIn(0, MAX_CHANGES_PER_MONTH)

    fun validateFormat(raw: String): UsernameValidationResult {
        val normalized = normalize(raw)
        if (normalized.isEmpty()) return UsernameValidationResult.Empty
        if (normalized.length < MIN_LENGTH || normalized.length > MAX_LENGTH) {
            return UsernameValidationResult.Invalid(
                "Username must be $MIN_LENGTH–$MAX_LENGTH characters."
            )
        }
        if (!USERNAME_ALLOWED_REGEX.matches(normalized)) {
            return UsernameValidationResult.Invalid(
                "Use only lowercase letters, numbers, periods, and underscores."
            )
        }
        if (normalized.startsWith(".") || normalized.endsWith(".")) {
            return UsernameValidationResult.Invalid(
                "Username cannot start or end with a period."
            )
        }
        if (normalized.contains("..")) {
            return UsernameValidationResult.Invalid(
                "Username cannot contain consecutive periods."
            )
        }
        return UsernameValidationResult.Valid(normalized)
    }

    fun evaluateChange(
        rawUsername: String,
        existingUsername: String,
        existingMonth: String,
        existingCount: Long,
        currentMonth: String = currentMonthKey()
    ): Result<UsernameChangeEvaluation> {
        val oldKey = normalize(existingUsername)
        when (val validation = validateFormat(rawUsername)) {
            UsernameValidationResult.Empty -> {
                if (oldKey.isNotEmpty()) {
                    return Result.failure(
                        IllegalArgumentException("Username cannot be cleared once set.")
                    )
                }
                return Result.success(
                    UsernameChangeEvaluation(
                        normalizedUsername = "",
                        nextMonthKey = existingMonth,
                        nextChangesInMonth = existingCount.coerceIn(0L, MAX_CHANGES_PER_MONTH.toLong()),
                        changed = false
                    )
                )
            }
            is UsernameValidationResult.Invalid -> {
                return Result.failure(IllegalArgumentException(validation.message))
            }
            is UsernameValidationResult.Valid -> {
                val newKey = validation.normalized
                val isChangeFromExisting = oldKey.isNotEmpty() && newKey != oldKey
                if (!isChangeFromExisting) {
                    return Result.success(
                        UsernameChangeEvaluation(
                            normalizedUsername = newKey,
                            nextMonthKey = existingMonth,
                            nextChangesInMonth = existingCount.coerceIn(0L, MAX_CHANGES_PER_MONTH.toLong()),
                            changed = false
                        )
                    )
                }

                val used = usedChangesInMonth(existingMonth, existingCount, currentMonth)
                if (used >= MAX_CHANGES_PER_MONTH) {
                    return Result.failure(
                        IllegalStateException(
                            "You can only change your username $MAX_CHANGES_PER_MONTH times per month."
                        )
                    )
                }
                return Result.success(
                    UsernameChangeEvaluation(
                        normalizedUsername = newKey,
                        nextMonthKey = currentMonth,
                        nextChangesInMonth = (used + 1).toLong(),
                        changed = true
                    )
                )
            }
        }
    }

    fun normalizeGender(raw: String?, fallback: String = "Woman"): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed in KindredConstants.GENDER_OPTIONS) return trimmed
        return when (trimmed.lowercase(Locale.US)) {
            "man", "male" -> "Man"
            "woman", "female" -> "Woman"
            "non-binary", "nonbinary", "non binary" -> "Non-binary"
            else -> if (fallback in KindredConstants.GENDER_OPTIONS) fallback else "Woman"
        }
    }
}
