package org.ace3.archive

import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.documentfile.provider.DocumentFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipEntry
import java.io.BufferedInputStream
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var status: TextView
    private var zipUri: android.net.Uri? = null

    private val chooseZip = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            zipUri = uri
            status.text = "تم اختيار الأرشيف. اختر مجلد الوجهة لاستخراج الملفات."
            chooseFolder.launch(null)
        }
    }
    private val chooseFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val source = zipUri
        if (tree != null && source != null) extract(source, tree)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 48, 32, 32)
        }
        val title = TextView(this).apply {
            text = "ACE3 Source Archive"
            textSize = 24f
        }
        status = TextView(this).apply {
            text = "اختر ملف ACE3 ZIP الأصلي من هاتفك، ثم حدد مجلد استخراج."
            textSize = 16f
            setPadding(0, 24, 0, 24)
        }
        val button = Button(this).apply {
            text = "اختيار أرشيف ACE3 واستخراجه"
            setOnClickListener { chooseZip.launch(arrayOf("application/zip", "application/octet-stream")) }
        }
        layout.addView(title)
        layout.addView(status)
        layout.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(layout)
    }

    private fun extract(source: android.net.Uri, destination: android.net.Uri) {
        status.text = "جارٍ استخراج الملفات..."
        worker.execute {
            try {
                val root = DocumentFile.fromTreeUri(this, destination) ?: error("تعذر فتح مجلد الوجهة")
                val input = contentResolver.openInputStream(source) ?: error("تعذر فتح ملف ZIP")
                var count = 0
                input.use { raw ->
                    ZipInputStream(BufferedInputStream(raw)).use { zip ->
                        var entry: ZipEntry? = zip.nextEntry
                        val dirs = mutableMapOf<String, DocumentFile>("" to root)
                        while (entry != null) {
                            val rawName = entry!!.name.replace('\\', '/')
                            val parts = rawName.split('/').filter { it.isNotBlank() && it != "." }
                            require(parts.none { it == ".." }) { "مسار غير آمن داخل الأرشيف" }
                            if (parts.isNotEmpty()) {
                                var parent = root
                                var parentKey = ""
                                for (part in parts.dropLast(1)) {
                                    parentKey = if (parentKey.isEmpty()) part else "$parentKey/$part"
                                    parent = dirs[parentKey] ?: (parent.findFile(part) ?: parent.createDirectory(part)
                                        ?: error("فشل إنشاء مجلد")).also { dirs[parentKey] = it }
                                }
                                val name = parts.last()
                                if (entry!!.isDirectory) {
                                    val dir = parent.findFile(name) ?: parent.createDirectory(name)
                                    if (dir != null) dirs[rawName.trimEnd('/')] = dir
                                } else {
                                    val file = parent.findFile(name)?.also { it.delete() }
                                        ?: parent.createFile("application/octet-stream", name)
                                        ?: error("فشل إنشاء ملف: $name")
                                    contentResolver.openOutputStream(file.uri, "w")!!.use { out -> zip.copyTo(out) }
                                    count++
                                }
                            }
                            zip.closeEntry()
                            entry = zip.nextEntry
                        }
                    }
                }
                runOnUiThread { status.text = "اكتمل استخراج $count ملفاً." }
            } catch (err: Exception) {
                runOnUiThread { status.text = "فشل الاستخراج: " + err.message }
            }
        }
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }
}
