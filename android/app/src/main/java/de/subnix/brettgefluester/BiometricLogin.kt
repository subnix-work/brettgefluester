package de.subnix.brettgefluester

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Sign-in with fingerprint or face: the password is stored encrypted with an AES key in the Android
 * Keystore that can only be used right after a strong biometric check. The key is invalidated when
 * biometrics on the device change; the stored sign-in is then dropped.
 */
class BiometricLogin(private val activity: FragmentActivity) {

    data class Credentials(val user: String, val password: String)

    private val prefs = activity.getSharedPreferences("biometric", Context.MODE_PRIVATE)

    /** Strong biometrics present and enrolled. */
    fun available(): Boolean =
        BiometricManager.from(activity).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    fun enabled(): Boolean = available() && prefs.contains("data")

    fun user(): String? = prefs.getString("user", null)

    fun declined(user: String): Boolean = prefs.getBoolean("never:" + user.lowercase(), false)

    fun decline(user: String) = prefs.edit().putBoolean("never:" + user.lowercase(), true).apply()

    fun disable() {
        prefs.edit().remove("user").remove("iv").remove("data").apply()
        try {
            keyStore().deleteEntry(KEY)
        } catch (e: Exception) {
            // nothing stored
        }
    }

    /** Asks for the biometric check, then stores [credentials] encrypted. */
    fun enroll(credentials: Credentials, done: (Boolean) -> Unit) {
        val cipher = try {
            createKey()
            Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        } catch (e: Exception) {
            done(false)
            return
        }
        prompt(
            title = activity.getString(R.string.bio_enroll_title),
            subtitle = activity.getString(R.string.bio_enroll_subtitle),
            cipher = cipher,
            onCipher = { c ->
                val data = c.doFinal(credentials.password.toByteArray(Charsets.UTF_8))
                prefs.edit()
                    .putString("user", credentials.user)
                    .putString("iv", Base64.encodeToString(c.iv, Base64.NO_WRAP))
                    .putString("data", Base64.encodeToString(data, Base64.NO_WRAP))
                    .remove("never:" + credentials.user.lowercase())
                    .apply()
                done(true)
            },
            onFail = { done(false) },
        )
    }

    /**
     * Asks for the biometric check and hands back the stored sign-in. [onInvalid] runs when the
     * stored sign-in can no longer be used (biometrics on the device changed).
     */
    fun unlock(onCredentials: (Credentials) -> Unit, onInvalid: () -> Unit, onCancel: () -> Unit) {
        val user = prefs.getString("user", null)
        val iv = prefs.getString("iv", null)
        val data = prefs.getString("data", null)
        if (user == null || iv == null || data == null) {
            onInvalid()
            return
        }
        val cipher = try {
            Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            }
        } catch (e: KeyPermanentlyInvalidatedException) {
            disable()
            onInvalid()
            return
        } catch (e: Exception) {
            disable()
            onInvalid()
            return
        }
        prompt(
            title = activity.getString(R.string.bio_login_title),
            subtitle = activity.getString(R.string.bio_login_subtitle, user),
            cipher = cipher,
            onCipher = { c ->
                val password = String(c.doFinal(Base64.decode(data, Base64.NO_WRAP)), Charsets.UTF_8)
                onCredentials(Credentials(user, password))
            },
            onFail = onCancel,
        )
    }

    private fun prompt(
        title: String,
        subtitle: String,
        cipher: Cipher,
        onCipher: (Cipher) -> Unit,
        onFail: () -> Unit,
    ) {
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val c = result.cryptoObject?.cipher
                if (c == null) {
                    onFail()
                    return
                }
                try {
                    onCipher(c)
                } catch (e: Exception) {
                    onFail()
                }
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onFail()
            // onAuthenticationFailed (a finger not recognised) keeps the prompt open: nothing to do.
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText(activity.getString(R.string.bio_use_password))
            .setAllowedAuthenticators(BIOMETRIC_STRONG)
            .setConfirmationRequired(false)
            .build()
        BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback)
            .authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun key(): SecretKey = keyStore().getKey(KEY, null) as SecretKey

    private fun createKey() {
        val spec = KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                }
            }
            .build()
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(spec)
            generateKey()
        }
    }

    private companion object {
        const val KEY = "brettgefluester-login"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
