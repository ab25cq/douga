package com.ab25cq.douga;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import java.io.*;

public final class ExportService extends Service {
    public static volatile boolean running,cancel;
    public static volatile int percent;
    public static volatile String message="",output="";
    private Notification.Builder notification(){return new Notification.Builder(this,"exports").setSmallIcon(android.R.drawable.ic_menu_save).setContentTitle("簡単動画編集").setContentText("MP4を書き出しています "+percent+"%").setOngoing(true).setProgress(100,percent,false)
        .addAction(new Notification.Action.Builder(null,"中止",PendingIntent.getService(this,1,new Intent(this,ExportService.class).setAction("cancel"),PendingIntent.FLAG_IMMUTABLE)).build())
        .setContentIntent(PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE));}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent==null){stopSelf();return START_NOT_STICKY;}
        if("cancel".equals(intent.getAction())){cancel=true;return START_NOT_STICKY;}
        if(running)return START_NOT_STICKY;
        running=true;cancel=false;percent=0;message="";output="";
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("exports","動画の書き出し",NotificationManager.IMPORTANCE_LOW));
        startForeground(11,notification().build(),ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING);
        String json=intent.getStringExtra("project");Uri destination=Uri.parse(intent.getStringExtra("output"));
        new Thread(()->{File file=new File(getCacheDir(),"export-"+System.currentTimeMillis()+".mp4");
            try{Project p=Project.parse(json);new VideoExporter(this,p,new VideoExporter.Progress(){long last;
                public boolean canceled(){return cancel;}
                public void update(int v){percent=v;if(System.currentTimeMillis()-last>1000){if(checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)getSystemService(NotificationManager.class).notify(11,notification().build());last=System.currentTimeMillis();}}
            }).export(file);
                if(cancel)throw new OperationCanceledException();
                try(InputStream in=new FileInputStream(file);OutputStream out=getContentResolver().openOutputStream(destination,"wt")){if(out==null)throw new IOException("保存先を開けません");byte[] b=new byte[262144];int n;while((n=in.read(b))!=-1){if(cancel)throw new OperationCanceledException();out.write(b,0,n);}}
                percent=100;output=destination.toString();message="保存しました。書き出した動画を再生して確認できます。";
            }catch(Exception e){message=cancel?"書き出しを中止しました":"書き出しに失敗しました："+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage());try{DocumentsContract.deleteDocument(getContentResolver(),destination);}catch(Exception ignored){}}
            finally{file.delete();running=false;stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}
        },"video-export").start();return START_NOT_STICKY;
    }
    @Override public void onTimeout(int startId,int fgsType){cancel=true;stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}
    @Override public IBinder onBind(Intent intent){return null;}
}
