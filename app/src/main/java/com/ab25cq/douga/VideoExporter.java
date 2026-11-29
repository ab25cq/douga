package com.ab25cq.douga;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.media.*;
import android.net.Uri;
import android.opengl.*;
import android.os.*;
import android.view.Surface;
import java.io.*;
import java.nio.ByteBuffer;

public final class VideoExporter {
    public interface Progress { void update(int percent); boolean canceled(); }
    private final Context context;
    private final Project project;
    private final Progress progress;
    private MediaCodec encoder,decoder;
    private MediaExtractor extractor,audio;
    private MediaMuxer muxer;
    private Surface inputSurface,decodeSurface;
    private SurfaceTexture texture;
    private RenderEngine engine;
    private Egl egl;
    private HandlerThread callbacks;
    private boolean muxStarted,frameReady,videoEos;
    private int videoTrack=-1,audioTrack=-1;
    private final Object frameLock=new Object();
    private long writtenFrames;
    public VideoExporter(Context c,Project p,Progress cb){context=c;project=p;progress=cb;}
    private void check(){if(progress.canceled())throw new OperationCanceledException("書き出しを中止しました");}
    public void export(File file) throws Exception {
        try {
            extractor=new MediaExtractor();extractor.setDataSource(context,Uri.parse(project.uri),null);
            int vi=findTrack(extractor,"video/");if(vi<0)throw new IOException("動画トラックがありません");extractor.selectTrack(vi);
            MediaFormat source=extractor.getTrackFormat(vi);source.setInteger(MediaFormat.KEY_ROTATION,0);
            int rotation=(project.sourceRotation+project.rotation)%360;
            int sw=project.width,sh=project.height;if(rotation%180!=0){int a=sw;sw=sh;sh=a;}
            float scale=Math.min(1f,1920f/Math.max(sw,sh));int w=Math.max(2,Math.round(sw*scale/2)*2),h=Math.max(2,Math.round(sh*scale/2)*2);
            MediaFormat format=MediaFormat.createVideoFormat("video/avc",w,h);format.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            format.setInteger(MediaFormat.KEY_BIT_RATE,Math.max(2_000_000,Math.min(16_000_000,w*h*5)));format.setInteger(MediaFormat.KEY_FRAME_RATE,30);format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);
            encoder=MediaCodec.createEncoderByType("video/avc");encoder.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);inputSurface=encoder.createInputSurface();encoder.start();
            egl=new Egl(inputSurface);engine=new RenderEngine();texture=new SurfaceTexture(engine.videoTexture);texture.setDefaultBufferSize(project.width,project.height);
            callbacks=new HandlerThread("frame-callbacks");callbacks.start();texture.setOnFrameAvailableListener(st->{synchronized(frameLock){frameReady=true;frameLock.notifyAll();}},new Handler(callbacks.getLooper()));decodeSurface=new Surface(texture);
            decoder=MediaCodec.createDecoderByType(source.getString(MediaFormat.KEY_MIME));decoder.configure(source,decodeSurface,null,0);decoder.start();
            muxer=new MediaMuxer(file.toString(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            if(!project.mute){audio=new MediaExtractor();audio.setDataSource(context,Uri.parse(project.uri),null);int ai=findTrack(audio,"audio/");if(ai>=0){audio.selectTrack(ai);MediaFormat af=audio.getTrackFormat(ai);
                String mime=af.getString(MediaFormat.KEY_MIME);if(!"audio/mp4a-latm".equals(mime)&&!"audio/mpeg".equals(mime))throw new IOException("この音声形式は保存できません。消音を選択して再試行してください（"+mime+"）");audioTrack=muxer.addTrack(af);}}
            long begin=project.start*1000,end=project.end*1000;extractor.seekTo(begin,MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            boolean inputEnded=false,outputEnded=false;MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();float[] matrix=new float[16];long lastOutput=System.currentTimeMillis();
            while(!outputEnded){check();drain(false);
                if(!inputEnded){int index=decoder.dequeueInputBuffer(10_000);if(index>=0){ByteBuffer buffer=decoder.getInputBuffer(index);int size=extractor.readSampleData(buffer,0);long pts=extractor.getSampleTime();
                    if(size<0||pts>=end){decoder.queueInputBuffer(index,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputEnded=true;}else{decoder.queueInputBuffer(index,0,size,pts,0);extractor.advance();}}}
                int index=decoder.dequeueOutputBuffer(info,10_000);if(index>=0){lastOutput=System.currentTimeMillis();boolean render=info.size>0&&info.presentationTimeUs>=begin&&info.presentationTimeUs<end;
                    long timestamp=info.presentationTimeUs;boolean eos=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;decoder.releaseOutputBuffer(index,render);
                    if(render){awaitFrame();texture.updateTexImage();texture.getTransformMatrix(matrix);engine.draw(project,timestamp/1000,matrix,rotation,w,h);egl.present((timestamp-begin)*1000);writtenFrames++;
                        progress.update((int)Math.min(96,((timestamp-begin)*96)/Math.max(1,end-begin)));}
                    outputEnded=eos;
                }else if(System.currentTimeMillis()-lastOutput>30_000){throw new IOException("動画デコーダーが応答しません");}
            }
            encoder.signalEndOfInputStream();drain(true);
            if(writtenFrames==0||!muxStarted)throw new IOException("指定範囲に書き出せる映像がありません");
            if(audioTrack>=0){audio.seekTo(begin,MediaExtractor.SEEK_TO_PREVIOUS_SYNC);ByteBuffer buffer=ByteBuffer.allocateDirect(2*1024*1024);MediaCodec.BufferInfo ai=new MediaCodec.BufferInfo();
                while(true){check();long pts=audio.getSampleTime();if(pts<0||pts>=end)break;if(pts>=begin){buffer.clear();int size=audio.readSampleData(buffer,0);if(size<0)break;ai.set(0,size,pts-begin,(audio.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)!=0?MediaCodec.BUFFER_FLAG_KEY_FRAME:0);muxer.writeSampleData(audioTrack,buffer,ai);}audio.advance();}}
            check();muxer.stop();muxStarted=false;progress.update(98);
        } finally {release();}
    }
    private static int findTrack(MediaExtractor ex,String prefix){for(int i=0;i<ex.getTrackCount();i++){String m=ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME);if(m!=null&&m.startsWith(prefix))return i;}return -1;}
    private void awaitFrame() throws Exception {long until=System.currentTimeMillis()+10_000;synchronized(frameLock){while(!frameReady){check();if(System.currentTimeMillis()>until)throw new IOException("動画フレームの取得がタイムアウトしました");frameLock.wait(100);}frameReady=false;}}
    private void drain(boolean finish) throws Exception {
        MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();long last=System.currentTimeMillis();
        while(!videoEos){check();int index=encoder.dequeueOutputBuffer(info,finish?10_000:0);
            if(index==MediaCodec.INFO_TRY_AGAIN_LATER){if(!finish)return;if(System.currentTimeMillis()-last>30_000)throw new IOException("動画エンコーダーが応答しません");continue;}
            if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){if(muxStarted)throw new IOException("動画形式が途中で変更されました");videoTrack=muxer.addTrack(encoder.getOutputFormat());muxer.start();muxStarted=true;continue;}
            if(index>=0){last=System.currentTimeMillis();ByteBuffer buffer=encoder.getOutputBuffer(index);if((info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)!=0)info.size=0;
                if(info.size>0){if(!muxStarted)throw new IOException("MP4の準備ができていません");buffer.position(info.offset);buffer.limit(info.offset+info.size);muxer.writeSampleData(videoTrack,buffer,info);}videoEos=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;encoder.releaseOutputBuffer(index,false);}
        }
    }
    private void release(){
        if(decoder!=null)try{decoder.stop();decoder.release();}catch(Exception ignored){}
        if(encoder!=null)try{encoder.stop();encoder.release();}catch(Exception ignored){}
        if(decodeSurface!=null)decodeSurface.release();if(texture!=null)texture.release();if(engine!=null)try{engine.release();}catch(Exception ignored){}
        if(egl!=null)egl.release();if(inputSurface!=null)inputSurface.release();if(callbacks!=null)callbacks.quitSafely();
        if(extractor!=null)extractor.release();if(audio!=null)audio.release();if(muxer!=null)try{muxer.release();}catch(Exception ignored){}
    }
    static final class Egl {
        private final EGLDisplay display;private final EGLContext context;private final EGLSurface surface;
        Egl(Surface target){display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);int[] v=new int[2];if(!EGL14.eglInitialize(display,v,0,v,1))throw new IllegalStateException("EGL初期化失敗");
            int[] attrs={EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,EGL14.EGL_ALPHA_SIZE,8,EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,0x3142,1,EGL14.EGL_NONE};
            EGLConfig[] config=new EGLConfig[1];int[] count=new int[1];EGL14.eglChooseConfig(display,attrs,0,config,0,1,count,0);if(count[0]==0)throw new IllegalStateException("EGL設定がありません");
            context=EGL14.eglCreateContext(display,config[0],EGL14.EGL_NO_CONTEXT,new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE},0);surface=EGL14.eglCreateWindowSurface(display,config[0],target,new int[]{EGL14.EGL_NONE},0);
            if(!EGL14.eglMakeCurrent(display,surface,surface,context))throw new IllegalStateException("EGL接続失敗");}
        void present(long time){EGLExt.eglPresentationTimeANDROID(display,surface,time);if(!EGL14.eglSwapBuffers(display,surface))throw new IllegalStateException("映像の出力に失敗しました");}
        void release(){EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT);EGL14.eglDestroySurface(display,surface);EGL14.eglDestroyContext(display,context);EGL14.eglReleaseThread();EGL14.eglTerminate(display);}
    }
}
