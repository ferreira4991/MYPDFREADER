package com.custom.pdfextrator

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private var currentPdfUri: Uri? = null
    private var currentPageIndex = 0
    private var totalPages = 0
    private lateinit var pdfImageView: ImageView
    private lateinit var txtPagina: TextView

    private val pickPdfLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { loadNewPdf(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }

        val btnAbrir = Button(this).apply { text = "1. Abrir PDF" }
        val btnExtrair = Button(this).apply { text = "2. Extrair Todas as Imagens" }
        txtPagina = TextView(this).apply {
            text = "Nenhum PDF aberto"
            textAlignment = TextView.TEXT_ALIGNMENT_CENTER
            setPadding(0, 8, 0, 8)
        }

        val navLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val btnAnterior = Button(this).apply {
            text = "< Anterior"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnProxima = Button(this).apply {
            text = "Próxima >"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        navLayout.addView(btnAnterior)
        navLayout.addView(btnProxima)

        pdfImageView = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            adjustViewBounds = true
        }

        layout.addView(btnAbrir)
        layout.addView(btnExtrair)
        layout.addView(txtPagina)
        layout.addView(pdfImageView)
        layout.addView(navLayout)
        setContentView(layout)

        btnAbrir.setOnClickListener {
            pickPdfLauncher.launch(arrayOf("application/pdf"))
        }

        btnAnterior.setOnClickListener {
            val uri = currentPdfUri ?: return@setOnClickListener
            if (currentPageIndex > 0) {
                currentPageIndex--
                renderPage(uri, currentPageIndex)
            }
        }

        btnProxima.setOnClickListener {
            val uri = currentPdfUri ?: return@setOnClickListener
            if (currentPageIndex < totalPages - 1) {
                currentPageIndex++
                renderPage(uri, currentPageIndex)
            }
        }

        btnExtrair.setOnClickListener {
            val uri = currentPdfUri
            if (uri == null) {
                Toast.makeText(this, "Abra um PDF primeiro!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            extractAllImages(uri)
        }

        // Verifica se o app foi aberto pelo menu "Abrir com..." de outro aplicativo
        if (intent?.action == Intent.ACTION_VIEW && intent.data != null) {
            loadNewPdf(intent.data!!)
        }
    }

    private fun loadNewPdf(uri: Uri) {
        currentPdfUri = uri
        currentPageIndex = 0
        renderPage(uri, currentPageIndex)
    }

    private fun renderPage(uri: Uri, pageIndex: Int) {
        try {
            val fileDescriptor = contentResolver.openFileDescriptor(uri, "r") ?: return
            val renderer = PdfRenderer(fileDescriptor)
            totalPages = renderer.pageCount

            val page = renderer.openPage(pageIndex)
            val bitmap = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

            pdfImageView.setImageBitmap(bitmap)
            txtPagina.text = "Página ${pageIndex + 1} de $totalPages"

            page.close()
            renderer.close()
            fileDescriptor.close()
        } catch (e: Exception) {
            Toast.makeText(this, "Erro ao ler página: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun extractAllImages(uri: Uri) {
        Toast.makeText(this, "Extraindo imagens...", Toast.LENGTH_SHORT).show()

        lifecycleScope.launch(Dispatchers.IO) {
            var count = 0
            try {
                contentResolver.openInputStream(uri)?.use { inputStream ->
                    val document = PDDocument.load(inputStream)
                    for (page in document.pages) {
                        val resources = page.resources ?: continue
                        for (xObjectName in resources.xObjectNames) {
                            val xObject = resources.getXObject(xObjectName)
                            if (xObject is PDImageXObject) {
                                val bitmap = xObject.image
                                saveBitmapToGallery(bitmap, "pdf_img_${System.currentTimeMillis()}_$count.png")
                                count++
                            }
                        }
                    }
                    document.close()
                }

                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@MainActivity,
                        "$count imagens salvas em Pictures/PDF_Extraidas!",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Erro: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun saveBitmapToGallery(bitmap: Bitmap, filename: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/PDF_Extraidas")
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return
            contentResolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "PDF_Extraidas")
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, filename)
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }
    }
}
