package com.ana.keyboard

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.autofill.Dataset
import android.view.WindowManager
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import com.google.android.gms.auth.api.phone.SmsCodeRetriever
import com.google.android.gms.auth.api.phone.SmsRetriever
import com.google.android.gms.common.api.ResolvableApiException

/** Returns a single approved code to the requesting Autofill session. */
class SmsOtpActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var registered = false
    private var received = false
    private var field: AutofillId? = null
    private lateinit var target: String
    private val timeout = Runnable { unavailable("No SMS code arrived. You can still copy and paste the code.") }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (received || isFinishing) return
            val code = intent.getStringExtra(SmsCodeRetriever.EXTRA_SMS_CODE)
            if (code == null || !code.matches(Regex("[0-9]{4,10}"))) {
                unavailable("No usable SMS verification code was received.")
                return
            }
            received = true
            handler.removeCallbacks(timeout)
            handler.postDelayed({ finish() }, 60_000)
            AlertDialog.Builder(this@SmsOtpActivity)
                .setMessage("Fill SMS code ••••${code.takeLast(2)} in $target? Only continue if you requested this code for this app.")
                .setPositiveButton("Fill code") { _, _ -> fill(code) }
                .setNegativeButton("Cancel") { _, _ -> finish() }
                .setOnCancelListener { finish() }
                .show()
        }
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setResult(RESULT_CANCELED)
        field = intent.getParcelableExtra(FIELD)
        target = intent.getStringExtra(TARGET).orEmpty()
        if (savedInstanceState != null || field == null || target.isBlank() || KeyboardPrefs.incognitoEnabled(this)) {
            finish()
            return
        }
        val filter = IntentFilter(SmsCodeRetriever.SMS_CODE_RETRIEVED_ACTION)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, SmsRetriever.SEND_PERMISSION, null, RECEIVER_EXPORTED)
        else registerReceiver(receiver, filter, SmsRetriever.SEND_PERMISSION, null)
        registered = true
        setContentView(android.widget.TextView(this).apply {
            text = "Waiting for an SMS verification code…"
            setPadding(32, 48, 32, 32)
        })
        startLookup(allowConsent = true)
    }

    private fun startLookup(allowConsent: Boolean) {
        SmsCodeRetriever.getAutofillClient(this).startSmsCodeRetriever()
            .addOnSuccessListener(this) { if (!received) handler.postDelayed(timeout, 60_000) }
            .addOnFailureListener(this) { error ->
                if (isFinishing || received) return@addOnFailureListener
                if (allowConsent && error is ResolvableApiException) {
                    try { error.startResolutionForResult(this, CONSENT) }
                    catch (_: Exception) { unavailable("Android could not open SMS Autofill consent.") }
                } else unavailable("SMS Autofill is unavailable. Check your preferred Autofill service and SMS-code consent.")
            }
    }

    @Deprecated("Google Play services returns the consent result here.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == CONSENT) {
            if (resultCode == RESULT_OK) startLookup(allowConsent = false) else finish()
        }
    }

    private fun fill(code: String) {
        val id = field ?: return finish()
        if (KeyboardPrefs.incognitoEnabled(this)) return finish()
        val presentation = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
            setTextViewText(android.R.id.text1, "SMS verification code")
        }
        val dataset = Dataset.Builder(presentation).setValue(id, AutofillValue.forText(code)).build()
        setResult(RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, dataset))
        finish()
    }

    private fun unavailable(message: String) {
        if (isFinishing || received) return
        received = true
        handler.removeCallbacks(timeout)
        AlertDialog.Builder(this).setMessage(message).setPositiveButton("Close") { _, _ -> finish() }
            .setOnCancelListener { finish() }.show()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (registered) unregisterReceiver(receiver)
        super.onDestroy()
    }

    companion object {
        const val FIELD = "otp_field"
        const val TARGET = "otp_target"
        private const val CONSENT = 42
    }
}
