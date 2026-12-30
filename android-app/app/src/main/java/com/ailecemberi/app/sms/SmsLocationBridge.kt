package com.ailecemberi.app.sms

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.ailecemberi.app.data.AppStateRepository
import com.ailecemberi.app.model.TrustedContact
import com.ailecemberi.app.protocol.BeaconCodec

/**
 * Zero-permission offline SMS bridge: opens the device's own Messages app prefilled with
 * the family recipient(s) and compact AC1|... GPS + battery + SOS packet.
 */
object SmsLocationBridge {
    fun buildCurrentSmsBody(): String? {
        val state = AppStateRepository.myState.value
        val lat = state.lat ?: return null
        val lng = state.lng ?: return null
        val packet = BeaconCodec.encodeAc1(
            displayName = state.displayName,
            lat = lat,
            lng = lng,
            batteryLevel = state.batteryLevel,
            sosActive = state.sosActive,
            sosMessage = state.sosMessage
        )
        val prefix = if (state.sosActive) {
            "جىددىي SOS - ئائىلە چەمبىرى: "
        } else {
            "ئائىلە چەمبىرى ئورنۇم: "
        }
        return "$prefix$packet"
    }

    fun openSmsComposer(context: Context, phone: String = "") {
        val body = buildCurrentSmsBody() ?: return
        val uri = if (phone.isNotBlank()) Uri.parse("smsto:$phone") else Uri.parse("smsto:")
        val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
            putExtra("sms_body", body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            // Fallback to generic share sheet if no SMS app is installed
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, body)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(Intent.createChooser(share, "ئورۇن يوللاش")) }
        }
    }

    fun openSmsComposerForContacts(context: Context, contacts: List<TrustedContact>) {
        val phones = contacts.map { it.phone }.filter { it.isNotBlank() }.joinToString(";")
        openSmsComposer(context, phones)
    }

    /**
     * Opens the SMS app prefilled with a polite offline location request for a specific
     * family member (plus our own AC1 location code if GPS is available).
     */
    fun openSmsLocationRequest(
        context: Context,
        memberName: String,
        contacts: List<TrustedContact>
    ) {
        val matchedPhone = contacts.firstOrNull {
            it.name.equals(memberName, ignoreCase = true) ||
                memberName.contains(it.name, ignoreCase = true) ||
                it.name.contains(memberName, ignoreCase = true)
        }?.phone.orEmpty()

        val myCode = buildCurrentSmsBody()
        val body = buildString {
            append("$memberName، تور ئۈزۈلگەن بولسا «ئائىلە چەمبىرى» دىن ھازىرقى ئورنىڭىزنى SMS قىلىپ يوللاپ بېرىڭ.")
            if (myCode != null) {
                append("\n")
                append(myCode)
            }
        }
        val uri = if (matchedPhone.isNotBlank()) Uri.parse("smsto:$matchedPhone") else Uri.parse("smsto:")
        val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
            putExtra("sms_body", body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, body)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(Intent.createChooser(share, "SMS بىلەن ئورۇن سوراش")) }
        }
    }
}
