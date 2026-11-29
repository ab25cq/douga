package com.ab25cq.douga;

import android.content.Context;
import android.graphics.*;
import android.media.MediaPlayer;
import android.net.Uri;
import android.opengl.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public final class VideoPreview extends FrameLayout {
    public interface Listener {void ready();void error(String message);void placed(float x,float y,float w,float h);}
    public Listener listener;
    private final GLSurfaceView gl;
    private final FrameLayout video;
    private final Selection selection;
    private final Handler main=new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private Surface surface;
    private volatile Project project=new Project();
    private volatile long current;
    private boolean prepared;
    private int selected=-1;
    private final PreviewRenderer renderer=new PreviewRenderer();
    public VideoPreview(Context c){super(c);setBackgroundColor(Color.BLACK);video=new FrameLayout(c);addView(video,new LayoutParams(-1,-1,Gravity.CENTER));
        gl=new GLSurfaceView(c);gl.setEGLContextClientVersion(2);gl.setPreserveEGLContextOnPause(true);gl.setRenderer(renderer);video.addView(gl,new LayoutParams(-1,-1));
        selection=new Selection(c);video.addView(selection,new LayoutParams(-1,-1));}
    public void load(Project p){project=p.copy();current=p.start;prepared=false;releasePlayer();fit();attach();}
    public void update(Project p){project=p.copy();if(prepared)player.setVolume(p.mute?0:1,p.mute?0:1);fit();selection.invalidate();}
    public void select(int index){selected=index;selection.invalidate();}
    private void attach(){if(surface==null||project.uri.isEmpty()||player!=null)return;try{
        MediaPlayer mp=new MediaPlayer();player=mp;mp.setDataSource(getContext(),Uri.parse(project.uri));mp.setSurface(surface);
        mp.setOnPreparedListener(m->{if(player!=m)return;prepared=true;m.setVolume(project.mute?0:1,project.mute?0:1);m.seekTo(current,MediaPlayer.SEEK_CLOSEST);if(listener!=null)listener.ready();});
        mp.setOnErrorListener((m,what,extra)->{prepared=false;if(listener!=null)listener.error("この動画を再生できません（"+what+" / "+extra+"）");return true;});mp.prepareAsync();
    }catch(Exception e){releasePlayer();if(listener!=null)listener.error("動画を開けません："+e.getMessage());}}
    public void playPause(){if(!prepared)return;if(player.isPlaying())player.pause();else{if(current>=project.end-30||current<project.start)seek(project.start);player.start();}}
    public boolean isPlaying(){try{return prepared&&player.isPlaying();}catch(Exception e){return false;}}
    public void pause(){try{if(prepared)player.pause();}catch(Exception ignored){}}
    public void seek(long value){current=Math.max(0,Math.min(project.duration,value));if(prepared)player.seekTo(current,MediaPlayer.SEEK_CLOSEST);}
    public long position(){try{if(prepared){current=player.getCurrentPosition();if(player.isPlaying()&&current>=project.end){player.pause();seek(project.end);}}}catch(Exception ignored){}return current;}
    public void onResume(){gl.onResume();}
    public void onPause(){pause();gl.onPause();}
    public void release(){releasePlayer();gl.queueEvent(()->{if(renderer.texture!=null)renderer.texture.release();if(renderer.engine!=null)renderer.engine.release();});if(surface!=null)surface.release();surface=null;}
    private void releasePlayer(){prepared=false;if(player!=null){player.release();player=null;}}
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){super.onSizeChanged(w,h,ow,oh);fit();}
    private void fit(){int w=getWidth(),h=getHeight();if(w==0||h==0)return;float aspect=project.aspect();int vw=w,vh=Math.round(w/aspect);if(vh>h){vh=h;vw=Math.round(h*aspect);}LayoutParams lp=new LayoutParams(Math.max(1,vw),Math.max(1,vh),Gravity.CENTER);video.setLayoutParams(lp);}
    private final class PreviewRenderer implements GLSurfaceView.Renderer {
        RenderEngine engine;android.graphics.SurfaceTexture texture;volatile boolean frame;boolean haveFrame;int w,h;final float[] matrix=new float[16];
        @Override public void onSurfaceCreated(GL10 unused,EGLConfig config){
            try{engine=new RenderEngine();texture=new android.graphics.SurfaceTexture(engine.videoTexture);texture.setOnFrameAvailableListener(t->frame=true);Surface next=new Surface(texture);
                main.post(()->{releasePlayer();if(surface!=null)surface.release();surface=next;attach();});}
            catch(Exception e){main.post(()->{if(listener!=null)listener.error("プレビューを準備できません："+e.getMessage());});}}
        @Override public void onSurfaceChanged(GL10 unused,int width,int height){w=width;h=height;}
        @Override public void onDrawFrame(GL10 unused){try{if(texture==null||engine==null)return;if(frame){frame=false;texture.updateTexImage();texture.getTransformMatrix(matrix);haveFrame=true;}if(haveFrame)engine.draw(project,Math.min(current,Math.max(0,project.duration-1)),matrix,project.rotation,w,h);else{GLES20.glClearColor(0,0,0,1);GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);}}catch(Exception e){/* Surface may be replaced while the activity pauses. */}}
    }
    private final class Selection extends View {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);float downX,downY;boolean dragging;
        Selection(Context c){super(c);setContentDescription("動画上をタッチしてテロップの位置を指定、ドラッグして隠す範囲を指定");}
        @Override protected void onDraw(Canvas c){if(selected<0||selected>=project.layers.size())return;Project.Layer l=project.layers.get(selected);paint.setColor(0xff62e4cd);paint.setStrokeWidth(3);paint.setStyle(Paint.Style.STROKE);
            if(l.kind.equals("text")){float x=l.x*getWidth(),y=l.y*getHeight();c.drawCircle(x,y,14,paint);c.drawLine(x-22,y,x+22,y,paint);c.drawLine(x,y-22,x,y+22,paint);}else c.drawRect(l.x*getWidth(),l.y*getHeight(),(l.x+l.w)*getWidth(),(l.y+l.h)*getHeight(),paint);
        }
        @Override public boolean onTouchEvent(android.view.MotionEvent e){if(selected<0||selected>=project.layers.size())return false;Project.Layer l=project.layers.get(selected);float x=Math.max(0,Math.min(1,e.getX()/getWidth())),y=Math.max(0,Math.min(1,e.getY()/getHeight()));
            if(e.getAction()==MotionEvent.ACTION_DOWN){getParent().requestDisallowInterceptTouchEvent(true);downX=x;downY=y;dragging=true;return true;}
            if(e.getAction()==MotionEvent.ACTION_MOVE&&dragging){if(l.kind.equals("text")){l.x=x;l.y=y;}else{l.x=Math.min(downX,x);l.y=Math.min(downY,y);l.w=Math.max(.005f,Math.abs(x-downX));l.h=Math.max(.005f,Math.abs(y-downY));}invalidate();return true;}
            if(e.getAction()==MotionEvent.ACTION_UP&&dragging){dragging=false;getParent().requestDisallowInterceptTouchEvent(false);if(listener!=null){if(l.kind.equals("text"))listener.placed(x,y,l.w,l.h);else{float left=Math.min(.975f,Math.min(downX,x)),top=Math.min(.975f,Math.min(downY,y));listener.placed(left,top,Math.min(1-left,Math.max(.025f,Math.abs(x-downX))),Math.min(1-top,Math.max(.025f,Math.abs(y-downY))));}}performClick();return true;}
            if(e.getAction()==MotionEvent.ACTION_CANCEL){dragging=false;getParent().requestDisallowInterceptTouchEvent(false);update(project);return true;}return dragging;}
        @Override public boolean performClick(){super.performClick();return true;}
    }
}
