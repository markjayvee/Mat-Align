package com.markeralign.brother12x12

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.*
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.core.Point
import org.opencv.imgproc.Imgproc
import java.io.File
import java.io.OutputStream
import kotlin.math.*

class MainActivity : ComponentActivity() {
    private var original: Bitmap? = null
    private var adjusted: Bitmap? = null
    private var result: Bitmap? = null
    private val points = mutableListOf<PointF>()
    private var selected = 0
    private var step = 1f
    private var brightness = 0
    private var contrast = 100
    private lateinit var editor: PointEditorView
    private lateinit var countLabel: TextView
    private lateinit var status: TextView
    private lateinit var preview: ImageView
    private lateinit var alignButton: Button
    private lateinit var savePngButton: Button
    private lateinit var saveSvgButton: Button
    private lateinit var pointButtons: List<Button>
    private var cameraUri: Uri? = null
    private var opencvReady = false
    private var vectorSvg: String? = null

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let { loadUri(it) } }
    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) cameraUri?.let { loadUri(it) } else showStatus("Camera capture cancelled.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        opencvReady = OpenCVLoader.initLocal()
        buildUi()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(248,250,252)) }
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(28)) }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        content.addView(text("Brother 12x12 Align", 25f, true, Color.rgb(15,23,42)))
        content.addView(text("Native Android photo alignment", 14f, false, Color.DKGRAY))
        content.addView(gap(14))
        content.addView(text("ORIGINAL PHOTO", 15f, true, Color.rgb(30,41,59)))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(button("Take photo with camera") { launchCamera() }, LinearLayout.LayoutParams(0, dp(48), 1f))
        row.addView(button("Choose photo") { pickImage.launch("image/*") }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { leftMargin = dp(8) })
        content.addView(row)
        content.addView(gap(10))

        content.addView(text("Brightness", 14f, true, Color.DKGRAY))
        val bValue = text("0", 13f, false, Color.GRAY)
        content.addView(bValue)
        val bSeek = SeekBar(this).apply { max = 200; progress = 100 }
        content.addView(bSeek)
        content.addView(text("Contrast", 14f, true, Color.DKGRAY))
        val cValue = text("100%", 13f, false, Color.GRAY)
        content.addView(cValue)
        val cSeek = SeekBar(this).apply { max = 200; progress = 100 }
        content.addView(cSeek)
        bSeek.setOnSeekBarChangeListener(simpleSeek { brightness = it - 100; bValue.text = if (brightness > 0) "+$brightness" else "$brightness"; refreshAdjusted() })
        cSeek.setOnSeekBarChangeListener(simpleSeek { contrast = it; cValue.text = "$contrast%"; refreshAdjusted() })

        content.addView(gap(14)); content.addView(text("SELECT FOUR CORNERS", 15f, true, Color.rgb(30,41,59)))
        content.addView(text("Tap the photo in this order: Top Left, Top Right, Bottom Right, Bottom Left. Select a corner below to zoom in and fine-tune it.", 13f, false, Color.DKGRAY))
        countLabel = text("0 of 4 selected", 14f, true, Color.rgb(37,99,235)); content.addView(countLabel)
        editor = PointEditorView(this).apply { background = rounded(Color.rgb(226,232,240), 10); minimumHeight = dp(250) }
        content.addView(editor, LinearLayout.LayoutParams(-1, dp(330)))
        content.addView(gap(8))
        pointButtons = listOf("Top Left", "Top Right", "Bottom Right", "Bottom Left").mapIndexed { i, name ->
            button(name) { if (i < points.size) { selected = i; refreshEditor() } }
        }
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        pointButtons.forEach { tabs.addView(it, LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(3) }) }
        content.addView(tabs)
        content.addView(text("Movement amount", 13f, true, Color.DKGRAY))
        val steps = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(1f,5f,10f,100f).forEach { v -> steps.addView(button("${v.toInt()} px") { step = v; showStatus("Movement: ${v.toInt()} px") }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(3) }) }
        content.addView(steps)
        val arrows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        arrows.addView(repeatButton("↑",0f,-1f))
        val middle = LinearLayout(this).apply { gravity = Gravity.CENTER }
        middle.addView(repeatButton("←",-1f,0f)); middle.addView(button("•") {}, LinearLayout.LayoutParams(dp(54),dp(48))); middle.addView(repeatButton("→",1f,0f))
        arrows.addView(middle); arrows.addView(repeatButton("↓",0f,1f)); content.addView(arrows)
        content.addView(button("Clear all points") { points.clear(); selected=0; result=null; vectorSvg=null; refreshEditor(); showStatus("Points cleared.") })
        content.addView(gap(12))
        alignButton = button("Align & crop photo") { alignPhoto() }; alignButton.isEnabled = false; content.addView(alignButton)
        content.addView(gap(8))
        content.addView(text("ALIGNED RESULT · 12 × 12 INCHES · 300 DPI", 14f, true, Color.rgb(30,41,59)))
        preview = ImageView(this).apply { adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER; background = rounded(Color.WHITE, 8) }
        content.addView(preview, LinearLayout.LayoutParams(-1, dp(280)))
        savePngButton = button("Save PNG to Pictures") { result?.let { saveBitmap(it) } }.also { it.isEnabled=false }; content.addView(savePngButton)
        saveSvgButton = button("Save editable SVG") { vectorSvg?.let { saveText(it, "image/svg+xml", "markeralign-corrected.svg", Environment.DIRECTORY_DOWNLOADS) } }.also { it.isEnabled=false }; content.addView(saveSvgButton)
        content.addView(button("Save blank 12 × 12 SVG square") { saveText(blankSquareSvg(), "image/svg+xml", "white-square-12x12.svg", Environment.DIRECTORY_DOWNLOADS) })
        status = text("Choose or take a photo to begin.", 13f, false, Color.rgb(71,85,105)); content.addView(gap(8)); content.addView(status)
    }

    private fun simpleSeek(action: (Int)->Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { action(progress) }
        override fun onStartTrackingTouch(seekBar: SeekBar?) {}
        override fun onStopTrackingTouch(seekBar: SeekBar?) {}
    }

    private fun launchCamera() {
        val dir = File(cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(this, "$packageName.provider", file)
        cameraUri = uri
        takePhoto.launch(uri)
    }

    private fun loadUri(uri: Uri) {
        try {
            val bounds = contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it) }
                ?: throw IllegalArgumentException("Image could not be decoded")
            val orientation = try { contentResolver.openInputStream(uri).use { ExifInterface(it!!).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) } } catch (_: Exception) { ExifInterface.ORIENTATION_NORMAL }
            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f,1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f,-1f)
            }
            original = if (!matrix.isIdentity) Bitmap.createBitmap(bounds,0,0,bounds.width,bounds.height,matrix,true) else bounds
            brightness=0; contrast=100; points.clear(); selected=0; result=null; vectorSvg=null
            refreshAdjusted(); preview.setImageDrawable(null); savePngButton.isEnabled=false; saveSvgButton.isEnabled=false
            showStatus("Photo loaded. Select its four corners in the required order.")
        } catch (e: Exception) { showStatus("Could not open photo: ${e.message}") }
    }

    private fun refreshAdjusted() {
        val src=original ?: return
        val out=Bitmap.createBitmap(src.width,src.height,Bitmap.Config.ARGB_8888)
        val c=Canvas(out); val paint=Paint(Paint.FILTER_BITMAP_FLAG)
        val b=brightness/100f
        val contrastScale=contrast/100f
        val translate=128f*(1f-contrastScale)+b*255f
        val cm=ColorMatrix(floatArrayOf(contrastScale,0f,0f,0f,translate, 0f,contrastScale,0f,0f,translate, 0f,0f,contrastScale,0f,translate, 0f,0f,0f,1f,0f))
        paint.colorFilter=ColorMatrixColorFilter(cm); c.drawBitmap(src,0f,0f,paint)
        adjusted?.recycle(); adjusted=out; refreshEditor()
    }

    private fun refreshEditor() {
        if (::editor.isInitialized) editor.invalidate()
        if (::countLabel.isInitialized) countLabel.text="${points.size} of 4 selected" + if(points.size<4) " · next: ${listOf("Top Left","Top Right","Bottom Right","Bottom Left")[points.size]}" else " · adjust points or align"
        if (::alignButton.isInitialized) alignButton.isEnabled=adjusted!=null && points.size==4
        if (::pointButtons.isInitialized) pointButtons.forEachIndexed { i,b -> b.isEnabled=i<points.size; b.alpha=if(i==selected)1f else .72f }
    }

    private fun nudge(dx: Float,dy: Float) {
        if(selected !in points.indices) return
        val p=points[selected]; p.x=(p.x+dx*step).coerceIn(0f,(original?.width?:1)-1f); p.y=(p.y+dy*step).coerceIn(0f,(original?.height?:1)-1f); refreshEditor()
    }

    private fun repeatButton(label:String,dx:Float,dy:Float): Button {
        val b=button(label) {}; val handler=android.os.Handler(mainLooper); var running=false
        val task=object:Runnable { override fun run(){ if(!running)return; nudge(dx,dy); handler.postDelayed(this,65) } }
        b.setOnTouchListener { _,event -> when(event.action){ MotionEvent.ACTION_DOWN -> { running=true; nudge(dx,dy); handler.postDelayed(task,280); true }; MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> { running=false; handler.removeCallbacks(task); true }; else -> true } }
        return b
    }

    private fun alignPhoto() {
        val src=adjusted ?: return
        if(points.size!=4) return
        if (!opencvReady) { showStatus("The image processing engine did not load. Please rebuild the app."); return }
        alignButton.isEnabled=false; showStatus("Straightening and cropping…")
        Thread {
            try {
                val maxSide=2200.0; val scale=min(1.0,maxSide/max(src.width,src.height))
                val small=if(scale<1.0) Bitmap.createScaledBitmap(src,(src.width*scale).roundToInt().coerceAtLeast(1),(src.height*scale).roundToInt().coerceAtLeast(1),true) else src
                val input=Mat(); Utils.bitmapToMat(small,input)
                val srcPts=MatOfPoint2f(*points.map { Point(it.x*scale,it.y*scale) }.toTypedArray())
                val dstPts=MatOfPoint2f(Point(0.0,0.0),Point(3600.0,0.0),Point(3600.0,3600.0),Point(0.0,3600.0))
                val h=Imgproc.getPerspectiveTransform(srcPts,dstPts)
                val warped=Mat(3600,3600,CvType.CV_8UC4,Scalar(255.0,255.0,255.0,255.0))
                Imgproc.warpPerspective(input,warped,h,Size(3600.0,3600.0),Imgproc.INTER_CUBIC,Core.BORDER_CONSTANT,Scalar(255.0,255.0,255.0,255.0))
                val out=Bitmap.createBitmap(3600,3600,Bitmap.Config.ARGB_8888); out.density=300; Utils.matToBitmap(warped,out)
                val svg=traceSvg(out)
                input.release();srcPts.release();dstPts.release();h.release();warped.release(); if(small!==src)small.recycle()
                runOnUiThread { result=out; vectorSvg=svg; preview.setImageBitmap(Bitmap.createScaledBitmap(out,900,900,true)); savePngButton.isEnabled=true; saveSvgButton.isEnabled=true; alignButton.isEnabled=true; showStatus("Done! PNG and editable SVG are ready to save.") }
            } catch(e:Exception) { runOnUiThread { alignButton.isEnabled=true; showStatus("Could not align photo: ${e.message}") } }
        }.start()
    }

    private fun traceSvg(bitmap:Bitmap):String {
        val small=Bitmap.createScaledBitmap(bitmap,900,900,true); val src=Mat(); Utils.bitmapToMat(small,src); val gray=Mat(); val binary=Mat(); val contours=ArrayList<MatOfPoint>(); val hierarchy=Mat()
        Imgproc.cvtColor(src,gray,Imgproc.COLOR_RGBA2GRAY); Imgproc.threshold(gray,binary,0.0,255.0,Imgproc.THRESH_BINARY_INV or Imgproc.THRESH_OTSU)
        Imgproc.findContours(binary,contours,hierarchy,Imgproc.RETR_TREE,Imgproc.CHAIN_APPROX_SIMPLE)
        val hier=IntArray((hierarchy.total()*hierarchy.channels()).toInt()); if(hier.isNotEmpty()) hierarchy.get(0,0,hier)
        val sb=StringBuilder("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"12in\" height=\"12in\" viewBox=\"0 0 3600 3600\"><title>White and gray vector trace</title><desc>Artwork traced into editable white and gray vector paths.</desc><rect width=\"3600\" height=\"3600\" fill=\"#ffffff\"/>")
        contours.forEachIndexed { i, contour ->
            if(abs(Imgproc.contourArea(contour))>=1.5) {
                val approx=MatOfPoint2f(); val curve=MatOfPoint2f(*contour.toArray().map { Point(it.x,it.y) }.toTypedArray()); Imgproc.approxPolyDP(curve,approx,0.8,true)
                val arr=approx.toArray(); if(arr.size>=3) {
                    var depth=0; var parent=if(i*4+3<hier.size) hier[i*4+3] else -1
                    while(parent>=0 && depth<100){depth++; parent=if(parent*4+3<hier.size)hier[parent*4+3] else -1}
                    sb.append("<path d=\""); arr.forEachIndexed { n,p -> sb.append(if(n==0)"M" else "L").append("${(p.x*4).roundToInt()} ${(p.y*4).roundToInt()} ") }; sb.append("Z\" fill=\"").append(if(depth%2==0)"#808080" else "#ffffff").append("\"/>")
                }; approx.release();curve.release()
            }; contour.release()
        }
        sb.append("</svg>"); src.release();gray.release();binary.release();hierarchy.release();small.recycle(); return sb.toString()
    }

    private fun saveBitmap(bitmap:Bitmap) {
        val values=ContentValues().apply { put(MediaStore.Images.Media.DISPLAY_NAME,"markeralign-corrected.png");put(MediaStore.Images.Media.MIME_TYPE,"image/png");put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/Brother12x12Align") }
        val uri=contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values) ?: return showStatus("Could not create PNG file.")
        try { contentResolver.openOutputStream(uri).use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it!!) }; showStatus("PNG saved to Pictures/Brother12x12Align.") } catch(e:Exception){showStatus("PNG save failed: ${e.message}")}
    }

    private fun saveText(data:String,mime:String,name:String,folder:String) {
        val collection=MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val values=ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME,name);put(MediaStore.Downloads.MIME_TYPE,mime);put(MediaStore.Downloads.RELATIVE_PATH,if(folder==Environment.DIRECTORY_DOWNLOADS)Environment.DIRECTORY_DOWNLOADS else folder) }
        val uri=contentResolver.insert(collection,values) ?: return showStatus("Could not create file.")
        try { contentResolver.openOutputStream(uri).use { it!!.write(data.toByteArray(Charsets.UTF_8)) }; showStatus("Saved $name to Downloads.") } catch(e:Exception){showStatus("Save failed: ${e.message}")}
    }

    private fun blankSquareSvg()="<?xml version=\"1.0\" encoding=\"UTF-8\"?><svg xmlns=\"http://www.w3.org/2000/svg\" width=\"12in\" height=\"12in\" viewBox=\"0 0 3600 3600\"><title>White 12 by 12 inch square</title><rect width=\"3600\" height=\"3600\" fill=\"#ffffff\"/></svg>"
    private fun showStatus(s:String){ if(::status.isInitialized) status.text=s }
    private fun dp(v:Int)= (v*resources.displayMetrics.density).roundToInt()
    private fun text(s:String,size:Float,bold:Boolean,color:Int)=TextView(this).apply { text=s;textSize=size;setTextColor(color);if(bold)setTypeface(typeface,Typeface.BOLD);setPadding(0,dp(4),0,dp(4)) }
    private fun gap(h:Int)=View(this).apply { layoutParams=LinearLayout.LayoutParams(1,dp(h)) }
    private fun rounded(color:Int,r:Int)=GradientDrawable().apply { setColor(color);cornerRadius=dp(r).toFloat() }
    private fun button(label:String,action:()->Unit)=Button(this).apply { text=label;isAllCaps=false;setOnClickListener{action()} }

    inner class PointEditorView(context: android.content.Context): View(context) {
        private val p=Paint(Paint.ANTI_ALIAS_FLAG)
        private var displayRect=RectF()
        override fun onDraw(canvas:Canvas) {
            super.onDraw(canvas); canvas.drawColor(Color.rgb(238,242,247)); val bmp=adjusted ?: return
            val scale=min(width.toFloat()/bmp.width,height.toFloat()/bmp.height); val w=bmp.width*scale; val h=bmp.height*scale
            displayRect=RectF((width-w)/2f,(height-h)/2f,(width+w)/2f,(height+h)/2f)
            canvas.drawBitmap(bmp,null,displayRect,p)
            if(selected in points.indices && points.size==4) {
                val pt=points[selected]; val zoom=8f; val halfW=width/(2f*scale*zoom);val halfH=height/(2f*scale*zoom)
                val sx=(pt.x-halfW).coerceIn(0f,(bmp.width-2*halfW).coerceAtLeast(0f)); val sy=(pt.y-halfH).coerceIn(0f,(bmp.height-2*halfH).coerceAtLeast(0f))
                val srcRect=android.graphics.Rect(sx.toInt(),sy.toInt(),(sx+2*halfW).toInt().coerceAtMost(bmp.width),(sy+2*halfH).toInt().coerceAtMost(bmp.height))
                canvas.drawBitmap(bmp,srcRect,displayRect,p)
                val x=displayRect.centerX();val y=displayRect.centerY(); drawCross(canvas,x,y,selected)
                p.color=Color.WHITE;p.textSize=dp(12).toFloat();canvas.drawText("ZOOM 8× · ${cornerName(selected)}",dp(10).toFloat(),dp(22).toFloat(),p)
            } else points.forEachIndexed { i,pt -> drawCross(canvas,displayRect.left+pt.x*scale,displayRect.top+pt.y*scale,i) }
        }
        private fun drawCross(canvas:Canvas,x:Float,y:Float,index:Int) {
            p.color=Color.BLACK;p.style=Paint.Style.STROKE;p.strokeWidth=dp(1).toFloat();p.pathEffect=DashPathEffect(floatArrayOf(dp(6).toFloat(),dp(4).toFloat()),0f)
            canvas.drawLine(x,displayRect.top,x,displayRect.bottom,p);canvas.drawLine(displayRect.left,y,displayRect.right,y,p);p.pathEffect=null
            canvas.drawLine(x-dp(9),y,x+dp(9),y,p);canvas.drawLine(x,y-dp(9),x,y+dp(9),p)
            p.style=Paint.Style.FILL;p.color=Color.rgb(220,38,38);val label=cornerName(index);p.textSize=dp(12).toFloat();val tw=p.measureText(label);val r=RectF((x-tw/2-dp(8)).coerceIn(0f,width-tw-dp(16)),(y-dp(42)).coerceAtLeast(0f),(x+tw/2+dp(8)).coerceIn(tw+dp(16),width.toFloat()),(y-dp(18)).coerceAtLeast(dp(24).toFloat()));canvas.drawRoundRect(r,dp(3).toFloat(),dp(3).toFloat(),p);p.color=Color.WHITE;canvas.drawText(label,r.centerX()-tw/2,r.centerY()+dp(4),p)
        }
        override fun onTouchEvent(event:MotionEvent):Boolean {
            if(event.action!=MotionEvent.ACTION_DOWN && event.action!=MotionEvent.ACTION_UP)return true
            if(event.action==MotionEvent.ACTION_UP) {
                val bmp=adjusted?:return true; if(!displayRect.contains(event.x,event.y))return true
                val scale=min(width.toFloat()/bmp.width,height.toFloat()/bmp.height)
                if(points.size<4) points.add(PointF(((event.x-displayRect.left)/scale).coerceIn(0f,bmp.width-1f),((event.y-displayRect.top)/scale).coerceIn(0f,bmp.height-1f)))
                else if(selected in points.indices) {
                    val pt=points[selected]; if(points.size==4) { val halfW=width/(2f*scale*8f);val halfH=height/(2f*scale*8f);pt.x=(pt.x+(event.x-displayRect.centerX())/(scale*8f)).coerceIn(0f,bmp.width-1f);pt.y=(pt.y+(event.y-displayRect.centerY())/(scale*8f)).coerceIn(0f,bmp.height-1f) }
                }
                if(points.size==4)selected=3 else selected=points.lastIndex
                refreshEditor();return true
            };return true
        }
    }
    private fun cornerName(i:Int)=listOf("Top Left","Top Right","Bottom Right","Bottom Left")[i]
}
