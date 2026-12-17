package com.example.data.remote.auth

/**
 * The account rules that carry no Firebase type, kept out of the (now disabled) provider class so
 * they can still be tested on the JVM and reused when cloud accounts are re-enabled.
 */

/** The provider's own floor. Anything lower and `createUser` answers before the network does. */
const val FIREBASE_MIN_PASSWORD = 6

/**
 * A shape check only, run before the call so a stray tap costs no network and no rate-limit against
 * the real account. The provider still decides what is a usable address.
 */
internal fun emailLooksValid(email: String): Boolean {
    val value = email.trim()
    val local = value.substringBeforeLast('@', "")
    val domain = value.substringAfterLast('@', "")
    return local.isNotBlank() && domain.contains('.') &&
        !domain.startsWith('.') && !domain.endsWith('.') && !value.contains(' ')
}

/**
 * What the provider's code means, in the one register the app shows. Nothing here claims a cause the
 * code does not prove: `ERROR_USER_NOT_FOUND` says the address is not in this app's account list, and
 * stays out of any guess about why.
 */
internal fun authErrorFa(errorCode: String?): String = when (errorCode) {
    "ERROR_INVALID_EMAIL" -> "نشانی ایمیل قابل قبول نبود؛ آن را بررسی کن."
    "ERROR_EMAIL_ALREADY_IN_USE" -> "با همین نشانی قبلاً حساب ساخته شده است؛ وارد شو یا رمز را بازیابی کن."
    "ERROR_WEAK_PASSWORD" -> "رمز عبور ضعیف است؛ حداقل ۶ کاراکتر لازم دارد."
    // Both halves of a failed password check answer the same sentence. The reset road already refuses
    // to confirm which addresses exist; a sign-in that says "no such account" would hand the same
    // answer back through a different door.
    "ERROR_USER_NOT_FOUND", "ERROR_WRONG_PASSWORD" -> "ایمیل یا رمز عبور درست نبود."
    // Enumeration protection makes this the only code a password check answers with, and it covers
    // both "no such account" and "wrong password" - so the sentence has to stay true for both.
    "ERROR_INVALID_LOGIN_CREDENTIAL" -> "ایمیل یا رمز عبور درست نبود."
    "ERROR_INVALID_CREDENTIAL" -> "ایمیل یا رمز عبور قابل استفاده نبود."
    "ERROR_USER_DISABLED" -> "این حساب غیرفعال شده است."
    "ERROR_NETWORK_REQUEST_FAILED" -> "ارتباط با سرویس حساب برقرار نشد؛ اینترنت را بررسی کن."
    "ERROR_TOO_MANY_REQUESTS" -> "چند بار پشت هم تلاش شد؛ کمی بعد دوباره امتحان کن."
    null -> "سرویس حساب دلیل خطا را نگفت؛ دوباره امتحان کن."
    else -> "کار با حساب انجام نشد؛ دوباره امتحان کن."
}

/**
 * What a reset request answers when the provider refuses. `ERROR_USER_NOT_FOUND` is masked as
 * [AccountOutcome.EmailSent]: the reset form is the one place that must not confirm which addresses
 * have an account here, so it answers the same for a stranger as for the owner. Every other cause
 * keeps the provider's own sentence, because a network or rate-limit failure is not a secret.
 */
internal fun resetOutcomeFor(errorCode: String?): AccountOutcome =
    if (errorCode == "ERROR_USER_NOT_FOUND") AccountOutcome.EmailSent
    else AccountOutcome.Failed(authErrorFa(errorCode))

/**
 * Whether the address the provider just confirmed is the address this wait is about. Ignoring case
 * and surrounding space, because the provider normalises both and the user typed one of them.
 * A null on either side owns nothing.
 */
internal fun confirmedAddressOwnsWait(pending: String?, providerEmail: String?): Boolean {
    val left = pending?.trim().orEmpty()
    val right = providerEmail?.trim().orEmpty()
    return left.isNotEmpty() && right.isNotEmpty() && left.equals(right, ignoreCase = true)
}