package com.y.cleaner

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.Gravity
import android.widget.*
import rikka.shizuku.Shizuku
import java.io.File
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var result: TextView
    private lateinit var scanButton: Button
    private lateinit var cleanButton: Button

    private val junkFiles = mutableListOf<File>()
    private var totalBytes = 0L

    private val shizukuPermissionListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == 1001 && grantResult == PackageManager.PERMISSION_GRANTED) {
                clearAllAppCache()
            } else if (requestCode == 1001) {
                showMessage("تم رفض صلاحية شيزوكو")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        buildInterface()
        updatePermissionStatus()
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        if (::status.isInitialized) updatePermissionStatus()
    }

    private fun buildInterface() {
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(0xFF101321.toInt())

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 32, 24, 32)
        }

        val title = TextView(this).apply {
            text = "Y CLEANER PRO"
            textSize = 27f
            setTextColor(0xFF66E0C2.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 10, 0, 8)
        }

        val subtitle = TextView(this).apply {
            text = "منظف الهاتف الذكي"
            textSize = 16f
            setTextColor(0xFFBBBBCC.toInt())
            gravity = Gravity.CENTER
        }

        status = TextView(this).apply {
            textSize = 15f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            setPadding(12, 24, 12, 24)
        }

        val permissionButton = makeButton("منح صلاحية الوصول للملفات")
        permissionButton.setOnClickListener { requestFilePermission() }

        scanButton = makeButton("ابدأ فحص الهاتف")
        scanButton.setOnClickListener { startScan() }

        result = TextView(this).apply {
            text = "لم يتم إجراء فحص بعد"
            textSize = 16f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(8, 24, 8, 24)
        }

        cleanButton = makeButton("حذف الملفات التي تم اكتشافها")
        cleanButton.isEnabled = false
        cleanButton.setOnClickListener { confirmClean() }

        val cacheButton = makeButton("مسح كاش كل التطبيقات بشيزوكو")
        cacheButton.setOnClickListener { requestSystemCacheClear() }

        val unclassifiedButton = makeButton("فحص الملفات غير المصنفة")
        unclassifiedButton.setOnClickListener { scanUnclassified() }

        val ramButton = makeButton("تنظيف الرامات")
        ramButton.setOnClickListener { cleanRam() }

        val note = TextView(this).apply {
            text = "ملاحظة: مسح الكاش وتنظيف الرامات يحتاج تطبيق شيزوكو شغال ومفعّل."
            textSize = 13f
            setTextColor(0xFFAAAAAA.toInt())
            setPadding(8, 24, 8, 8)
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(status)
        root.addView(permissionButton)
        root.addView(scanButton)
        root.addView(result)
        root.addView(cleanButton)
        root.addView(cacheButton)
        root.addView(unclassifiedButton)
        root.addView(ramButton)
        root.addView(note)

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun makeButton(label: String): Button {
        return Button(this).apply {
            text = label
            textSize = 15f
            isAllCaps = false
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(0xFF176B61.toInt())

            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            params.setMargins(0, 12, 0, 12)
            layoutParams = params
        }
    }

    private fun hasFilePermission(): Boolean {
        return android.os.Build.VERSION.SDK_INT < 30 ||
            Environment.isExternalStorageManager()
    }

    private fun updatePermissionStatus() {
        status.text = if (hasFilePermission()) {
            "صلاحية الملفات: مفعلة"
        } else {
            "صلاحية الملفات: غير مفعلة"
        }
    }

    private fun requestFilePermission() {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } catch (_: Exception) {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                )
            }
        }
    }

    private fun startScan() {
        if (!hasFilePermission()) {
            requestFilePermission()
            return
        }

        scanButton.isEnabled = false
        cleanButton.isEnabled = false
        result.text = "جاري فحص الملفات، انتظر..."

        Thread {
            val found = mutableListOf<File>()
            val now = System.currentTimeMillis()
            val threeDays = 3L * 24 * 60 * 60 * 1000
            val fourteenDays = 14L * 24 * 60 * 60 * 1000
            val base = Environment.getExternalStorageDirectory()

            fun scanDirectory(dir: File) {
                val children = try {
                    dir.listFiles() ?: return
                } catch (_: Exception) {
                    return
                }

                for (file in children) {
                    try {
                        if (file.name == "Android") continue

                        if (file.isDirectory) {
                            if (file.name.equals(".thumbnails", true)) {
                                collectThumbnailFiles(file, found)
                            } else {
                                scanDirectory(file)
                            }
                            continue
                        }

                        if (!file.isFile || !file.canRead()) continue

                        val age = now - file.lastModified()
                        val name = file.name.lowercase(Locale.ROOT)

                        val isOldTemp =
                            (name.endsWith(".tmp") ||
                             name.endsWith(".temp")) && age > threeDays

                        val isOldLog =
                            name.endsWith(".log") && age > fourteenDays

                        if (isOldTemp || isOldLog) {
                            found.add(file)
                        }
                    } catch (_: Exception) {
                    }
                }
            }

            scanDirectory(base)

            val bytes = found.sumOf {
                try { it.length() } catch (_: Exception) { 0L }
            }

            runOnUiThread {
                junkFiles.clear()
                junkFiles.addAll(found)
                totalBytes = bytes

                result.text =
                    "انتهى الفحص\n\n" +
                    "الملفات المكتشفة: ${found.size}\n" +
                    "المساحة المحتملة: ${formatSize(bytes)}"

                cleanButton.isEnabled = found.isNotEmpty()
                scanButton.isEnabled = true
            }
        }.start()
    }

    private fun collectThumbnailFiles(
        directory: File,
        output: MutableList<File>
    ) {
        val children = try {
            directory.listFiles() ?: return
        } catch (_: Exception) {
            return
        }

        for (file in children) {
            try {
                if (file.isDirectory) {
                    collectThumbnailFiles(file, output)
                } else if (file.isFile && file.canRead()) {
                    output.add(file)
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun scanUnclassified() {
        if (!hasFilePermission()) {
            requestFilePermission()
            return
        }

        result.text = "جاري فحص الملفات غير المصنفة..."
        cleanButton.isEnabled = false

        Thread {
            val known = setOf(
                "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic",
                "mp4", "mkv", "avi", "mov", "3gp", "webm",
                "mp3", "wav", "ogg", "m4a", "aac", "flac",
                "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt",
                "zip", "rar", "7z", "tar", "gz",
                "apk", "obb"
            )

            val found = mutableListOf<File>()
            val base = Environment.getExternalStorageDirectory()

            fun walk(dir: File) {
                val children = try {
                    dir.listFiles() ?: return
                } catch (_: Exception) {
                    return
                }

                for (file in children) {
                    try {
                        if (file.name == "Android") continue
                        if (file.isDirectory) {
                            walk(file)
                            continue
                        }
                        if (!file.isFile || !file.canRead()) continue
                        if (file.length() == 0L) continue

                        val ext = file.extension.lowercase(Locale.ROOT)
                        if (ext.isEmpty() || ext !in known) {
                            found.add(file)
                        }
                    } catch (_: Exception) {
                    }
                }
            }

            walk(base)
            found.sortByDescending { it.length() }

            val bytes = found.sumOf {
                try { it.length() } catch (_: Exception) { 0L }
            }

            val preview = found.take(20).joinToString("\n") {
                "${it.name}  (${formatSize(it.length())})"
            }

            runOnUiThread {
                junkFiles.clear()
                junkFiles.addAll(found)
                totalBytes = bytes

                result.text =
                    "الملفات غير المصنفة: ${found.size}\n" +
                    "حجمها الكلي: ${formatSize(bytes)}\n\n" +
                    if (found.isEmpty()) "مفيش ملفات غير مصنفة" else "أكبرها:\n$preview"

                cleanButton.isEnabled = found.isNotEmpty()
            }
        }.start()
    }

    private fun confirmClean() {
        if (junkFiles.isEmpty()) return

        AlertDialog.Builder(this)
            .setTitle("تأكيد الحذف")
            .setMessage(
                "سيتم حذف ${junkFiles.size} ملف بحجم تقريبي ${formatSize(totalBytes)}.\nهل تريد المتابعة؟"
            )
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("حذف") { _, _ -> deleteJunk() }
            .show()
    }

    private fun deleteJunk() {
        var deleted = 0
        var freed = 0L

        for (file in junkFiles) {
            try {
                val size = file.length()
                if (file.exists() && file.delete()) {
                    deleted++
                    freed += size
                }
            } catch (_: Exception) {
            }
        }

        junkFiles.clear()
        totalBytes = 0L
        cleanButton.isEnabled = false

        result.text =
            "اكتملت عملية التنظيف\n\n" +
            "الملفات المحذوفة: $deleted\n" +
            "المساحة التي تم تحريرها: ${formatSize(freed)}"
    }

    private fun requestSystemCacheClear() {
        if (!Shizuku.pingBinder()) {
            showMessage("شيزوكو مش شغال. افتح تطبيق شيزوكو وفعّله الأول.")
            return
        }

        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
            clearAllAppCache()
        } else {
            Shizuku.requestPermission(1001)
        }
    }

    private fun runShizukuCommand(command: String): Int {
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        method.isAccessible = true

        val process = method.invoke(
            null,
            arrayOf("sh", "-c", command),
            null,
            null
        ) as Process

        process.inputStream.bufferedReader().readText()
        process.errorStream.bufferedReader().readText()
        return process.waitFor()
    }

    private fun clearAllAppCache() {
        result.text = "جاري مسح كاش كل التطبيقات..."

        Thread {
            val message = try {
                val exitCode = runShizukuCommand("pm trim-caches 999G")
                if (exitCode == 0) {
                    "تم مسح كاش كل التطبيقات بنجاح"
                } else {
                    "فشل مسح الكاش، كود الخطأ: $exitCode"
                }
            } catch (e: Exception) {
                "حصل خطأ: ${e.message}"
            }

            runOnUiThread { result.text = message }
        }.start()
    }

    private fun ramInfo(): String {
        val manager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)

        val total = info.totalMem
        val available = info.availMem
        val used = total - available
        val percent = if (total > 0) used * 100 / total else 0

        return "الرام الكلية: ${formatSize(total)}\n" +
            "المستخدمة: ${formatSize(used)} ($percent%)\n" +
            "المتاحة: ${formatSize(available)}"
    }

    private fun cleanRam() {
        if (!Shizuku.pingBinder()) {
            result.text = ramInfo() + "\n\nشيزوكو مش شغال، فمش هقدر أنضف الخلفية."
            return
        }

        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            Shizuku.requestPermission(1001)
            return
        }

        result.text = ramInfo() + "\n\nجاري تنظيف الرامات..."

        Thread {
            val message = try {
                runShizukuCommand("am kill-all")
                Thread.sleep(1000)
                "تم تنظيف تطبيقات الخلفية\n\n" + ramInfo()
            } catch (e: Exception) {
                "حصل خطأ: ${e.message}"
            }

            runOnUiThread { result.text = message }
        }.start()
    }

    private fun showMessage(text: String) {
        AlertDialog.Builder(this)
            .setTitle("تنبيه")
            .setMessage(text)
            .setPositiveButton("حسنًا", null)
            .show()
    }

    private fun formatSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes بايت"

        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.2f KB", kb)

        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.2f MB", mb)

        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }
}
