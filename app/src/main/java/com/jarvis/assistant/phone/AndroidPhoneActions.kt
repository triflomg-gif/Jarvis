package com.jarvis.assistant.phone

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract
import com.jarvis.assistant.core.AppInfo
import com.jarvis.assistant.core.Contact
import com.jarvis.assistant.core.PhoneActions
import com.jarvis.assistant.core.VolumeChange

/** Мгновенные действия через стандартные механизмы Android, без ИИ. */
class AndroidPhoneActions(private val context: Context) : PhoneActions {

  @Volatile private var appsCache: List<AppInfo> = emptyList()
  @Volatile private var appsCacheAt = 0L

  private fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

  override fun hasContactsPermission() = granted(Manifest.permission.READ_CONTACTS)

  override fun findContacts(query: String): List<Contact> {
    if (!hasContactsPermission()) return emptyList()
    val out = ArrayList<Contact>()
    try {
      context.contentResolver.query(
        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
        arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
        null,
        null,
        null,
      )?.use { c ->
        val iName = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
        val iNum = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
        while (c.moveToNext()) {
          val name = if (iName >= 0) c.getString(iName) else null
          val num = if (iNum >= 0) c.getString(iNum) else null
          if (!name.isNullOrBlank() && !num.isNullOrBlank()) out.add(Contact(name, num))
        }
      }
    } catch (_: Exception) {}
    return out
  }

  private fun start(intent: Intent): Boolean =
    try {
      intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      context.startActivity(intent)
      true
    } catch (_: Exception) {
      false
    }

  override fun call(phone: String): Boolean {
    val uri = Uri.fromParts("tel", phone, null)
    // Есть разрешение — звоним сразу, нет — открываем номеронабиратель с номером.
    return if (granted(Manifest.permission.CALL_PHONE)) start(Intent(Intent.ACTION_CALL, uri))
    else start(Intent(Intent.ACTION_DIAL, uri))
  }

  override fun openSms(phone: String, text: String): Boolean =
    start(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(phone))).putExtra("sms_body", text))

  override fun setAlarm(hour: Int, minute: Int): Boolean =
    start(
      Intent(AlarmClock.ACTION_SET_ALARM)
        .putExtra(AlarmClock.EXTRA_HOUR, hour)
        .putExtra(AlarmClock.EXTRA_MINUTES, minute)
        .putExtra(AlarmClock.EXTRA_MESSAGE, "Джарвис")
        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
    )

  override fun setTimer(seconds: Int): Boolean =
    start(
      Intent(AlarmClock.ACTION_SET_TIMER)
        .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
        .putExtra(AlarmClock.EXTRA_MESSAGE, "Джарвис")
        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
    )

  override fun torch(on: Boolean): Boolean =
    try {
      val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
      val id =
        cm.cameraIdList.firstOrNull { cid ->
          cm.getCameraCharacteristics(cid).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
      if (id == null) false
      else {
        cm.setTorchMode(id, on)
        true
      }
    } catch (_: Exception) {
      false
    }

  override fun volume(change: VolumeChange): Boolean =
    try {
      val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
      val stream = AudioManager.STREAM_MUSIC
      when (change) {
        VolumeChange.UP -> {
          am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
          am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, 0)
        }
        VolumeChange.DOWN -> {
          am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
          am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, 0)
        }
        VolumeChange.MUTE -> am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
        VolumeChange.MAX -> am.setStreamVolume(stream, am.getStreamMaxVolume(stream), AudioManager.FLAG_SHOW_UI)
      }
      true
    } catch (_: Exception) {
      false
    }

  override fun installedApps(): List<AppInfo> {
    val now = System.currentTimeMillis()
    if (appsCache.isNotEmpty() && now - appsCacheAt < 60_000) return appsCache
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val list =
      try {
        pm.queryIntentActivities(intent, 0)
          .map { AppInfo(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
          .filter { it.packageName != context.packageName }
          .distinctBy { it.packageName }
      } catch (_: Exception) {
        emptyList()
      }
    appsCache = list
    appsCacheAt = now
    return list
  }

  override fun launch(packageName: String): Boolean {
    val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
    return start(intent)
  }
}
