package com.example.verification

import android.app.Activity
import com.google.firebase.Firebase
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

data class CountryDialCode(
    val countryName: String,
    val isoCode: String,
    val dialCode: String,
    val flagEmoji: String
)

sealed interface PhoneOtpSendResult {
    data class CodeSent(
        val verificationId: String,
        val resendToken: PhoneAuthProvider.ForceResendingToken?
    ) : PhoneOtpSendResult

    data class AutoVerified(val e164Phone: String) : PhoneOtpSendResult
    data class Error(val message: String) : PhoneOtpSendResult
}

object PhoneVerificationHelper {
    val COMMON_COUNTRY_CODES = listOf(
        CountryDialCode("United States", "US", "+1", "🇺🇸"),
        CountryDialCode("United Kingdom", "GB", "+44", "🇬🇧"),
        CountryDialCode("Canada", "CA", "+1", "🇨🇦"),
        CountryDialCode("Nigeria", "NG", "+234", "🇳🇬"),
        CountryDialCode("India", "IN", "+91", "🇮🇳"),
        CountryDialCode("Australia", "AU", "+61", "🇦🇺"),
        CountryDialCode("Germany", "DE", "+49", "🇩🇪"),
        CountryDialCode("France", "FR", "+33", "🇫🇷"),
        CountryDialCode("Spain", "ES", "+34", "🇪🇸"),
        CountryDialCode("Italy", "IT", "+39", "🇮🇹"),
        CountryDialCode("Brazil", "BR", "+55", "🇧🇷"),
        CountryDialCode("Mexico", "MX", "+52", "🇲🇽"),
        CountryDialCode("Kenya", "KE", "+254", "🇰🇪"),
        CountryDialCode("South Africa", "ZA", "+27", "🇿🇦"),
        CountryDialCode("Ghana", "GH", "+233", "🇬🇭"),
        CountryDialCode("United Arab Emirates", "AE", "+971", "🇦🇪"),
        CountryDialCode("Singapore", "SG", "+65", "🇸🇬"),
        CountryDialCode("Japan", "JP", "+81", "🇯🇵"),
        CountryDialCode("South Korea", "KR", "+82", "🇰🇷")
    )

    fun formatAndValidateE164(countryDialCode: String, rawPhoneInput: String): Result<String> {
        val trimmedInput = rawPhoneInput.trim()
        if (trimmedInput.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter your phone number."))
        }
        val cleanDial = countryDialCode.trim().let { dial ->
            val digits = dial.filter { it.isDigit() }
            if (digits.isNotEmpty()) "+$digits" else "+1"
        }
        val candidate = if (trimmedInput.startsWith("+")) {
            "+" + trimmedInput.drop(1).filter { it.isDigit() }
        } else {
            val localDigits = trimmedInput.filter { it.isDigit() }.dropWhile { it == '0' }
            "$cleanDial$localDigits"
        }
        val totalDigits = candidate.drop(1)
        if (totalDigits.length < 8 || totalDigits.length > 15) {
            return Result.failure(
                IllegalArgumentException("Enter a valid phone number with 8–15 digits.")
            )
        }
        return Result.success(candidate)
    }

    fun maskPhoneNumber(rawPhone: String): String {
        val clean = rawPhone.trim()
        if (clean.isEmpty()) return ""
        val digits = clean.filter { it.isDigit() }
        if (digits.length <= 4) return clean
        val prefix = if (clean.startsWith("+") && digits.length >= 6) {
            "+" + digits.take((digits.length - 7).coerceIn(1, 3))
        } else {
            ""
        }
        val tail = digits.takeLast(4)
        val hiddenCount = (digits.length - prefix.drop(1).length - 4).coerceAtLeast(3)
        return buildString {
            if (prefix.isNotEmpty()) {
                append(prefix)
                append(" ")
            }
            append("•".repeat(hiddenCount.coerceAtMost(6)))
            append(" ")
            append(tail)
        }.trim()
    }

