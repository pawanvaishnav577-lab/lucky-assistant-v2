package com.lucky.assistant

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AssistantActionResult(
    val spokenReply: String
)

class AssistantRouter(private val context: Context) {

    fun handleCommand(rawText: String, canReadContacts: Boolean): AssistantActionResult {
        val text = rawText.lowercase(Locale.ROOT).trim()

        if (text.contains("समय") || text.contains("टाइम") || text.contains("time")) {
            val now = SimpleDateFormat("hh:mm a", Locale("hi", "IN")).format(Date())
            return AssistantActionResult("अभी $now बजे हैं")
        }
        if (text.contains("तारीख") || text.contains("आज क्या है") || text.contains("date")) {
            val today = SimpleDateFormat("dd MMMM yyyy, EEEE", Locale("hi", "IN")).format(Date())
            return AssistantActionResult("आज $today है")
        }

        if (text.contains("टॉर्च") || text.contains("फ्लैशलाइट") || text.contains("flashlight")) {
            val turnOn = !text.contains("बंद") && !text.contains("off")
            return toggleTorch(turnOn)
        }

        if (text.contains("आवाज बढ़ा") || text.contains("volume up")) {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            return AssistantActionResult("आवाज बढ़ा दी है")
        }
        if (text.contains("आवाज कम") || text.contains("volume down") || text.contains("म्यूट")) {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val dir = if (text.contains("म्यूट")) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_LOWER
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
            return AssistantActionResult("आवाज कम कर दी है")
        }

        if (text.contains("wifi") || text.contains("वाईफाई") || text.contains("सेटिंग")) {
            val intent = Intent(
                if (text.contains("wifi") || text.contains("वाईफाई")) Settings.ACTION_WIFI_SETTINGS
                else Settings.ACTION_SETTINGS
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return AssistantActionResult("सेटिंग्स खोल रहा हूँ")
        }

        if (text.contains("अलार्म") || text.contains("alarm")) {
            context.startActivity(Intent(AlarmClock.ACTION_SET_ALARM).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return AssistantActionResult("अलार्म स्क्रीन खोल रहा हूँ")
        }
        if (text.contains("टाइमर") || text.contains("timer")) {
            context.startActivity(Intent(AlarmClock.ACTION_SET_TIMER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return AssistantActionResult("टाइमर खोल रहा हूँ")
        }

        if (text.startsWith("नोट लिखो") || text.startsWith("याद रखो")) {
            val noteText = rawText.substringAfter("लिखो", "").ifBlank {
                rawText.substringAfter("रखो", "")
            }.trim()
            if (noteText.isNotEmpty()) {
                File(context.filesDir, "lucky_notes.txt").appendText("${Date()}: $noteText\n")
                return AssistantActionResult("नोट सेव कर दिया है")
            }
        }

        if (text.contains("कैमरा") || text.contains("camera") || text.contains("फोटो")) {
            context.startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return AssistantActionResult("कैमरा खोल रहा हूँ")
        }

        val msgPair = parseMessageCommand(text)
        if (msgPair != null) {
            val (name, body) = msgPair
            if (!canReadContacts) return AssistantActionResult("कॉन्टैक्ट्स की अनुमति दें")
            val number = findContactNumber(name) ?: return AssistantActionResult("$name का नंबर नहीं मिला")
            val messageToSend = if (body.isBlank()) "नमस्ते" else body
            if (!openWhatsAppMessage(number, messageToSend)) {
                val sms = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number"))
                    .putExtra("sms_body", messageToSend)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(sms)
            }
            return AssistantActionResult("$name के लिए मैसेज तैयार है")
        }

        if (text.startsWith("कॉल") || text.startsWith("call")) {
            val digits = text.replace(Regex("[^0-9+]"), "")
            val target = if (digits.length >= 6) digits else {
                if (!canReadContacts) return AssistantActionResult("कॉन्टैक्ट्स की अनुमति दें")
                val name = text.removePrefix("कॉल करो").removePrefix("कॉल").removePrefix("call").trim()
                findContactNumber(name)
            }
            return if (target != null) {
                context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$target")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                AssistantActionResult("डायलर खोल रहा हूँ")
            } else {
                AssistantActionResult("कॉल करने के लिए नंबर या नाम नहीं मिला")
            }
        }

        val appQuery = text.replace("खोलो", "").replace("ओपन", "").replace("open", "").trim()
        if (appQuery.isNotEmpty() && openAppByName(appQuery)) {
            return AssistantActionResult("$appQuery खोल रहा हूँ")
        }

        val query = text.removePrefix("सर्च करो").removePrefix("search").trim()
        val searchIntent = Intent(Intent.ACTION_WEB_SEARCH).apply {
            putExtra(SearchManager.QUERY, query.ifEmpty { rawText })
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(searchIntent)
        return AssistantActionResult("इसके बारे में सर्च कर रहा हूँ")
    }

    private fun toggleTorch(enable: Boolean): AssistantActionResult {
        return try {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = manager.cameraIdList.firstOrNull() ?: return AssistantActionResult("फ़्लैश उपलब्ध नहीं है")
            manager.setTorchMode(cameraId, enable)
            AssistantActionResult(if (enable) "टॉर्च चालू कर दी है" else "टॉर्च बंद कर दी है")
        } catch (_: Exception) {
            AssistantActionResult("टॉर्च कंट्रोल नहीं हो सका")
        }
    }

    private fun parseMessageCommand(text: String): Pair<String, String>? {
        val triggers = listOf("मैसेज भेजो", "संदेश भेजो", "send message", "whatsapp करो")
        val trigger = triggers.firstOrNull { text.contains(it) } ?: return null
        val parts = text.split(trigger, limit = 2)
        val name = parts.firstOrNull().orEmpty()
            .replace("को", "").replace("whatsapp", "").replace("व्हाट्सएप", "").trim()
        val body = parts.getOrNull(1).orEmpty().removePrefix("कि").trim()
        return if (name.isBlank()) null else name to body
    }

    private fun findContactNumber(nameQuery: String): String? {
        val cursor = context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$nameQuery%"),
            null
        ) ?: return null
        cursor.use {
            if (it.moveToFirst()) {
                val idx = it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (idx >= 0) return it.getString(idx)
            }
        }
        return null
    }

    private fun openWhatsAppMessage(rawNumber: String, message: String): Boolean {
        val clean = rawNumber.replace(Regex("[^0-9]"), "")
        val num = if (clean.length == 10) "91$clean" else clean
        for (pkg in listOf("com.whatsapp.w4b", "com.whatsapp")) {
            if (context.packageManager.getLaunchIntentForPackage(pkg) != null) {
                val uri = Uri.parse("https://api.whatsapp.com/send?phone=$num&text=${Uri.encode(message)}")
                val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                    setPackage(pkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                return true
            }
        }
        return false
    }

    private fun openAppByName(query: String): Boolean {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
        val match = pm.queryIntentActivities(mainIntent, 0).firstOrNull { info ->
            val label = info.loadLabel(pm).toString().lowercase(Locale.ROOT)
            label.contains(query) || query.contains(label)
        } ?: return false
        val launch = pm.getLaunchIntentForPackage(match.activityInfo.packageName) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launch)
        return true
    }
}
