package com.bellatrixos.ui.voice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.os.Build
import android.provider.Settings
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * The recognizer to listen with, other than Google's on-device one: the phone's pick, else any real one. Real
 * ones say so with their android.speech meta-data; FUTO Voice Input has a stand-in without, that answers
 * nothing, and Android makes it the phone's pick when it's the only one. Null for none.
 */
internal fun regularService(context: Context): ComponentName? {
    val real =
        runCatching { context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), PackageManager.GET_META_DATA) }
            .getOrDefault(emptyList())
            .mapNotNull { it.serviceInfo }
            .filter { it.metaData?.containsKey(RecognitionService.SERVICE_META_DATA) == true }
            .map { ComponentName(it.packageName, it.name) }
    return picked(context)?.takeIf { it in real } ?: real.firstOrNull()
}

/** The recognizer picked in the phone's settings, if it can be read. */
internal fun picked(context: Context) =
    runCatching { Settings.Secure.getString(context.contentResolver, "voice_recognition_service") }
        .getOrNull()
        ?.let(ComponentName::unflattenFromString)

/** Whether a speech app has a "speak now" screen, for [speakNow]. */
internal fun canSpeakNow(context: Context) =
    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).resolveActivity(context.packageManager) != null

/**
 * Whether the on-device recognizer is there. Android's own check only reads which one the system names, so
 * with that app disabled (or never installed) it says yes and listening fails at once (error 10): the named
 * service has to resolve too.
 */
internal fun onDeviceAvailable(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) return false
    val res = Resources.getSystem()
    val id = res.getIdentifier("config_defaultOnDeviceSpeechRecognitionService", "string", "android")
    if (id == 0) return true
    val component = ComponentName.unflattenFromString(res.getString(id)) ?: return false
    return runCatching { context.packageManager.getServiceInfo(component, 0).isEnabled && context.packageManager.getApplicationInfo(component.packageName, 0).enabled }.getOrDefault(false)
}

/**
 * Whether the phone's recognizer is one picked over Google's (Transcribro, Kõnele): that's used then, not Google's
 * on-device one. Google's on-device one is only preferred to its own Speech Services, for the beeps.
 */
internal fun pickedOther(context: Context): Boolean {
    val app = regularService(context)?.packageName ?: return false
    return !app.startsWith("com.google.")
}