    fun sendOtpCode(
        activity: Activity,
        e164Phone: String,
        resendToken: PhoneAuthProvider.ForceResendingToken? = null,
        auth: FirebaseAuth = Firebase.auth,
        onResult: (PhoneOtpSendResult) -> Unit
    ) {
        val currentUser = auth.currentUser
        if (currentUser == null) {
            onResult(PhoneOtpSendResult.Error("Please sign in before verifying a phone number."))
            return
        }

        val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
            override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                currentUser.updatePhoneNumber(credential)
                    .addOnSuccessListener {
                        onResult(PhoneOtpSendResult.AutoVerified(e164Phone))
                    }
                    .addOnFailureListener { err ->
                        onResult(PhoneOtpSendResult.Error(friendlyPhoneAuthError(err)))
                    }
            }

            override fun onVerificationFailed(e: FirebaseException) {
                onResult(PhoneOtpSendResult.Error(friendlyPhoneAuthError(e)))
            }

            override fun onCodeSent(
                verificationId: String,
                token: PhoneAuthProvider.ForceResendingToken
            ) {
                onResult(PhoneOtpSendResult.CodeSent(verificationId = verificationId, resendToken = token))
            }
        }

        val builder = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(e164Phone)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(callbacks)
        if (resendToken != null) {
            builder.setForceResendingToken(resendToken)
        }
        PhoneAuthProvider.verifyPhoneNumber(builder.build())
    }

    suspend fun verifyAndLinkOtpCode(
        verificationId: String,
        smsCode: String,
        auth: FirebaseAuth = Firebase.auth
    ): Result<String> {
        val cleanId = verificationId.trim()
        val cleanCode = smsCode.filter { it.isDigit() }
        if (cleanId.isBlank()) {
            return Result.failure(IllegalStateException("Request a verification code first."))
        }
        if (cleanCode.length != 6) {
            return Result.failure(IllegalArgumentException("Enter the 6-digit SMS verification code."))
        }
        val currentUser = auth.currentUser
            ?: return Result.failure(IllegalStateException("You must be signed in."))

        return try {
            val credential = PhoneAuthProvider.getCredential(cleanId, cleanCode)
            currentUser.updatePhoneNumber(credential).await()
            val verifiedPhone = currentUser.phoneNumber.orEmpty()
            Result.success(verifiedPhone)
        } catch (e: Exception) {
            Result.failure(IllegalStateException(friendlyPhoneAuthError(e), e))
        }
    }

    private fun friendlyPhoneAuthError(err: Throwable): String {
        val code = (err as? FirebaseAuthException)?.errorCode.orEmpty()
        val raw = err.localizedMessage.orEmpty()
        return when {
            code == "ERROR_INVALID_PHONE_NUMBER" ->
                "Invalid phone number format. Check your country code and digits."
            code == "ERROR_TOO_MANY_REQUESTS" || code == "ERROR_QUOTA_EXCEEDED" ->
                "Too many SMS attempts. Please wait a moment and try again."
            code == "ERROR_INVALID_VERIFICATION_CODE" ->
                "Incorrect 6-digit code. Double-check the SMS message and retry."
            code == "ERROR_SESSION_EXPIRED" ->
                "Verification code expired. Request a new SMS code."
            code == "ERROR_CREDENTIAL_ALREADY_IN_USE" ->
                "This phone number is already linked to another Kindred account."
            code == "ERROR_APP_NOT_AUTHORIZED" ||
                raw.contains("Play Integrity", ignoreCase = true) ||
                raw.contains("reCAPTCHA", ignoreCase = true) ||
                raw.contains("SHA-1", ignoreCase = true) ||
                raw.contains("safetyNet", ignoreCase = true) ->
                "SMS verification requires Google Play Services & Firebase Phone Auth to be active for this build (or a configured test number in Firebase Console)."
            else -> raw.ifBlank { "Phone verification could not be completed. Please try again." }
        }
    }
}
