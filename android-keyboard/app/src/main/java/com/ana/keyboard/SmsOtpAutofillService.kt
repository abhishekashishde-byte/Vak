package com.ana.keyboard

import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Intent
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import android.text.InputType
import android.view.autofill.AutofillId
import android.widget.RemoteViews

/** Offers a user-initiated SMS lookup only in a single explicitly marked OTP field. */
class SmsOtpAutofillService : AutofillService() {
    override fun onFillRequest(request: FillRequest, cancellation: CancellationSignal, callback: FillCallback) {
        if (cancellation.isCanceled) return
        val structure = request.fillContexts.lastOrNull()?.structure
        val field = structure?.let(::focusedOtp)
        if (structure == null || field == null || KeyboardPrefs.incognitoEnabled(this)) {
            callback.onSuccess(null)
            return
        }
        val target = structure.activityComponent?.packageName
        if (target.isNullOrBlank()) {
            callback.onSuccess(null)
            return
        }
        val auth = Intent(this, SmsOtpActivity::class.java)
            .putExtra(SmsOtpActivity.FIELD, field)
            .putExtra(SmsOtpActivity.TARGET, target)
        val sender = PendingIntent.getActivity(this, requestCodes.incrementAndGet(), auth,
            PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_MUTABLE)
        val presentation = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
            setTextViewText(android.R.id.text1, "Get SMS verification code")
        }
        val dataset = Dataset.Builder(presentation)
            .setValue(field, null)
            .setAuthentication(sender.intentSender)
            .build()
        callback.onSuccess(FillResponse.Builder().addDataset(dataset).build())
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        callback.onFailure("Ana SMS Autofill does not save credentials.")
    }

    companion object {
        private val requestCodes = java.util.concurrent.atomic.AtomicInteger()
    }

    private fun focusedOtp(structure: AssistStructure): AutofillId? {
        val fields = mutableListOf<AutofillId>()
        val pending = ArrayDeque<AssistStructure.ViewNode>()
        repeat(structure.windowNodeCount) { pending.add(structure.getWindowNodeAt(it).rootViewNode) }
        while (pending.isNotEmpty()) {
            val node = pending.removeLast()
            val id = node.autofillId
            val variation = node.inputType and InputType.TYPE_MASK_VARIATION
            val klass = node.inputType and InputType.TYPE_MASK_CLASS
            val password = (klass == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) ||
                (klass == InputType.TYPE_CLASS_TEXT && variation in setOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,
                    InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD))
            if (node.isFocused && !password && id != null &&
                node.autofillHints.orEmpty().any { it.equals("smsOTPCode", true) || it.equals("oneTimeCode", true) }) fields += id
            repeat(node.childCount) { pending.add(node.getChildAt(it)) }
        }
        return fields.singleOrNull()
    }
}
