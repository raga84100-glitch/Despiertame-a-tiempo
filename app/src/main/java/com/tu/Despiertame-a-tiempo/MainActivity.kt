package com.tu.despertame

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.*
import android.os.*
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.*
import kotlin.math.*

class MainActivity : AppCompatActivity() {
    private lateinit var btnToggle: Button
    private lateinit var letreroEstado: TextView
    private lateinit var txtEstado: TextView
    private lateinit var txtDist: TextView
    private lateinit var txtLugaresGuardados: TextView
    private lateinit var audioManager: AudioManager
    private var fused: FusedLocationProviderClient? = null
    private var locationCallback: LocationCallback? = null
    private var sistemaActivado = false
    private var armado = false
    private var sonando = false
    private var preAvisoDado = false
    private var destino: String? = null
    private var volumenMusicaGuardado = 5
    private var casaLat = 0.0; private var casaLng = 0.0
    private var trabLat = 0.0; private var trabLng = 0.0
    private val radioCasaKm = 3.0
    private val radioTrabajoKm = 0.5
    private val NOTIF_ID = 1001
    @Volatile private var sirenRunning = false
    private var sirenThread: Thread? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        fused = LocationServices.getFusedLocationProviderClient(this)
        cargarLugares()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40,40,40,40) }
        val titulo = TextView(this).apply { text="🚑 Despiértame"; textSize=28f; gravity=Gravity.CENTER }
        btnToggle = Button(this).apply { text="▶ ACTIVAR"; textSize=20f; setBackgroundColor(Color.parseColor("#16a34a")); setTextColor(Color.WHITE); layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 200) }
        letreroEstado = TextView(this).apply { text="🔴 DESACTIVADO"; textSize=24f; gravity=Gravity.CENTER; setPadding(20,30,20,30); setBackgroundColor(Color.parseColor("#7f1d1d")); setTextColor(Color.WHITE); typeface=Typeface.DEFAULT_BOLD }
        txtEstado = TextView(this).apply { text="Listo"; textSize=16f; gravity=Gravity.CENTER; setPadding(0,30,0,10) }
        txtDist = TextView(this).apply { text=""; textSize=18f; gravity=Gravity.CENTER }
        val btnCasa = Button(this).apply { text="🏠 Actualizar mi CASA aquí" }
        val btnTrabajo = Button(this).apply { text="💼 Actualizar mi TRABAJO aquí" }
        txtLugaresGuardados = TextView(this).apply { textSize=16f; gravity=Gravity.CENTER; setPadding(20,20,20,20) }
        col.addView(titulo); col.addView(btnToggle); col.addView(letreroEstado); col.addView(txtEstado); col.addView(txtDist); col.addView(btnCasa); col.addView(btnTrabajo); col.addView(txtLugaresGuardados)
        setContentView(ScrollView(this).apply { addView(col) })
        actualizarFraseLugares()
        btnToggle.setOnClickListener { if (!sistemaActivado) activar() else pararAlarma() }
        btnCasa.setOnClickListener { confirmarGuardar("casa") }
        btnTrabajo.setOnClickListener { confirmarGuardar("trabajo") }
        pedirPermisos()
    }
    private fun pedirPermisos() { val p = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION); if (Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.POST_NOTIFICATIONS); ActivityCompat.requestPermissions(this, p.toTypedArray(), 1) }
    private fun cargarLugares() { val p = getSharedPreferences("lugares", MODE_PRIVATE); casaLat = p.getFloat("casa_lat",0f).toDouble(); casaLng = p.getFloat("casa_lng",0f).toDouble(); trabLat = p.getFloat("trabajo_lat",0f).toDouble(); trabLng = p.getFloat("trabajo_lng",0f).toDouble() }
    private fun actualizarFraseLugares() { val p = getSharedPreferences("lugares", MODE_PRIVATE); val c = if (p.contains("casa_lat")) "🏠 Casa guardada ✅" else "🏠 Casa sin guardar ❌"; val t = if (p.contains("trabajo_lat")) "💼 Trabajo guardado ✅" else "💼 Trabajo sin guardar ❌"; txtLugaresGuardados.text = "$c\n$t" }
    private fun confirmarGuardar(tipo: String) { if (sistemaActivado) { Toast.makeText(this,"Primero DESACTIVA para cambiar tu $tipo",Toast.LENGTH_LONG).show(); return }; android.app.AlertDialog.Builder(this).setTitle("¿Actualizar tu $tipo?").setMessage("Se guardará tu ubicación actual como tu nuevo $tipo.").setPositiveButton("Sí, guardar aquí"){_,_-> guardarUbicacionActual(tipo) }.setNegativeButton("Cancelar",null).show() }
    private fun guardarUbicacionActual(tipo: String) { if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){ pedirPermisos(); return }; fused?.lastLocation?.addOnSuccessListener { loc -> if (loc!=null){ getSharedPreferences("lugares",MODE_PRIVATE).edit().putFloat("${tipo}_lat",loc.latitude.toFloat()).putFloat("${tipo}_lng",loc.longitude.toFloat()).apply(); cargarLugares(); actualizarFraseLugares(); txtEstado.text="✅ Tu $tipo quedó actualizada aquí" } else Toast.makeText(this,"Espera señal GPS",Toast.LENGTH_LONG).show() } }
    private fun activar() {
        val p = getSharedPreferences("lugares", MODE_PRIVATE)
        if (!p.contains("casa_lat") || !p.contains("trabajo_lat")){ Toast.makeText(this,"Primero guarda tu casa y tu trabajo",Toast.LENGTH_LONG).show(); return }
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){ pedirPermisos(); return }
        armado=false; preAvisoDado=false; destino=null; actualizarEstado(true); txtEstado.text="Activado. Detectando para dónde vas..."
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000).build()
        locationCallback = object: LocationCallback(){ override fun onLocationResult(result: LocationResult){ val loc = result.lastLocation ?: return; val dCasa = distanciaKm(loc.latitude,loc.longitude,casaLat,casaLng); val dTrab = distanciaKm(loc.latitude,loc.longitude,trabLat,trabLng)
            if (destino==null){ destino = if (dCasa < dTrab) "trabajo" else "casa"; txtEstado.text="Vas para tu $destino. Sal de tu zona para armar..." }
            val dOrigen = if (destino=="trabajo") dCasa else dTrab; val radioOrigen = if (destino=="trabajo") radioCasaKm else radioTrabajoKm
            if (!armado && dOrigen > radioOrigen){ armado=true; avisoArmado() }
            if (destino!=null){ val dDest = if (destino=="casa") dCasa else dTrab; val radioDest = if (destino=="casa") radioCasaKm else radioTrabajoKm; txtDist.text="%.2f km para tu $destino".format(dDest); if (sistemaActivado) mostrarNotificacion("Faltan %.2f km para tu $destino".format(dDest))
                if (armado && !preAvisoDado && dDest <= radioDest+0.5 && dDest > radioDest){ preAvisoDado=true; preAvisoSuave() }
                if (armado && dDest <= radioDest && !sonando) dispararAlarma() } } }
        fused?.requestLocationUpdates(req, locationCallback!!, Looper.getMainLooper())
    }
    private fun avisoArmado(){ txtEstado.text="✅ Armado para tu $destino. Ya puedes dormir"; (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).vibrate(VibrationEffect.createWaveform(longArrayOf(200,200,200,200,600),-1)); if (audioManager.isWiredHeadsetOn){ try{ ToneGenerator(AudioManager.STREAM_MUSIC,50).startTone(ToneGenerator.TONE_PROP_BEEP,300) }catch(e:Exception){} } }
    private fun preAvisoSuave(){ txtEstado.text="🔔 Pre-aviso: 500m para la sirena"; mostrarNotificacion("🔔 Pre-aviso: Faltan 500m para la sirena"); (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).vibrate(VibrationEffect.createWaveform(longArrayOf(200,200,200),-1)); if (audioManager.isWiredHeadsetOn){ try{ val tone=ToneGenerator(AudioManager.STREAM_MUSIC,40); tone.startTone(ToneGenerator.TONE_PROP_BEEP,300); Handler(Looper.getMainLooper()).postDelayed({tone.startTone(ToneGenerator.TONE_PROP_BEEP,300)},500); Handler(Looper.getMainLooper()).postDelayed({tone.startTone(ToneGenerator.TONE_PROP_BEEP,300); tone.release()},1000) }catch(e:Exception){} } }
    private fun dispararAlarma(){ sonando=true; (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).vibrate(VibrationEffect.createWaveform(longArrayOf(1000,500,1000,500,2000),0)); if (!audioManager.isWiredHeadsetOn){ txtEstado.text="¡DESPIERTA! Audífonos desconectados - Solo vibración"; return }; txtEstado.text="🚑 ¡DESPIERTA! Llegaste a tu $destino"; volumenMusicaGuardado = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC); audioManager.setStreamVolume(AudioManager.STREAM_ALARM, audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM),0); audioManager.requestAudioFocus(null,AudioManager.STREAM_ALARM,AudioManager.AUDIOFOCUS_GAIN_TRANSIENT); sirenRunning=true
        sirenThread=Thread{ val sampleRate=44100; val minBuffer=AudioTrack.getMinBufferSize(sampleRate,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT); val track=AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).setBufferSizeInBytes(minBuffer).build(); track.play(); var phase=0.0; var t=0.0; val buffer=ShortArray(1024); while(sirenRunning){ for(i in buffer.indices){ val cycle=(t%1.2)/1.2; val freq=if(cycle<0.5) 650+(1450-650)*(cycle*2) else 1450-(1450-650)*((cycle-0.5)*2); phase+=2*Math.PI*freq/sampleRate; buffer[i]=(sin(phase)*32767*0.95).toInt().toShort(); t+=1.0/sampleRate }; track.write(buffer,0,buffer.size) }; track.stop(); track.release() }; sirenThread?.start() }
    private fun pararAlarma(){ sonando=false; sirenRunning=false; sirenThread?.interrupt(); (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).cancel(); audioManager.abandonAudioFocus(null); audioManager.setStreamVolume(AudioManager.STREAM_MUSIC,volumenMusicaGuardado,0); if(locationCallback!=null) fused?.removeLocationUpdates(locationCallback!!); txtEstado.text="Desactivado"; txtDist.text=""; actualizarEstado(false) }
    private fun actualizarEstado(activado:Boolean){ sistemaActivado=activado; if(activado){ btnToggle.text="⏹ DESACTIVAR"; btnToggle.setBackgroundColor(Color.parseColor("#dc2626")); letreroEstado.text="🟢 ACTIVADO"; letreroEstado.setBackgroundColor(Color.parseColor("#14532d")); mostrarNotificacion() }else{ btnToggle.text="▶ ACTIVAR"; btnToggle.setBackgroundColor(Color.parseColor("#16a34a")); letreroEstado.text="🔴 DESACTIVADO"; letreroEstado.setBackgroundColor(Color.parseColor("#7f1d1d")); (getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager).cancel(NOTIF_ID) } }
    private fun mostrarNotificacion(texto:String="Vigilando tu ruta. Puedes dormir tranquilo."){ val canalId="despertame_canal"; val manager=getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager; if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.O){ manager.createNotificationChannel(android.app.NotificationChannel(canalId,"Despiértame",android.app.NotificationManager.IMPORTANCE_LOW)) }; val intent=android.content.Intent(this,MainActivity::class.java); val pending=android.app.PendingIntent.getActivity(this,0,intent,android.app.PendingIntent.FLAG_IMMUTABLE); val notif=NotificationCompat.Builder(this,canalId).setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle("🟢 Despiértame ACTIVADO").setContentText(texto).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(pending).build(); manager.notify(NOTIF_ID,notif) }
    private fun distanciaKm(lat1:Double,lon1:Double,lat2:Double,lon2:Double):Double{ val r=6371.0; val dLat=Math.toRadians(lat2-lat1); val dLon=Math.toRadians(lon2-lon1); val a=sin(dLat/2).pow(2)+cos(Math.toRadians(lat1))*cos(Math.toRadians(lat2))*sin(dLon/2).pow(2); return r*2*atan2(sqrt(a),sqrt(1-a)) }
}
