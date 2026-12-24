package ru.volna.radio
import android.content.Context
import android.os.Handler
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.*
import androidx.media3.exoplayer.audio.*
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

class MeterFactory(context:Context,private val meter:AudioMeter):DefaultRenderersFactory(context){
 override fun buildAudioRenderers(context:Context,extensionRendererMode:Int,mediaCodecSelector:MediaCodecSelector,enableDecoderFallback:Boolean,audioSink:AudioSink,eventHandler:Handler,eventListener:AudioRendererEventListener,out:ArrayList<Renderer>){
  out.add(object:MediaCodecAudioRenderer(context,getCodecAdapterFactory(),mediaCodecSelector,enableDecoderFallback,eventHandler,eventListener,audioSink){
   override fun onQueueInputBuffer(buffer:DecoderInputBuffer){
    super.onQueueInputBuffer(buffer)
    if(!buffer.isEndOfStream)meter.add(buffer.timeUs,buffer.data?.remaining()?:0)
   }
   override fun onPositionReset(positionUs:Long,joining:Boolean){
    super.onPositionReset(positionUs,joining)
    meter.clear()
   }
  })
 }
}
