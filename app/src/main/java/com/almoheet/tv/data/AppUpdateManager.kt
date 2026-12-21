package com.almoheet.tv.data

import android.app.Activity
import android.app.ProgressDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import com.almoheet.tv.BuildConfig
import com.almoheet.tv.model.AppUpdateInfo
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

object AppUpdateManager {

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun checkForUpdates(context: Context, showNoUpdateToast: Boolean = true) {
        Toast.makeText(context, "⏳ جاري التحقق من وجود تحديثات جديدة...", Toast.LENGTH_SHORT).show()

        GistRepository.syncFromGist(context, forceNetwork = true) { payload ->
            val info = payload.appUpdateInfo
            when {
                isMandatoryUpdate(info) && hasValidApkUrl(info.apkUrl) -> {
                    showUpdateDialog(context, info, mandatory = true)
                }
                isUpdateAvailable(info) && hasValidApkUrl(info.apkUrl) -> {
                    showUpdateDialog(context, info, mandatory = false)
                }
                (isMandatoryUpdate(info) || isUpdateAvailable(info)) -> {
                    Toast.makeText(
                        context,
                        "⚠️ وُجد تحديث لكن رابط APK غير صالح في إعدادات Gist.",
                        Toast.LENGTH_LONG
                    ).show()
                }
                showNoUpdateToast -> {
                    Toast.makeText(
                        context,
                        "✅ التطبيق محدث بالفعل (${BuildConfig.VERSION_NAME})",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    /**
     * Checks the cloud policy before the app routes away from the splash screen.
     * A mandatory update blocks navigation only when a valid HTTPS APK URL exists.
     * If the network or metadata is unavailable, the cached/local app remains usable.
     */
    fun enforceMinimumVersion(activity: Activity, onAllowed: () -> Unit) {
        GistRepository.syncFromGist(activity, forceNetwork = true) { payload ->
            if (activity.isFinishing || activity.isDestroyed) return@syncFromGist

            val info = payload.appUpdateInfo
            val mandatory = isMandatoryUpdate(info)
            if (mandatory && hasValidApkUrl(info.apkUrl)) {
                showUpdateDialog(activity, info, mandatory = true)
            } else {
                if (mandatory) {
                    Toast.makeText(
                        activity,
                        "⚠️ تعذر التحقق من رابط التحديث؛ سيتم تشغيل النسخة الحالية مؤقتًا.",
                        Toast.LENGTH_LONG
                    ).show()
                }
                onAllowed()
            }
        }
    }

    private fun isUpdateAvailable(info: AppUpdateInfo): Boolean =
        info.latestVersionCode > BuildConfig.VERSION_CODE

    private fun isMandatoryUpdate(info: AppUpdateInfo): Boolean =
        BuildConfig.VERSION_CODE < info.minimumSupportedVersionCode ||
            (info.forceUpdate && isUpdateAvailable(info))

    private fun hasValidApkUrl(url: String): Boolean =
        url.startsWith("https://", ignoreCase = true) &&
            url.lowercase().contains(".apk")

    private fun showUpdateDialog(context: Context, info: AppUpdateInfo, mandatory: Boolean) {
        val notes = info.releaseNotes.ifBlank { "تحسينات وإصلاحات عامة." }
        val message = if (mandatory) {
            "هذا التحديث مطلوب لمواصلة استخدام التطبيق.\n\n📋 ملاحظات الإصدار:\n$notes"
        } else {
            "تم إطلاق إصدار جديد من تطبيق المحيط TV!\n\n📋 ملاحظات الإصدار:\n$notes\n\nهل ترغب في تحميل وتثبيت التحديث الآن؟"
        }

        val builder = AlertDialog.Builder(context)
            .setTitle("🚀 تحديث جديد متوفر (${info.latestVersionName})")
            .setMessage(message)
            .setPositiveButton("تحميل وتثبيت الآن 🚀") { _, _ ->
                downloadAndInstallApk(context, info.apkUrl)
            }

        if (!mandatory) {
            builder.setNegativeButton("لاحقًا", null)
        } else {
            builder.setCancelable(false)
        }

        builder.show()
    }

    private fun downloadAndInstallApk(context: Context, apkUrl: String) {
        @Suppress("DEPRECATION")
        val progressDialog = ProgressDialog(context).apply {
            setTitle("🚀 جاري تحميل التحديث")
            setMessage("يرجى الانتظار أثناء تحميل ملف التحديث...")
            setProgressStyle(ProgressDialog.STYLE_HORIZONTAL)
            isIndeterminate = false
            max = 100
            setCancelable(false)
            show()
        }

        executor.execute {
            try {
                val req = Request.Builder()
                    .url(apkUrl)
                    .header("User-Agent", "Mozilla/5.0")
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        mainHandler.post {
                            progressDialog.dismiss()
                            Toast.makeText(context, "❌ تعذر تحميل ملف التحديث من السيرفر", Toast.LENGTH_LONG).show()
                        }
                        return@execute
                    }

                    val body = resp.body ?: run {
                        mainHandler.post {
                            progressDialog.dismiss()
                            Toast.makeText(context, "❌ ملف التحديث فارغ", Toast.LENGTH_LONG).show()
                        }
                        return@execute
                    }

                    val totalBytes = body.contentLength()
                    val apkFile = File(context.cacheDir, "almoheet_tv_update.apk")
                    val inputStream = body.byteStream()
                    val outputStream = FileOutputStream(apkFile)

                    val buffer = ByteArray(8192)
                    var read: Int
                    var downloadedBytes = 0L

                    while (inputStream.read(buffer).also { read = it } != -1) {
                        outputStream.write(buffer, 0, read)
                        downloadedBytes += read
                        if (totalBytes > 0) {
                            val percent = ((downloadedBytes * 100) / totalBytes).toInt()
                            mainHandler.post { progressDialog.progress = percent }
                        }
                    }

                    outputStream.flush()
                    outputStream.close()
                    inputStream.close()

                    mainHandler.post {
                        progressDialog.dismiss()
                        installApk(context, apkFile)
                    }
                }
            } catch (e: Exception) {
                mainHandler.post {
                    progressDialog.dismiss()
                    Toast.makeText(context, "❌ خطأ أثناء التحميل: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun installApk(context: Context, apkFile: File) {
        try {
            if (!apkFile.exists()) {
                Toast.makeText(context, "❌ تعذر العثور على ملف التحديث", Toast.LENGTH_SHORT).show()
                return
            }

            val intent = Intent(Intent.ACTION_VIEW).apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    val contentUri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        apkFile
                    )
                    setDataAndType(contentUri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } else {
                    @Suppress("DEPRECATION")
                    setDataAndType(Uri.fromFile(apkFile), "application/vnd.android.package-archive")
                }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(context, "❌ فشل بدء تثبيت التحديث: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
