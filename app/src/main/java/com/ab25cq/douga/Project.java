package com.ab25cq.douga;

import android.graphics.Color;
import org.json.*;
import java.util.*;

public final class Project {
    public String uri = "";
    public long duration, start, end;
    public int width = 1920, height = 1080, sourceRotation, rotation;
    public boolean mute;
    public float brightness;
    public final ArrayList<Layer> layers = new ArrayList<>();
    public static final class Layer {
        public String kind = "text", text = "テロップ";
        public float x = .5f, y = .8f, w = .3f, h = .2f, size = .055f, strength = .035f;
        public long start, end;
        public int color = Color.WHITE;
        public boolean activeAt(long timeMs){return timeMs>=start&&timeMs<end;}
        public Layer copy() { try { return fromJson(json()); } catch (Exception e) { throw new IllegalStateException(e); } }
        public JSONObject json() throws JSONException {
            return new JSONObject().put("kind", kind).put("text",text).put("x",x).put("y",y).put("w",w).put("h",h)
                .put("size",size).put("strength",strength).put("start",start).put("end",end).put("color",color);
        }
        public static Layer fromJson(JSONObject j) throws JSONException {
            Layer l = new Layer(); l.kind=j.getString("kind");l.text=j.optString("text","");l.x=(float)j.getDouble("x");l.y=(float)j.getDouble("y");
            l.w=(float)j.getDouble("w");l.h=(float)j.getDouble("h");l.size=(float)j.getDouble("size");l.strength=(float)j.getDouble("strength");
            l.start=j.getLong("start");l.end=j.getLong("end");l.color=j.getInt("color");return l;
        }
    }
    public JSONObject json() {
        try {
            JSONArray a=new JSONArray();for(Layer l:layers)a.put(l.json());
            return new JSONObject().put("uri",uri).put("duration",duration).put("start",start).put("end",end).put("width",width).put("height",height)
                .put("sourceRotation",sourceRotation).put("rotation",rotation).put("mute",mute).put("brightness",brightness).put("layers",a);
        } catch(JSONException e){throw new IllegalStateException(e);}
    }
    public static Project parse(String s) throws JSONException {
        JSONObject j=new JSONObject(s);Project p=new Project();p.uri=j.getString("uri");p.duration=j.getLong("duration");p.start=j.getLong("start");p.end=j.getLong("end");
        p.width=j.getInt("width");p.height=j.getInt("height");p.sourceRotation=j.getInt("sourceRotation");p.rotation=j.getInt("rotation");p.mute=j.getBoolean("mute");p.brightness=(float)j.getDouble("brightness");
        JSONArray a=j.getJSONArray("layers");for(int i=0;i<a.length();i++)p.layers.add(Layer.fromJson(a.getJSONObject(i)));return p;
    }
    public Project copy(){try{return parse(json().toString());}catch(Exception e){throw new IllegalStateException(e);}}
    public int displayWidth(){return (sourceRotation+rotation)%180==0?width:height;}
    public int displayHeight(){return (sourceRotation+rotation)%180==0?height:width;}
    public float aspect(){return (float)displayWidth()/displayHeight();}
    public void setLayerPosition(Layer layer,float horizontalPx,float verticalPx){
        if(!Float.isFinite(horizontalPx)||!Float.isFinite(verticalPx)||horizontalPx<0||verticalPx<0||horizontalPx>displayWidth()||verticalPx>displayHeight())
            throw new IllegalArgumentException("横は0〜"+displayWidth()+"、縦は0〜"+displayHeight()+" pxで入力してください。");
        float x=horizontalPx/displayWidth(),y=verticalPx/displayHeight();
        if(!layer.kind.equals("text")&&(x+layer.w>1.000001f||y+layer.h>1.000001f))
            throw new IllegalArgumentException("隠す範囲が画面からはみ出します。位置を内側にするか、設定で幅・高さを小さくしてください。");
        layer.x=x;layer.y=y;
    }
    public static String time(long ms){return String.format(Locale.US,"%02d:%02d.%03d",ms/60000,(ms/1000)%60,ms%1000);}
    public static long parseTime(String s) {
        String[] a=s.trim().split(":",-1);if(a.length<1||a.length>3)throw new IllegalArgumentException();
        double n=0;for(int i=0;i<a.length;i++){double part=Double.parseDouble(a[i]);if(!Double.isFinite(part)||part<0||(i>0&&part>=60))throw new IllegalArgumentException();n=n*60+part;}
        if(!Double.isFinite(n)||n>Integer.MAX_VALUE/1000d)throw new IllegalArgumentException();return Math.round(n*1000);
    }
}
