package com.ab25cq.douga;

import android.graphics.*;
import android.opengl.*;
import android.text.*;
import java.nio.*;
import java.util.*;

/** Same shader and text compositor used in playback and MP4 export. All regions use displayed video coordinates. */
public final class RenderEngine {
    private int program, textProgram, textTexture;
    public final int videoTexture;
    private final FloatBuffer vertices;
    private Bitmap textBitmap;
    private Project lastProject;
    private long lastBits=-1;
    private int lastW,lastH;
    private static final String VERTEX="attribute vec2 aPosition; varying mediump vec2 vUv; void main(){ gl_Position=vec4(aPosition,0.,1.); vUv=(aPosition+1.)*.5; }";
    private static final String FRAGMENT="#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying mediump vec2 vUv; uniform samplerExternalOES uVideo; uniform mat4 uMatrix; uniform int uRotation; uniform float uBrightness; uniform vec4 uRects[8]; uniform float uModes[8]; uniform float uStrength[8]; uniform vec2 uSize;\n"
        +"vec2 orient(vec2 t){if(uRotation==90)return vec2(1.-t.y,t.x);if(uRotation==180)return 1.-t;if(uRotation==270)return vec2(t.y,1.-t.x);return t;}\n"
        +"vec4 sampleAt(vec2 p){vec2 t=orient(vec2(p.x,1.-p.y));return texture2D(uVideo,(uMatrix*vec4(t,0.,1.)).xy);}\n"
        +"void main(){vec2 p=vec2(vUv.x,1.-vUv.y); vec4 c=sampleAt(p); float hidden=0.; for(int i=0;i<8;i++){vec4 r=uRects[i]; if(uModes[i]>.5 && p.x>=r.x && p.y>=r.y && p.x<=r.x+r.z && p.y<=r.y+r.w){"
        +"if(uModes[i]<1.5){vec2 stepSize=vec2(uStrength[i]*uSize.y/uSize.x,uStrength[i]);vec2 q=r.xy+(floor((p-r.xy)/stepSize)+.5)*stepSize;q=clamp(q,r.xy,r.xy+r.zw);c=sampleAt(q);}"
        +"else if(uModes[i]<2.5){vec4 sum=vec4(0.);for(int x=-4;x<=4;x++){for(int y=-4;y<=4;y++){vec2 d=vec2(float(x)*uSize.y/uSize.x,float(y))*uStrength[i]*.35;sum+=sampleAt(clamp(p+d,r.xy,r.xy+r.zw));}}c=sum/81.;}else{hidden=1.;c=vec4(0.,0.,0.,1.);}}}if(hidden>.5)c=vec4(0.,0.,0.,1.);c.rgb=clamp(c.rgb+uBrightness,0.,1.);gl_FragColor=c;}";
    private static final String TEXT="precision mediump float;varying mediump vec2 vUv;uniform sampler2D uText;void main(){gl_FragColor=texture2D(uText,vec2(vUv.x,1.-vUv.y));}";
    public RenderEngine(){
        vertices=ByteBuffer.allocateDirect(8*4).order(ByteOrder.nativeOrder()).asFloatBuffer();vertices.put(new float[]{-1,-1,1,-1,-1,1,1,1}).position(0);
        program=link(VERTEX,FRAGMENT);textProgram=link(VERTEX,TEXT);
        int[] ids=new int[2];GLES20.glGenTextures(2,ids,0);videoTexture=ids[0];textTexture=ids[1];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,videoTexture);params(GLES11Ext.GL_TEXTURE_EXTERNAL_OES);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,textTexture);params(GLES20.GL_TEXTURE_2D);
    }
    private static void params(int type){GLES20.glTexParameteri(type,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);GLES20.glTexParameteri(type,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);GLES20.glTexParameteri(type,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);GLES20.glTexParameteri(type,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);}
    private static int shader(int type,String src){int s=GLES20.glCreateShader(type);GLES20.glShaderSource(s,src);GLES20.glCompileShader(s);int[] ok=new int[1];GLES20.glGetShaderiv(s,GLES20.GL_COMPILE_STATUS,ok,0);if(ok[0]==0)throw new IllegalStateException(GLES20.glGetShaderInfoLog(s));return s;}
    private static int link(String v,String f){int p=GLES20.glCreateProgram(),vs=shader(GLES20.GL_VERTEX_SHADER,v),fs=shader(GLES20.GL_FRAGMENT_SHADER,f);GLES20.glAttachShader(p,vs);GLES20.glAttachShader(p,fs);GLES20.glLinkProgram(p);int[] ok=new int[1];GLES20.glGetProgramiv(p,GLES20.GL_LINK_STATUS,ok,0);GLES20.glDeleteShader(vs);GLES20.glDeleteShader(fs);if(ok[0]==0)throw new IllegalStateException(GLES20.glGetProgramInfoLog(p));return p;}
    private void quad(int p){int a=GLES20.glGetAttribLocation(p,"aPosition");vertices.position(0);GLES20.glEnableVertexAttribArray(a);GLES20.glVertexAttribPointer(a,2,GLES20.GL_FLOAT,false,0,vertices);GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);GLES20.glDisableVertexAttribArray(a);}
    public void draw(Project p,long timeMs,float[] matrix,int rotation,int width,int height){
        GLES20.glViewport(0,0,width,height);GLES20.glDisable(GLES20.GL_BLEND);GLES20.glClearColor(0,0,0,1);GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        GLES20.glUseProgram(program);GLES20.glActiveTexture(GLES20.GL_TEXTURE0);GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,videoTexture);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program,"uVideo"),0);GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program,"uMatrix"),1,false,matrix,0);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program,"uRotation"),rotation);GLES20.glUniform1f(GLES20.glGetUniformLocation(program,"uBrightness"),p.brightness);
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program,"uSize"),width,height);
        float[] rect=new float[32],modes=new float[8],strength=new float[8];int n=0;long bits=0;int i=0;
        for(Project.Layer l:p.layers){boolean active=l.activeAt(timeMs);if(active&&i<63)bits|=1L<<i;i++;
            if(l.kind.equals("text"))continue;if(n>=8)break;
            rect[n*4]=l.x;rect[n*4+1]=l.y;rect[n*4+2]=l.w;rect[n*4+3]=l.h;
            modes[n]=active?(l.kind.equals("mosaic")?1:l.kind.equals("blur")?2:3):0;strength[n]=l.strength;n++;
        }
        GLES20.glUniform4fv(GLES20.glGetUniformLocation(program,"uRects"),8,rect,0);GLES20.glUniform1fv(GLES20.glGetUniformLocation(program,"uModes"),8,modes,0);GLES20.glUniform1fv(GLES20.glGetUniformLocation(program,"uStrength"),8,strength,0);quad(program);
        if(p!=lastProject||bits!=lastBits||width!=lastW||height!=lastH){updateText(p,timeMs,width,height);lastProject=p;lastBits=bits;lastW=width;lastH=height;}
        GLES20.glUseProgram(textProgram);GLES20.glActiveTexture(GLES20.GL_TEXTURE1);GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,textTexture);GLES20.glUniform1i(GLES20.glGetUniformLocation(textProgram,"uText"),1);
        GLES20.glEnable(GLES20.GL_BLEND);GLES20.glBlendFunc(GLES20.GL_ONE,GLES20.GL_ONE_MINUS_SRC_ALPHA);quad(textProgram);GLES20.glDisable(GLES20.GL_BLEND);
    }
    private void updateText(Project p,long t,int w,int h){
        if(textBitmap==null||textBitmap.getWidth()!=w||textBitmap.getHeight()!=h){if(textBitmap!=null)textBitmap.recycle();textBitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);}
        textBitmap.eraseColor(Color.TRANSPARENT);Canvas c=new Canvas(textBitmap);Paint bg=new Paint(Paint.ANTI_ALIAS_FLAG);bg.setColor(0xb8000000);
        for(Project.Layer l:p.layers){if(!l.kind.equals("text")||!l.activeAt(t))continue;
            TextPaint paint=new TextPaint(Paint.ANTI_ALIAS_FLAG);paint.setColor(l.color);paint.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));paint.setTextSize(Math.max(1,h*l.size));
            float measured=1;for(String line:l.text.split("\n",-1))measured=Math.max(measured,paint.measureText(line));
            int tw=Math.max(1,(int)Math.ceil(Math.min(w*.92f,measured)));StaticLayout layout=StaticLayout.Builder.obtain(l.text,0,l.text.length(),paint,tw).setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false).build();
            float x=Math.max(0,Math.min(w-tw,l.x*w-tw/2f)),y=Math.max(4,Math.min(h-layout.getHeight()-4,l.y*h-layout.getHeight()/2f));
            float actual=0;for(int j=0;j<layout.getLineCount();j++)actual=Math.max(actual,layout.getLineWidth(j));float left=x+(tw-actual)/2;
            c.drawRoundRect(left-8,y-4,left+actual+8,y+layout.getHeight()+4,6,6,bg);c.save();c.translate(x,y);layout.draw(c);c.restore();
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,textTexture);GLUtils.texImage2D(GLES20.GL_TEXTURE_2D,0,textBitmap,0);
    }
    public void release(){GLES20.glDeleteProgram(program);GLES20.glDeleteProgram(textProgram);GLES20.glDeleteTextures(2,new int[]{videoTexture,textTexture},0);if(textBitmap!=null)textBitmap.recycle();}
}
