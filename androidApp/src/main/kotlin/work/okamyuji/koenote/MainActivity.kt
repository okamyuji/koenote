package work.okamyuji.koenote

import android.Manifest
import android.app.KeyguardManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import work.okamyuji.koenote.core.AuthResult
import work.okamyuji.koenote.ui.App

class MainActivity : FragmentActivity() {
    private val app get() = application as KoenoteApplication
    private var permission: CompletableDeferred<Boolean>? = null
    private var authentication: Pair<BiometricPrompt, CompletableDeferred<AuthResult>>? = null
    private val permissionLauncher = registerForActivityResult(RequestMultiplePermissions()) {
        permission?.complete(hasMicrophone())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        setContent { App(app.model) }
    }

    override fun onStart() {
        super.onStart()
        app.activity = this
        app.model.unlock()
    }

    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) return
        app.model.onBackground()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (app.activity === this) app.activity = null
        permission?.complete(false)
        // 回転などで画面が作り直されると結果が届かないので、待っている側を必ず終わらせる
        authentication?.let { (prompt, answer) ->
            prompt.cancelAuthentication()
            answer.complete(AuthResult.Failed)
        }
    }

    private fun hasMicrophone() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** 通知の許可も一緒に尋ねるが、断られても録音はできる */
    suspend fun requestMicrophone(): Boolean = withContext(Dispatchers.Main) {
        if (hasMicrophone()) return@withContext true
        val answer = CompletableDeferred<Boolean>().also { permission = it }
        val notification = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()
        permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO) + notification)
        answer.await()
    }

    suspend fun authenticate(): AuthResult = withContext(Dispatchers.Main) {
        if (!getSystemService(KeyguardManager::class.java).isDeviceSecure) return@withContext AuthResult.NotConfigured
        val answer = CompletableDeferred<AuthResult>()
        val prompt = BiometricPrompt(this@MainActivity, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                answer.complete(AuthResult.Success)
            }

            override fun onAuthenticationError(code: Int, message: CharSequence) {
                answer.complete(AuthResult.Failed)
            }
        })
        authentication = prompt to answer
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("コエノートを開く")
                .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
                .build(),
        )
        answer.await()
    }
}
