package com.motiontrace3d

import android.app.Activity
import android.content.Context
import android.hardware.*
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Bundle
import android.view.MotionEvent
import android.widget.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.sqrt
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class MainActivity : Activity(), SensorEventListener {
    private lateinit var sm: SensorManager
    private lateinit var gl: GLSurfaceView
    private lateinit var renderer: PathRenderer
    private lateinit var info: TextView
    private val points = mutableListOf<FloatArray>()
    private var recording = false
    private var lastNs = 0L
    private var vx = FloatArray(3)
    private var pos = FloatArray(3)
    private var rotation = FloatArray(9)
    private var hasRotation = false
    private var gravity = FloatArray(3)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val root = LinearLayout(this).apply { orientation = 1; setPadding(16, 18, 16, 12); setBackgroundColor(0xFF0B121A.toInt()) }
        root.addView(TextView(this).apply { text = "MT3D  /  MOTION TRACE"; textSize = 22f; setTextColor(0xFFEAF6FF.toInt()) })
        info = TextView(this).apply { text = "Готово · начни запись на неподвижном телефоне"; setTextColor(0xFF9BC7DD.toInt()); setPadding(0,8,0,8) }
        root.addView(info)
        gl = GLSurfaceView(this).also {
            it.setEGLContextClientVersion(2)
            renderer = PathRenderer()
            it.setRenderer(renderer)
            it.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            it.setOnTouchListener { _, e -> touch(e); true }
        }
        root.addView(gl, LinearLayout.LayoutParams(-1, 0, 1f))
        val row = LinearLayout(this).apply { orientation = 0 }
        row.addView(btn("● Запись") { toggle() }, LinearLayout.LayoutParams(0,-2,1f))
        row.addView(btn("Сброс") { reset() }, LinearLayout.LayoutParams(0,-2,1f))
        row.addView(btn("CSV") { exportCsv() }, LinearLayout.LayoutParams(0,-2,1f))
        root.addView(row)
        root.addView(TextView(this).apply {
            text = "XYZ — приблизительная инерциальная оценка. Ошибка быстро накапливается; это не точное позиционирование."
            textSize = 11f; setTextColor(0xFFFFC979.toInt()); setPadding(0,10,0,0)
        })
        setContentView(root)
    }

    private fun btn(label: String, action: () -> Unit) = Button(this).apply { text=label; isAllCaps=false; setOnClickListener { action() } }
    private fun toggle() {
        recording = !recording
        if (recording) {
            lastNs = 0L
            sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let { sm.registerListener(this,it,SensorManager.SENSOR_DELAY_GAME) }
            val linear = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            sm.registerListener(this, linear ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), SensorManager.SENSOR_DELAY_GAME)
            info.text = "● Запись · ${points.size} точек"
        } else {
            sm.unregisterListener(this); info.text = "Пауза · ${points.size} точек"
        }
    }
    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rotation,e.values); hasRotation=true; return
        }
        if (!recording) return
        val a = FloatArray(3) { e.values[it] }
        if (e.sensor.type == Sensor.TYPE_ACCELEROMETER && sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) == null) {
            for (i in 0..2) gravity[i] = .88f*gravity[i] + .12f*a[i]
            for (i in 0..2) a[i] -= gravity[i]
        }
        val w = FloatArray(3)
        if (hasRotation) for (r in 0..2) w[r] = rotation[r*3]*a[0] + rotation[r*3+1]*a[1] + rotation[r*3+2]*a[2]
        else a.copyInto(w)
        if (lastNs != 0L) {
            val dt = (e.timestamp-lastNs)/1e9f
            if (dt in 0.001f..0.12f) {
                val mag = sqrt(w.sumOf { (it*it).toDouble() }).toFloat()
                if (mag < .12f) w.fill(0f)
                for (i in 0..2) { vx[i] = (vx[i] + w[i]*dt)*.985f; if (w.all { it == 0f } && kotlin.math.abs(vx[i]) < .025f) vx[i]=0f; pos[i]+=vx[i]*dt }
                synchronized(points) { points.add(pos.copyOf()); if(points.size>30000) points.removeAt(0) }
                if (points.size % 4 == 0) runOnUiThread {
                    renderer.setPoints(synchronized(points) { points.map { it.copyOf() } })
                    info.text = "● Запись · ${points.size} точек   XYZ %.2f / %.2f / %.2f м".format(pos[0],pos[1],pos[2])
                }
            }
        } else synchronized(points) { points.add(pos.copyOf()) }
        lastNs=e.timestamp
    }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    private fun reset() { synchronized(points) { points.clear() }; pos=FloatArray(3); vx=FloatArray(3); lastNs=0L; renderer.setPoints(emptyList()); info.text="Траектория очищена" }
    private fun exportCsv() {
        val data = synchronized(points) { points.map { it.copyOf() } }
        if(data.isEmpty()) { Toast.makeText(this,"Нет данных",Toast.LENGTH_SHORT).show(); return }
        val text = buildString { appendLine("index,x_m,y_m,z_m"); data.forEachIndexed { i,p -> appendLine("$i,${p[0]},${p[1]},${p[2]}") } }
        val intent = android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT).apply { addCategory(android.content.Intent.CATEGORY_OPENABLE); type="text/csv"; putExtra(android.content.Intent.EXTRA_TITLE,"mt3d-trace.csv") }
        pendingCsv=text
        @Suppress("DEPRECATION") startActivityForResult(intent,7)
    }
    @Deprecated("Legacy API for broad compatibility")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:android.content.Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==7 && resultCode==RESULT_OK && data?.data!=null) contentResolver.openOutputStream(data.data!!)?.bufferedWriter()?.use { it.write(pendingCsv ?: "") }
    }
    private var oldX=0f; private var oldY=0f; private var oldD=0f
    private fun touch(e:MotionEvent) {
        if(e.actionMasked==MotionEvent.ACTION_DOWN){oldX=e.x;oldY=e.y}
        if(e.actionMasked==MotionEvent.ACTION_POINTER_DOWN && e.pointerCount>1) oldD=dist(e)
        if(e.actionMasked==MotionEvent.ACTION_MOVE) {
            if(e.pointerCount>1){ val d=dist(e); if(oldD>0) renderer.zoom=(renderer.zoom*oldD/d.coerceAtLeast(1f)).coerceIn(2f,30f); oldD=d }
            else { renderer.yaw+=(e.x-oldX)*.008f; renderer.pitch=(renderer.pitch+(e.y-oldY)*.008f).coerceIn(-1.4f,1.4f) }
            oldX=e.x;oldY=e.y
        }
        if(e.actionMasked==MotionEvent.ACTION_UP || e.actionMasked==MotionEvent.ACTION_CANCEL) oldD=0f
    }
    private fun dist(e:MotionEvent)=sqrt((e.getX(0)-e.getX(1)).let { it*it }+(e.getY(0)-e.getY(1)).let { it*it })
    override fun onPause(){ super.onPause(); gl.onPause(); if(recording) sm.unregisterListener(this) }
    override fun onResume(){ super.onResume(); if(::gl.isInitialized) gl.onResume(); if(recording) toggleResume() }
    private fun toggleResume(){ sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let { sm.registerListener(this,it,SensorManager.SENSOR_DELAY_GAME) }; val s=sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)?:sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER); s?.let { sm.registerListener(this,it,SensorManager.SENSOR_DELAY_GAME) } }
    companion object { private var pendingCsv:String?=null }
}

