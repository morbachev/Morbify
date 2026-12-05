package com.morbify.app.cloud.auth

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Base64
import android.util.AtomicFile
import androidx.core.net.toUri
import com.microsoft.identity.client.AuthenticationCallback
import com.microsoft.identity.client.AcquireTokenSilentParameters
import com.microsoft.identity.client.IAccount
import com.microsoft.identity.client.IAuthenticationResult
import com.microsoft.identity.client.IPublicClientApplication
import com.microsoft.identity.client.ISingleAccountPublicClientApplication
import com.microsoft.identity.client.PublicClientApplication
import com.microsoft.identity.client.SignInParameters
import com.microsoft.identity.client.SilentAuthenticationCallback
import com.microsoft.identity.client.exception.MsalException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class AuthSession(
    val accessToken: String,
    val accountOwnerHash: String,
)

class AuthRequiredException(cause: Throwable? = null) : Exception("Microsoft sign-in is required", cause)

class MicrosoftAuthManager(
    context: Context,
    private val preferences: CloudPreferences,
) {
    private val applicationContext = context.applicationContext
    @Volatile
    private var application: ISingleAccountPublicClientApplication? = null
    @Volatile
    private var initializedClientId: String? = null
    private val initializationMutex = Mutex()

    suspend fun currentAccount(): IAccount? {
        val app = applicationForConfiguredClient() ?: return null
        return suspendCancellableCoroutine { continuation ->
            app.getCurrentAccountAsync(object : ISingleAccountPublicClientApplication.CurrentAccountCallback {
                override fun onAccountLoaded(activeAccount: IAccount?) {
                    if (continuation.isActive) continuation.resume(activeAccount)
                }

                override fun onAccountChanged(priorAccount: IAccount?, currentAccount: IAccount?) {
                    if (continuation.isActive) continuation.resume(currentAccount)
                }

                override fun onError(exception: MsalException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            AuthenticationStageException(AuthenticationStage.ACCOUNT_LOOKUP, exception),
                        )
                    }
                }
            })
        }
    }

    suspend fun currentOwnerHash(): String? = currentAccount()?.let(::ownerHash)

    suspend fun connect(activity: Activity): String {
        val app = applicationForConfiguredClient()
            ?: throw IllegalStateException("Microsoft Client ID is not configured")
        currentAccount()?.let { return ownerHash(it) }
        return suspendCancellableCoroutine { continuation ->
            val callback = object : AuthenticationCallback {
                    override fun onSuccess(authenticationResult: IAuthenticationResult) {
                        if (continuation.isActive) {
                            continuation.resume(ownerHash(authenticationResult.account))
                        }
                    }

                    override fun onError(exception: MsalException) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(
                                AuthenticationStageException(AuthenticationStage.INTERACTIVE_AUTH, exception),
                            )
                        }
                    }

                    override fun onCancel() {
                        if (continuation.isActive) {
                            continuation.resumeWithException(
                                AuthenticationStageException(
                                    AuthenticationStage.INTERACTIVE_AUTH,
                                    AuthCancelledException(),
                                ),
                            )
                        }
                    }
                }
            app.signIn(
                SignInParameters.builder()
                    .withActivity(activity)
                    .withScopes(SCOPES)
                    .withCallback(callback)
                    .build(),
            )
        }
    }

    suspend fun confirmConnectedAccount(expectedOwnerHash: String): String {
        val account = try {
            currentAccount()
        } catch (exception: AuthenticationStageException) {
            throw AuthenticationStageException(
                AuthenticationStage.ACCOUNT_CONFIRMATION,
                exception.cause ?: exception,
            )
        } ?: throw AuthenticationStageException(
            AuthenticationStage.ACCOUNT_CONFIRMATION,
            AuthenticationConfigurationException("ACCOUNT_NOT_AVAILABLE_AFTER_SIGN_IN"),
        )
        val confirmed = ownerHash(account)
        if (confirmed != expectedOwnerHash) {
            throw AuthenticationStageException(
                AuthenticationStage.ACCOUNT_CONFIRMATION,
                AuthenticationConfigurationException("ACCOUNT_CHANGED_DURING_SIGN_IN"),
            )
        }
        return confirmed
    }

    suspend fun acquireTokenSilently(): AuthSession {
        val app = applicationForConfiguredClient() ?: throw AuthRequiredException()
        val account = currentAccount() ?: throw AuthRequiredException()
        return suspendCancellableCoroutine { continuation ->
            val callback = object : SilentAuthenticationCallback {
                    override fun onSuccess(authenticationResult: IAuthenticationResult) {
                        if (continuation.isActive) {
                            continuation.resume(
                                AuthSession(
                                    accessToken = authenticationResult.accessToken,
                                    accountOwnerHash = ownerHash(authenticationResult.account),
                                ),
                            )
                        }
                    }

                    override fun onError(exception: MsalException) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(
                                AuthenticationStageException(
                                    AuthenticationStage.SILENT_TOKEN,
                                    AuthRequiredException(exception),
                                ),
                            )
                        }
                    }
                }
            app.acquireTokenSilentAsync(
                AcquireTokenSilentParameters.Builder()
                    .forAccount(account)
                    .fromAuthority(account.authority)
                    .withScopes(SCOPES)
                    .withCallback(callback)
                    .build(),
            )
        }
    }

    suspend fun disconnect() {
        val app = applicationForConfiguredClient() ?: return
        suspendCancellableCoroutine { continuation ->
            app.signOut(object : ISingleAccountPublicClientApplication.SignOutCallback {
                override fun onSignOut() {
                    if (continuation.isActive) continuation.resume(Unit)
                }

                override fun onError(exception: MsalException) {
                    if (continuation.isActive) continuation.resumeWithException(exception)
                }
            })
        }
    }

    fun resetConfiguration() {
        application = null
        initializedClientId = null
    }

    fun configurationSnapshot(): AuthConfigurationSnapshot {
        val packageManager = applicationContext.packageManager
        val packageName = applicationContext.packageName
        val actualSignatureHash = runCatching {
            val packageInfo = packageManager.getPackageInfo(
                packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
            )
            val signer = packageInfo.signingInfo?.apkContentsSigners?.singleOrNull()
                ?: return@runCatching null
            Base64.encodeToString(
                MessageDigest.getInstance("SHA-1").digest(signer.toByteArray()),
                Base64.NO_WRAP,
            )
        }.getOrNull()
        val redirectIntent = Intent(Intent.ACTION_VIEW, MANIFEST_REDIRECT_URI.toUri()).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addCategory(Intent.CATEGORY_BROWSABLE)
            setPackage(packageName)
        }
        val handlers = packageManager.queryIntentActivities(
            redirectIntent,
            PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
        )
        return AuthConfigurationSnapshot(
            packageName = packageName,
            actualSignatureHash = actualSignatureHash,
            expectedSignatureHash = SIGNATURE_HASH,
            manifestRedirectHandledByMsal = handlers.any {
                it.activityInfo?.name == BROWSER_TAB_ACTIVITY
            },
            clientIdConfigured = CloudPreferences.isValidClientId(preferences.settings().clientId),
        )
    }

    private suspend fun applicationForConfiguredClient(): ISingleAccountPublicClientApplication? {
        val clientId = preferences.settings().clientId
        if (!CloudPreferences.isValidClientId(clientId)) return null
        application?.takeIf { initializedClientId == clientId }?.let { return it }
        return initializationMutex.withLock {
            application?.takeIf { initializedClientId == clientId }?.let { return@withLock it }
            validateRuntimeConfiguration()
            suspendCancellableCoroutine { continuation ->
                val config = try {
                    createConfigurationFile(clientId)
                } catch (exception: Exception) {
                    continuation.resumeWithException(
                        AuthenticationStageException(AuthenticationStage.CONFIG_GENERATION, exception),
                    )
                    return@suspendCancellableCoroutine
                }
                PublicClientApplication.createSingleAccountPublicClientApplication(
                    applicationContext,
                    config,
                    object : IPublicClientApplication.ISingleAccountApplicationCreatedListener {
                        override fun onCreated(app: ISingleAccountPublicClientApplication) {
                            application = app
                            initializedClientId = clientId
                            if (continuation.isActive) continuation.resume(app)
                        }

                        override fun onError(exception: MsalException) {
                            if (continuation.isActive) {
                                continuation.resumeWithException(
                                    AuthenticationStageException(
                                        AuthenticationStage.MSAL_INITIALIZATION,
                                        exception,
                                    ),
                                )
                            }
                        }
                    },
                )
            }
        }
    }

    private fun validateRuntimeConfiguration() {
        val snapshot = configurationSnapshot()
        val code = when {
            snapshot.packageName != PACKAGE_NAME -> "APPLICATION_ID_MISMATCH"
            snapshot.actualSignatureHash == null -> "APK_SIGNATURE_UNAVAILABLE"
            !snapshot.signatureMatches -> "APK_SIGNATURE_HASH_MISMATCH"
            !snapshot.manifestRedirectHandledByMsal -> "MSAL_REDIRECT_HANDLER_MISMATCH"
            !snapshot.clientIdConfigured -> "CLIENT_ID_INVALID"
            else -> null
        }
        if (code != null) {
            throw AuthenticationStageException(
                AuthenticationStage.CONFIG_VALIDATION,
                AuthenticationConfigurationException(code),
            )
        }
    }

    private fun createConfigurationFile(clientId: String): File {
        val directory = File(applicationContext.noBackupFilesDir, "msal")
        directory.mkdirs()
        val destination = File(directory, "single_account_config.json")
        val config = JSONObject()
            .put("client_id", clientId)
            .put("authorization_user_agent", "DEFAULT")
            .put("redirect_uri", MSAL_REDIRECT_URI)
            .put("broker_redirect_uri_registered", false)
            .put("account_mode", ACCOUNT_MODE)
            .put(
                "authorities",
                JSONArray().put(
                    JSONObject()
                        .put("type", "AAD")
                        .put("default", true)
                        .put(
                            "audience",
                            JSONObject()
                                .put("type", AUTHORITY_AUDIENCE),
                        ),
                ),
            )
            .put(
                "logging",
                JSONObject()
                    .put("pii_enabled", false)
                    .put("logcat_enabled", false)
                    .put("log_level", "ERROR"),
            )
        val atomicFile = AtomicFile(destination)
        val output = atomicFile.startWrite()
        try {
            output.write(config.toString().toByteArray(Charsets.UTF_8))
            atomicFile.finishWrite(output)
        } catch (exception: Exception) {
            atomicFile.failWrite(output)
            throw exception
        }
        return destination
    }

    private fun ownerHash(account: IAccount): String {
        val clientId = preferences.settings().clientId
        val source = "$clientId|${account.id}"
        return MessageDigest.getInstance("SHA-256")
            .digest(source.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    companion object {
        val SCOPES = listOf("Files.ReadWrite.AppFolder")
        const val PACKAGE_NAME = "com.morbify.app"
        const val SIGNATURE_HASH = "HIk+yPLE+VHsmvAD7o3808aFIC8="
        const val AUTHORITY_AUDIENCE = "PersonalMicrosoftAccount"
        const val ACCOUNT_MODE = "SINGLE"
        const val BROWSER_TAB_ACTIVITY = "com.microsoft.identity.client.BrowserTabActivity"
        const val MANIFEST_REDIRECT_URI = "msauth://$PACKAGE_NAME/$SIGNATURE_HASH"
        val MSAL_REDIRECT_URI = "msauth://$PACKAGE_NAME/" + URLEncoder
            .encode(SIGNATURE_HASH, StandardCharsets.UTF_8.name())
            .replace("+", "%20")
    }
}

class AuthCancelledException : Exception("Microsoft sign-in was cancelled")