private class PathRenderer: GLSurfaceView.Renderer {
    @Volatile private var path:List<FloatArray> = emptyList()
    @Volatile var yaw=-.7f; @Volatile var pitch=.45f; @Volatile var zoom=6f
    private val projection=FloatArray(16); private val view=FloatArray(16); private val model=FloatArray(16); private val vp=FloatArray(16); private val mvp=FloatArray(16)
    private var program=0; private var posLoc=0; private var colorLoc=0; private var matrixLoc=0
    fun setPoints(p:List<FloatArray>){ path=p }
    override fun onSurfaceCreated(gl:GL10?,config:EGLConfig?){
        GLES20.glClearColor(.035f,.055f,.08f,1f); GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        val vs="attribute vec3 a; uniform mat4 m; void main(){gl_Position=m*vec4(a,1.0);}"
        val fs="precision mediump float; uniform vec4 c; void main(){gl_FragColor=c;}"
        fun shader(type:Int,src:String):Int { val s=GLES20.glCreateShader(type); GLES20.glShaderSource(s,src); GLES20.glCompileShader(s); return s }
        program=GLES20.glCreateProgram(); GLES20.glAttachShader(program,shader(GLES20.GL_VERTEX_SHADER,vs)); GLES20.glAttachShader(program,shader(GLES20.GL_FRAGMENT_SHADER,fs)); GLES20.glLinkProgram(program)
        posLoc=GLES20.glGetAttribLocation(program,"a"); colorLoc=GLES20.glGetUniformLocation(program,"c"); matrixLoc=GLES20.glGetUniformLocation(program,"m")
    }
    override fun onSurfaceChanged(gl:GL10?,w:Int,h:Int){ GLES20.glViewport(0,0,w,h); Matrix.perspectiveM(projection,0,48f,w.toFloat()/h.coerceAtLeast(1),.05f,200f) }
    override fun onDrawFrame(gl:GL10?){
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT); Matrix.setLookAtM(view,0,0f,0f,zoom,0f,0f,0f,0f,1f,0f); Matrix.setIdentityM(model,0); Matrix.rotateM(model,0,pitch*57.3f,1f,0f,0f); Matrix.rotateM(model,0,yaw*57.3f,0f,1f,0f); Matrix.multiplyMM(vp,0,view,0,model,0); Matrix.multiplyMM(mvp,0,projection,0,vp,0)
        draw(floatArrayOf(-5f,0f,-5f,5f,0f,-5f,5f,0f,5f,-5f,0f,5f,-5f,0f,-5f),GLES20.GL_LINE_STRIP,.18f,.27f,.34f)
        val p=path
        if(p.size>1){ val origin=p.first(); val a=FloatArray(p.size*3); p.forEachIndexed{i,v->a[i*3]=v[0]-origin[0];a[i*3+1]=v[1]-origin[1];a[i*3+2]=v[2]-origin[2]}; draw(a,GLES20.GL_LINE_STRIP,.15f,.78f,1f) }
    }
    private fun draw(a:FloatArray,mode:Int,r:Float,g:Float,b:Float){
        if(a.isEmpty()) return
        val buf:FloatBuffer=ByteBuffer.allocateDirect(a.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer();buf.put(a).position(0)
        GLES20.glUseProgram(program);GLES20.glUniformMatrix4fv(matrixLoc,1,false,mvp,0);GLES20.glUniform4f(colorLoc,r,g,b,1f);GLES20.glEnableVertexAttribArray(posLoc);GLES20.glVertexAttribPointer(posLoc,3,GLES20.GL_FLOAT,false,12,buf);GLES20.glDrawArrays(mode,0,a.size/3);GLES20.glDisableVertexAttribArray(posLoc)
    }
}
